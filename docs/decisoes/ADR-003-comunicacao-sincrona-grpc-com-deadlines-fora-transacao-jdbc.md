# ADR-003: Comunicação síncrona gRPC com deadlines fora da transação JDBC

## Status

Aceito

## Data

2026-12-13

## Contexto

Ao criar um pedido (`POST /api/v1/orders`), o módulo `order` precisa validar a existência do produto, obter preço/dados
atualizados e reservar estoque no módulo `product`. Em sistemas distribuídos, dois problemas recorrentes surgem em
chamadas RPC síncronas:

1. Chamadas gRPC sem *deadline* explícito podem bloquear indefinidamente caso o servidor remoto trave ou sofra
   degradação de rede.
2. Executar I/O remoto dentro de uma transação JDBC mantém conexões do pool HikariCP retidas durante toda a latência de
   rede, provocando exaustão de pool sob pico de tráfego.
3. Reservas simultâneas no mesmo produto podem gerar *lost updates* e estoque negativo sem controle de concorrência.

## Decisão

1. **Concorrência síncrona com Virtual Threads:** habilitar `spring.threads.virtual.enabled=true` (Java 25 LTS) e usar
   `ProductCatalogServiceBlockingStub` criado via `GrpcChannelFactory` no `OrderBeanConfig`, mantendo `domain/` e
   `application/` síncronos e livres de `suspend`.
2. **Deadline obrigatório por chamada:** `ProductCatalogGrpcAdapter` aplica
   `.withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)` em toda invocação RPC, com valor externalizado em
   `app.order.catalog-grpc.deadline-ms` (`2000ms`), injetado via `OrderBeanConfig` (respeitando o isolamento de
   `config/properties`).
3. **Circuit Breaker Resilience4j compatível com Virtual Threads:** `ProductCatalogGrpcAdapter` envolve a chamada RPC
   em um `CircuitBreaker` nomeado pelo `channelName` (`product-catalog`) via `CircuitBreakerFactory` em `OrderBeanConfig`,
   com `spring.cloud.circuitbreaker.resilience4j.disable-thread-pool: true` e `disable-time-limiter: true` para
   preservar execução na Virtual Thread chamadora e deixar o controle de timeout para o deadline gRPC. Apenas falhas de
   infraestrutura (`CatalogServiceUnavailableException`) contam para abertura do circuito; erros de negócio/validação
   (`OrderCatalogProductNotFoundException`, `OrderInsufficientStockException`, `IllegalArgumentException`) ficam em
   `ignore-exceptions`.
4. **RPC fora da transação JDBC:** `PlaceOrderUseCase` executa `productCatalogPort.reserveStock(...)` antes de abrir
   `transactionPort.execute { orderRepositoryPort.save(order) }`.
5. **Optimistic Locking no estoque:** `ProductEntity` possui `@Version var version: Long? = null` (coluna
   `version BIGINT NOT NULL DEFAULT 0`), garantindo atomicidade no `ReserveStockUseCase` e mapeando conflitos
   concorrentes para `Status.ABORTED`.

## Alternativas Consideradas

### Usar stubs assíncronos Kotlin Coroutines (`grpc-kotlin-stub` + `suspend`)

- **Prós:** Estilo reativo/não-bloqueante nativo em Kotlin.
- **Contras:** Introduz `suspend` nas interfaces de `ports/in` e `ports/out` (contrariando o ADR de Virtual Threads em
  `ARCHITECTURE.md`), adiciona dependências e plugins extras (`protoc-gen-grpc-kotlin`) e aumenta a curva de aprendizado
  inicial de gRPC.
- **Motivo da rejeição:** Virtual Threads do Java 25 oferecem escalabilidade de I/O mantendo código imperativo simples e
  alinhado ao template.

### Abrir `TransactionPort.execute` englobando a chamada gRPC e a persistência de `Order`

- **Prós:** Aparência mais curta no código do `UseCase`.
- **Contras:** Segura conexão JDBC durante latência de rede (ou até estourar o deadline de `2000ms`) e não fornece
  transação distribuída real entre dois serviços independentes.
- **Motivo da rejeição:** Anti-padrão em sistemas distribuídos de alta disponibilidade.

## Consequências

- Pool de conexões de banco fica protegido contra lentidão na camada de rede gRPC.
- Falhas de latência falham rápido (`DEADLINE_EXCEEDED` → `CatalogServiceUnavailableException` → HTTP
  `503 Service Unavailable`) e indisponibilidades recorrentes acionam o Circuit Breaker em estado aberto (`CallNotPermittedException`
  → `CatalogServiceUnavailableException`) sem sobrecarregar o serviço remoto.
- Trade-off conhecido (documentado para evolução): se o processo cair exatamente entre a confirmação de `reserveStock`
  no `product` e o `INSERT` da `Order` no banco de `order`, uma reserva pode ficar órfã. Em ambiente produtivo
  multi-serviço, esse cenário exige compensação (Saga / expiração de reserva por TTL) e chave de idempotência na chamada
  `ReserveStock`.

# ADR-001: Isolamento de contratos Protobuf fora do `basePackage`

## Status

Aceito

## Data

2026-12-13

## Contexto

O projeto valida automaticamente a Arquitetura Hexagonal com `HexagonalArchitectureTest` (ArchUnit JUnit 6) sobre todas
as classes compiladas no pacote `com.example.kotlin_spring_grpc_template`. As regras incluem:

- Contenção estrutural: toda classe fora da raiz deve pertencer a `domain`, `application`, `driver`, `driven` ou
  `config`.
- Isolamento de fatias (`slices()`): os módulos `product` e `order` não podem depender um do outro.
- Higiene geral (`GeneralCodingRules.NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS`): proíbe lançamento de `Error`,
  `RuntimeException`, `Exception` e `Throwable`.

Ao compilar `src/main/proto/product/v1/product_catalog.proto`, o `protoc` e o `protoc-gen-grpc-java` geram classes Java
automaticamente (incluindo `MethodHandlers` que lançam `AssertionError`, subclasse de `java.lang.Error`). Além disso,
tanto `product/driver/grpc` (servidor) quanto `order/driven/grpc` (cliente) precisam consumir os stubs gerados.

## Decisão

Configurar `option java_package = "com.example.contracts.product.v1";` no arquivo `product_catalog.proto`, posicionando
as classes geradas em um pacote dedicado de contratos IDL **fora** do `basePackage`
(`com.example.kotlin_spring_grpc_template`).

## Alternativas Consideradas

### Gerar Protobuf dentro de `com.example.kotlin_spring_grpc_template.product.driver.grpc.proto`

- **Prós:** Mantém todo o código sob o mesmo prefixo de pacote.
- **Contras:** Impede `order/driven/grpc` de importar os stubs sem violar o isolamento de camadas (`Driver` não pode ser
  acessado por `Driven`) e o isolamento de módulos (`order` não pode depender de `product`), além de falhar
  `GeneralCodingRules` no código gerado pelo `protoc`.
- **Motivo da rejeição:** Quebra o isolamento entre Bounded Contexts e força exceções artificiais no
  `HexagonalArchitectureTest`.

### Gerar Protobuf dentro de `com.example.kotlin_spring_grpc_template.shared`

- **Prós:** Seria acessível por `product` e `order`.
- **Contras:** Viola `sharedKernelShouldBePureAndIndependent` (que exige pureza absoluta sem dependências de
  `com.google.protobuf` ou `io.grpc`) e contraria o `ARCHITECTURE.md`, que proíbe compartilhar DTOs de transporte via
  `shared/`.
- **Motivo da rejeição:** Compromete a pureza do kernel `shared`.

### Modificar o `HexagonalArchitectureTest` para ignorar pacotes gerados internos

- **Prós:** Permitiria manter um subpacote `com.example.kotlin_spring_grpc_template.proto`.
- **Contras:** Viola a diretriz do template `ARCHITECTURE.md` de alterar apenas a declaração `package` na linha 1 do
  `HexagonalArchitectureTest` e enfraquece a governança de contenção estrutural.
- **Motivo da rejeição:** Desnecessário quando o contrato IDL é modelado como pacote externo (espelhando o cenário real
  de artefatos `*-proto.jar` ou Buf Schema Registry).

## Consequências

- `HexagonalArchitectureTest.kt` permanece fiel ao template original `HexagonalArchitectureTest.md` (exceto o `package`
  na linha 1 e a remoção recomendada de `.allowEmptyShould(true)` nas regras críticas).
- A blindagem do core continua efetiva: `domainShouldBePure`, `applicationShouldOnlyDependOnDomainAndStdlib` e
  `sharedKernelShouldBePureAndIndependent` usam *whitelist* estrita e bloqueiam qualquer import de
  `com.example.contracts..` no Core.
- `product` e `order` permanecem independentes no código Kotlin, prontos para extração futura em repositórios ou
  microsserviços separados mantendo o mesmo contrato `.proto`.

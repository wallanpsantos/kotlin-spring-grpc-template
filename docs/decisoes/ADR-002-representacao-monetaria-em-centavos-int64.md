# ADR-002: Representação monetária em centavos (`int64`)

## Status

Aceito

## Data

2026-12-13

## Contexto

Tanto o catálogo de produtos (`product`) quanto os pedidos (`order`) manipulam valores monetários (preço unitário e
total do pedido) trafegados via Protocol Buffers (`proto3`), JSON REST e armazenados no PostgreSQL 18.4. Protocol
Buffers não possui um tipo primitivo decimal exato equivalente a `java.math.BigDecimal`.

## Decisão

Representar todos os valores monetários como inteiros de 64 bits na menor unidade monetária (`amountInCents: Long` no
domínio Kotlin, `int64 price_in_cents` no `.proto` e `BIGINT` no PostgreSQL), sempre acompanhados do código ISO-4217 em
3 letras maiúsculas (`currency`, padrão `"BRL"`). No módulo `order`, a multiplicação pelo volume
(`OrderMoney * quantity`) utiliza `Math.multiplyExact` para proteger contra *overflow* silencioso.

## Alternativas Consideradas

### Usar `double` ou `float` no Protobuf

- **Prós:** Tipo escalar nativo e imediato em `proto3`.
- **Contras:** Aritmética binária IEEE 754 gera imprecisões clássicas de arredondamento (ex.:
  `0.1 + 0.2 = 0.30000000000000004`), inaceitável para valores financeiros.
- **Motivo da rejeição:** Risco direto de corrupção de cálculos monetários.

### Usar `string` decimal (ex.: `"149.90"`) no Protobuf

- **Prós:** Preserva precisão arbitrária de `BigDecimal`.
- **Contras:** Exige *parsing* manual com risco de formatos inconsistentes (vírgula vs. ponto, casas decimais variáveis)
  e consome mais bytes no *wire format*.
- **Motivo da rejeição:** Complexidade desnecessária para um domínio com precisão fixa de duas casas decimais
  (centavos).

### Usar `google.type.Money` (`units` + `nanos`)

- **Prós:** Padrão conhecido do Google APIs para moedas com frações sub-centavo.
- **Contras:** Exige dependência extra (`com.google.api.grpc:proto-google-common-protos`), validações adicionais de
  sinal entre `units` e `nanos`, e adiciona atrito didático para um serviço de aprendizado.
- **Motivo da rejeição:** Overengineering para o escopo atual; a conversão futura é aditiva caso surja requisito de
  sub-centavos.

## Consequências

- Precisão exata garantida do banco de dados até o contrato binário Protobuf e respostas JSON.
- Elimina dependência de bibliotecas externas de moeda no Core (`domain` permanece 100% puro).
- Limitação explícita: adequado para moedas com escala de 2 casas decimais; moedas sem centavos (ex.: JPY) ou valores
  com frações menores que 1 centavo exigiriam revisão do modelo monetário.

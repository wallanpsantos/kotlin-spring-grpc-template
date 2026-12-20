# ADR-005: Contratos OpenAPI/Swagger em interfaces separadas das controllers

## Status

Aceito

## Data

2026-12-13

## Contexto

`ProductController` e `OrderController` acumulavam, na mesma classe, a delegação para as `InputPort`s e as anotações de
documentação (`@Tag`, `@Operation`). Ao detalhar a documentação (respostas `400`, `404`, `409`, `422` e `503` com
exemplos RFC 9457, descrição de parâmetros e validações), as anotações passariam a ocupar mais linhas que a lógica do
método.

Restrições do repositório que condicionam a solução:

- `HexagonalArchitectureTest` exige que toda classe em `..driver.web.controllers..` seja `@RestController` e termine
  com `Controller`, e que `@RestController`/`@Controller` existam apenas nesse pacote. Uma interface colocada nesse
  pacote violaria a regra.
- `..driver..` não pode importar `..domain..` nem `..config..`, e `shared/` não pode depender de bibliotecas externas
  (inclusive `io.swagger..`).
- Os exemplos de erro precisam refletir o JSON produzido por `config/web/GlobalExceptionHandler`
  (ver [ADR-004](ADR-004-traducao-unificada-de-erros-rfc9457-e-grpc-status.md)).

## Decisão

1. Criar uma interface `*OpenApi` por módulo em `<modulo>/driver/web/openapi/` (`ProductOpenApi`, `OrderOpenApi`). Ela
   concentra o contrato HTTP inteiro: `@Tag`, `@RequestMapping`, `@PostMapping`/`@GetMapping`, `@Operation`,
   `@ApiResponses`, `@Parameter`, `@PathVariable("id")`, `@RequestParam("...", ...)` e `@Valid @RequestBody`.
2. As controllers permanecem em `driver/web/controllers/` apenas com `@RestController`, o construtor com as
   `InputPort`s e `override fun ...`, sem repetir anotações.
3. DTOs web recebem `@Schema` na classe e `@field:Schema` nas propriedades. `PageResult` (em `shared/`) não recebe
   anotações; o Springdoc infere `PageResultProductWebResponse` a partir do tipo de retorno.
4. O schema `ProblemDetail` é enriquecido uma única vez em `config/openapi/OpenApiConfig` por um `OpenApiCustomizer`,
   adicionando `errorCode`, `category`, `timestamp` e `fields`. As interfaces apenas referenciam
   `org.springframework.http.ProblemDetail` com `application/problem+json`.

## Alternativas Consideradas

### Manter anotações Swagger na própria controller

- **Prós:** nenhum arquivo novo; documentação ao lado do método.
- **Contras:** a controller deixa de ser legível quando cada operação documenta de três a cinco respostas com
  exemplos.
- **Motivo da rejeição:** objetivo explícito de reduzir a poluição da controller.

### Interface com apenas anotações Swagger, mantendo mapeamentos Spring Web e `@Valid` na controller

- **Prós:** o roteamento continua visível na controller; menor dependência de herança de anotações de parâmetro.
- **Contras:** `@RequestMapping`, verbos HTTP e parâmetros ficam duplicados entre interface e classe, e a controller
  continua carregando anotações.
- **Motivo da rejeição:** a interface foi escolhida como contrato completo para ter uma única fonte do contrato HTTP.

### DTO local de erro por módulo (`*ErrorWebResponse`) em vez de `ProblemDetail`

- **Prós:** dispensa o `OpenApiCustomizer`.
- **Contras:** duplica a estrutura de erro em `product` e `order` com classes que nenhuma controller retorna.
- **Motivo da rejeição:** o Swagger deve descrever o `ProblemDetail` realmente devolvido pelo `GlobalExceptionHandler`.

### Interface dentro de `driver/web/controllers/`

- **Contras:** viola `webControllersShouldBeProperlyPlacedAndNamed` (exige `@RestController` e sufixo `Controller`).
- **Motivo da rejeição:** alterar regras do `HexagonalArchitectureTest` exige aprovação explícita e não é necessário.

## Consequências

- `ProductController` e `OrderController` ficam restritas à delegação; o contrato HTTP tem um único lugar por módulo.
- A herança de `@RequestMapping`, `@Valid`, `@RequestBody`, `@PathVariable` e `@RequestParam(defaultValue = ...)` a
  partir de interfaces Kotlin foi verificada por `ProductControllerTest` e `OrderControllerTest`
  (`@WebMvcTest`); o contrato gerado foi verificado em `ProductGrpcAndOrderIntegrationTest` (`/v3/api-docs`).
- Armadilhas conhecidas:
    - Em `@Parameter(schema = Schema(...))`, omitir `type` faz o Springdoc publicar `page` e `size` como `string`;
      por isso `ProductOpenApi.list` declara `type = "integer"`.
    - Informar `Schema(implementation = PageResult::class)` no `200` da listagem apagaria o tipo genérico
      `ProductWebResponse`; o `200` é declarado sem `content`.
    - O Springdoc coleta automaticamente as `@Tag(name, description)` das interfaces `*OpenApi` (mantendo
      `config/openapi/OpenApiConfig.kt` desacoplado dos módulos de exemplo `product` e `order`, utilizando URL de servidor
      relativa `/`) e as ordena alfabeticamente no documento gerado.
- Os `@ExampleObject` são texto estático: nada no build garante que continuem iguais ao JSON do
  `GlobalExceptionHandler` se ele mudar. A sincronização é manual.
- Novos endpoints REST devem seguir o mesmo padrão (interface `*OpenApi` + controller enxuta).

# Departamento Pessoal

## Ambiente

- Java 21
- MySQL 8 em `localhost:3306`
- Perfil padrão: usa `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`
- JWT: use `APP_SECURITY_JWT_SECRET` com ao menos 32 bytes

## Perfis

- `local`: ativa seed demo com `admin@local` / `admin123`
- `test`: usa H2 em memória

## Execução

```bash
mvn test
```

Forçar migração do banco:

```bash
mvn flyway:migrate -Dflyway.url=jdbc:mysql://localhost:3306/departamento_pessoal?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC -Dflyway.user=root -Dflyway.password=passwd
```

Para rodar local:

```bash
set SPRING_PROFILES_ACTIVE=local
mvn spring-boot:run
```

## Endpoints

- `POST /api/v1/auth/login`
- `GET /api/v1/auth/me`
- `GET/POST/PUT/DELETE /api/v1/companies`
- `GET/POST/PUT/DELETE /api/v1/workers`

`GET /api/v1/workers` aceita os filtros opcionais `name` e `active`. `name`
busca parte do nome sem diferenciar maiúsculas/minúsculas e remove espaços nas
extremidades; se ambos os filtros forem informados, eles são combinados. `active`
aceita `true` ou `false`; sem esse parâmetro, a listagem inclui colaboradores
ativos e inativos. Um valor inválido para `active` retorna HTTP 400. A listagem
filtra antes de paginar; por padrão usa `page=0` e `size=20`, limitando `size`
a 100. Exemplo: `GET /api/v1/workers?name=ana&active=true`.

## Folha — primeiro corte de simulação

Este módulo é **SOMENTE SIMULAÇÃO**. Não é apto a pagamento nem a obrigações legais,
fiscais ou trabalhistas. Não calcula salário-base, proporcionalidade, tributos,
benefícios ou rubricas legais; nenhum desses valores deve ser inferido a partir
do cadastro do colaborador. Proventos e descontos são lançamentos manuais.

Todos os endpoints abaixo exigem JWT com role `ADMIN` ou `DP`. A empresa é sempre
obtida do claim `companyId` do token, inclusive para `ADMIN`; o cliente não envia
`companyId` para folha ou lançamento. Competência é ano/mês, sem dia, e há uma
folha regular por empresa e competência. O banco também impõe a unicidade.

- `POST /api/v1/payrolls` — cria folha aberta. Exemplo: `{"year":2026,"month":11}`.
- `GET /api/v1/payrolls?year=2026&month=11` — consulta pela competência.
- `GET /api/v1/payrolls/{id}` — consulta a folha no escopo da empresa do token.
- `POST /api/v1/payrolls/{id}/entries` — inclui lançamento manual.
- `PUT /api/v1/payrolls/{id}/entries/{entryId}` — altera lançamento aberto.
- `DELETE /api/v1/payrolls/{id}/entries/{entryId}` — remove lançamento aberto.
- `POST /api/v1/payrolls/{id}/preview` — `ABERTA` → `PREVIA`.
- `POST /api/v1/payrolls/{id}/check` — `PREVIA` → `CONFERIDA`.
- `POST /api/v1/payrolls/{id}/close` — `CONFERIDA` → `FECHADA`.

Corpo de lançamento: `{"workerId":"<uuid>","type":"PROVENTO","description":"Ajuste manual","amount":100.00}`.
`type` aceita `PROVENTO` ou `DESCONTO`; o valor precisa ser positivo, `BigDecimal`,
até duas casas decimais. O trabalhador precisa pertencer à empresa do token.
Cada total de proventos ou descontos deve caber em `decimal(19,2)`; uma alteração
que exceda esse limite é rejeitada e revertida.
A resposta apresenta `earningsTotal`, `deductionsTotal` e `netTotal` (proventos
menos descontos), entradas atuais, `calculationVersion`, estado e um aviso de
simulação. O fechamento registra um snapshot JSON com entradas, valores,
competência e versão; fechado, o histórico não pode ser editado nem reaberto por
esta API. Transições fora de ordem e edições de lançamentos fora do estado
`ABERTA` retornam conflito
HTTP 409. Folha/colaborador fora do escopo retornam 404, sem revelar outro
inquilino. Token sem autenticação válida retorna 401, role não permitida retorna
403 e corpo/parâmetros inválidos retornam 400.

O snapshot preserva também o nome do trabalhador no fechamento. A lista de
entradas fora do snapshot usa o cadastro atual, cujo nome pode mudar depois.
As referências dos lançamentos impedem no banco a exclusão ou transferência de
empresa de um trabalhador que já esteja associado a uma folha.

Exemplo resumido da resposta:

```json
{
  "id": "<uuid>",
  "year": 2026,
  "month": 11,
  "status": "ABERTA",
  "calculationVersion": 0,
  "earningsTotal": 0.00,
  "deductionsTotal": 0.00,
  "netTotal": 0.00,
  "entries": [],
  "closedAt": null,
  "snapshot": null,
  "simulationOnly": true,
  "disclaimer": "SOMENTE SIMULAÇÃO — não apta a pagamento ou obrigações legais."
}
```

Os bloqueios pessimistas por empresa na criação e por folha nas mutações
serializam operações concorrentes; a versão otimista da entidade permanece como
proteção adicional. Restrições Flyway impedem competências duplicadas,
valores inválidos e associações entre empresas diferentes. O MVP não fornece
auditoria de reabertura/ajustes pós-fechamento, motor de cálculo, rubricas com
incidências, processamento por trabalhador, exportação ou integração externa.
Correções posteriores exigem desenho de ajuste/auditoria antes de serem
implementadas. A revisão por role não substitui controles de segregação de
funções do processo de DP.

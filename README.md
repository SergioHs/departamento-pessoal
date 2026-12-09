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
- `GET /api/v1/payrolls?year=2026&month=11` — consulta pela competência e mantém
  a resposta completa, incluindo lançamentos e snapshot quando houver.
- `GET /api/v1/payrolls?year=2026` — histórico paginado da empresa do token,
  resumido (sem lançamentos nem snapshot). `year` é obrigatório para o histórico;
  `month` sem `year` retorna HTTP 400. Filtros opcionais: `status` (`ABERTA`,
  `PREVIA`, `CONFERIDA` ou `FECHADA`), `page` (padrão `0`) e `size` (padrão
  `20`, mínimo `1`); `size` solicitado acima de `100` é limitado a `100`.
  `page` negativo ou `size` abaixo de `1` retorna HTTP 400, assim como status
  inválido. A ordem é fixa por mês
  decrescente. A resposta contém
  `content` com `id`, `year`, `month`, `status`, `calculationVersion`,
  `earningsTotal`, `deductionsTotal`, `netTotal` e `closedAt`, além de `page`,
  `size`, `totalElements` e `totalPages`. Exemplo:
  `GET /api/v1/payrolls?year=2026&status=FECHADA&page=0&size=20`.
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

## Rescisão contratual — MVP de simulação

**SOMENTE SIMULAÇÃO:** não é apta a pagamento ou obrigações legais, fiscais ou
trabalhistas. Não verifica elegibilidade nem calcula INSS, IRRF, FGTS ou multas.
Os dados e resultados precisam de revisão profissional; não representam cálculo
rescisório legal completo. O tipo informado não altera as fórmulas.

Os endpoints exigem JWT com role `ADMIN` ou `DP`; `companyId` vem exclusivamente
do token e não integra o corpo. Consultas e mutações são isoladas por empresa,
inclusive para ADMIN. Rescisão ou trabalhador de outra empresa retornam 404;
filtro por trabalhador também exige trabalhador existente na empresa.

- `POST /api/v1/terminations`: cria simulação aberta.
- `GET /api/v1/terminations`: lista paginada da empresa; `?workerId=<uuid>` é
  opcional e filtra dentro da empresa do token. A paginação usa `page=0` e
  `size=20` por padrão; `page` não pode ser negativo e `size` deve estar entre
  1 e 100. O offset `(long) page * size` não pode exceder 100000. A ordenação é
  estável por criação e identificador. A resposta contém `content`, `page`,
  `size`, `totalElements` e `totalPages`. Parâmetros inválidos ou offset acima
  do limite retornam HTTP 400. Exemplo:
  `GET /api/v1/terminations?workerId=<uuid>&page=0&size=20`.
- `GET /api/v1/terminations/{id}`: consulta uma simulação.
- `PUT /api/v1/terminations/{id}`: substitui todos os dados de uma aberta.
- `POST /api/v1/terminations/{id}/close`: fecha e sela snapshot.

Exemplo de corpo obrigatório para criação e substituição:

```json
{
  "workerId": "<uuid>",
  "terminationDate": "2026-11-30",
  "terminationType": "DISPENSA_SEM_JUSTA_CAUSA",
  "referenceSalary": 3000.00,
  "workedDays": 15,
  "thirteenthMonths": 11,
  "vacationMonths": 6,
  "vacationDays": 0,
  "noticeDays": 30,
  "otherEarnings": 0.00,
  "otherDeductions": 100.00
}
```

Tipos aceitos: `DISPENSA_SEM_JUSTA_CAUSA`, `PEDIDO_DE_DEMISSAO`,
`JUSTA_CAUSA`, `ACORDO_MUTUO`, `TERMINO_DE_CONTRATO`. A data deve ser igual
ou posterior à admissão. Salário de referência é positivo; outros valores
monetários são não negativos. Todos cabem em decimal(19,2), com no máximo duas
casas. Dias trabalhados e de férias vão de 0 a 30, meses de 0 a 12 e dias de
aviso de 0 a 90. Salário e períodos são confirmados no request, nunca inferidos
do cadastro. `Worker.active` não é alterado.

Cada componente é arredondado para duas casas com HALF_UP, antes da soma:

- `saldoSalario = referenceSalary * workedDays / 30`
- `decimoTerceiro = referenceSalary * thirteenthMonths / 12`
- `feriasProporcionais = referenceSalary * vacationMonths / 12`
- `adicionalFeriasProporcionais = feriasProporcionais / 3`
- `feriasAbono = referenceSalary * vacationDays / 30`
- `adicionalFeriasAbono = feriasAbono / 3`
- `avisoIndenizado = referenceSalary * noticeDays / 30`

`earningsTotal` soma os sete componentes e `otherEarnings`; `deductionsTotal`
é `otherDeductions`; `netTotal` é a diferença e pode ser negativo. Totais fora
de decimal(19,2) são rejeitados.

A resposta contém id, trabalhador e nome, todos os campos de entrada, os sete
componentes acima, os três totais, `status`, `calculationVersion`, `version`,
`closedAt`, `snapshot`, `simulationOnly: true` e `disclaimer`. Exemplo parcial
para o corpo acima:

```json
{
  "status": "ABERTA",
  "saldoSalario": 1500.00,
  "decimoTerceiro": 2750.00,
  "feriasProporcionais": 1500.00,
  "adicionalFeriasProporcionais": 500.00,
  "feriasAbono": 0.00,
  "adicionalFeriasAbono": 0.00,
  "avisoIndenizado": 3000.00,
  "earningsTotal": 9250.00,
  "deductionsTotal": 100.00,
  "netTotal": 9150.00,
  "calculationVersion": 1,
  "closedAt": null,
  "snapshot": null,
  "simulationOnly": true,
  "disclaimer": "SOMENTE SIMULAÇÃO — não apta a pagamento ou obrigações legais, fiscais ou trabalhistas."
}
```

Criação e substituição recalculam os valores e incrementam `calculationVersion`;
`version` é a versão otimista da entidade. Apenas uma rescisão `ABERTA` por
empresa e trabalhador é permitida; após fechamento pode ser criada outra.
Bloqueios pessimistas serializam mutações por empresa e o banco impõe unicidade
da aberta e associação trabalhador/empresa. Fechamento registra entradas, nome
do trabalhador, componentes, totais, versão, data e aviso no snapshot JSON;
fechada não pode ser editada nem fechada novamente (409). O nome na resposta
fechada vem do snapshot; aberta usa o cadastro atual. Referências impedem a
exclusão ou transferência do trabalhador enquanto houver histórico associado.
Dados inválidos ou totais excedidos retornam 400, sem autenticação 401 e role
inadequada 403. Não há reabertura, ajustes auditados, cálculo de incidências,
pagamento nem integração externa.
A data de admissão é validada na criação e substituição; alterações posteriores
no cadastro do trabalhador não recalculam nem revalidam simulações existentes.

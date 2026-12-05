# SIGA (Edubox) — API para encarregados de educação

Mapeado a 2026-12-05 a partir do frontend público (`siga.edubox.pt`, `nodeN.siga.edubox.pt/webapp`)
e de pedidos de **leitura** feitos com uma conta real de encarregado (Município de Sintra, `node2`).
API não documentada e não oficial: pode mudar sem aviso.

Termos e Condições: https://edubox.pt/documentos/termos-e-condicoes-siga (v1, 16/06/2023).

## 1. Autenticação

### 1.1 Login central

```
POST https://siga.edubox.pt/api/Login
X-API-Key: 8bb8a6fa-2653-4099-a2cc-0805feb7b4a9      # chave pública embutida no frontend (ENVIRONMENT.API.AppKey)
Content-Type: application/json

{"username": "...", "password": "...", "passwordIsPlaintext": true, "recaptchaResponse": null}
```

Resposta (`resultOperation` 2 = sucesso):

```json
{"resultOperation": 2, "resultObject": {
  "redirect": "https://node2.siga.edubox.pt/backoffice/memberlogin.aspx?IsSigaCentral=..&IdUser=..&SessionToken=..",
  "idUserCentral": 0, "firstLogin": false, "email": "...", "serverIP": "...", "node": "...",
  "requiresAndIsMissingCaptcha": false }}
```

- Sem `X-API-Key` → `401`.
- reCAPTCHA só é exigido após falhas (`requiresAndIsMissingCaptcha: true`). A app deve tratar este
  caso (ex.: WebView com o reCAPTCHA) e evitar tentativas repetidas.
- `firstLogin: true` → utilizador tem de definir password (fora do âmbito da app).
- O host do `redirect` indica o **node do município** (`node1`, `node2`, ...).

### 1.2 Sessão no node do município

1. `GET redirect` (seguir redirects) → cookies `ASP.NET_SessionId`, `.ASPXAUTH`, `SIGA_*_URL`
   e URL final `https://nodeN.siga.edubox.pt/webapp/initialize?guid=<GUID>`.
2. Trocar o GUID por sessão:

```
POST https://nodeN.siga.edubox.pt/Services/WSSiga2020/SIGAService2020.svc/AutoLogin
{"Token": "", "Parameters": "{\"Login\":\"\",\"AccessCode\":\"\",\"GUID\":\"<GUID>\"}"}
```

`ResponseObject` (UserInfo) contém, entre outros:

| Campo | Uso |
|---|---|
| `AuthToken` | token para todos os pedidos seguintes |
| `IdUser` | id do encarregado |
| `IdUserChilds` / `IdUserChildsEncrypted` | ids (e ids cifrados) dos educandos |
| `IdProject` | id do município (Sintra = 174) |
| `IdSchool`, `IdSchoolYear`, `SchoolYearDescription` | contexto atual |
| `IdLanguage`, `IdUserType` (6 = EE) | |
| `MasterMenu` | menus disponíveis (ver §3) |
| `UserExtra.UserToken` | token adicional usado por alguns métodos de refeições |

3. Logout: `SIGAService2020.svc/SIGA2020_Logout` com `{"Token": AuthToken, "Parameters": "{}"}`.

## 2. Dois estilos de chamada

**A) Webservice central** (`SIGAService2020.svc/<Método>`), sempre `POST`:

```json
{"Token": "<AuthToken>", "Parameters": "<JSON serializado como string>"}
```

Resposta: `{"ResponseCode": 1|2|4|..., "ResponseMessage": "SUCCESS|ERROR|NODATA", "ResponseObject": ...}`
(1 = sucesso, 2 = erro, 4 = sem dados).

**B) Microserviços** (`https://nodeN.siga.edubox.pt/apis/<serviço>/...`), GET com query string ou POST JSON:

```
Authorization: Basic <AuthToken>
```

Serviços: `requisitions`, `common`, `communications`, `candidaturas`, `payshopctt`, `socialservices`,
`Transports`, `digitalvoucher`, `subscriptions`, ...

## 3. Menu do encarregado → chamadas

| Menu (`Path`) | Chamadas principais |
|---|---|
| Início `/dashboard` | `GET_DASHBOARD_Saldo`, `GET_DASHBOARD_ScheduleSummary`, `GET_Faturas`, `GET_UserUnits`, notificações |
| Marcações `/schedules` | `requisitions/CalendarGeneric` (GET/POST), `GET_ProjectAndUserPlates`, `GET_Year_UserPickPeriods`, `common/Balance/GET_UserBalance` |
| Ementas `/menus` | `GET_Year_UserFirmsMenus` |
| Pagamentos EE `/payments` | `GET_Faturas`, `GET_Referencias`, `GET_ConsultaMovimentos`, `GET_MapaConsumos*` |
| Notificações `/notifications` | `communications/UserNotifications/*` |
| Área pessoal `/personal` | `Users/GET_PersonalInfo`, `GET_UnitsEchelonByIdUserForMyDataEE` |
| Candidaturas EE `/applications/users` | `candidaturas/*` (não explorado) |

## 4. Métodos testados (leitura)

Notação: `child` = `IdUserChilds[i]`, `childE` = `IdUserChildsEncrypted[i]`, `ut` = `UserExtra.UserToken`.

### Dados do utilizador (nomes e fotografias dos educandos)
`GET_UserData` — `{"IdUserEncrypted": <IdUserEncrypted do encarregado, vindo do AutoLogin>}` (estilo `{Token, Parameters}`, com o `AuthToken`)
→ `ResponseObject.ChildUsers[]` (campos confirmados pelo frontend): `IdUser`, `ShortUserName`, `UserName`, `UserDescription`,
`IdUserType`, `Photo`, `Login`, `IdSchool`, `School`, `IdSchoolGrade`, `SchoolGrade`, `IdGrade`, `Grade`, `IdClass`, `Class`,
`ClassStartDate`, `ClassEndDate` (e `NIF`, que a app **nunca** guarda nem usa). **Não existe `Name`**: `UserName` é o nome
completo e `ShortUserName` o nome curto. A app usa `UserName` (senão `ShortUserName`) como nome do educando, `Photo` (base64,
com ou sem prefixo `data:image/...;base64,`, ou URL), `School`, `SchoolGrade`/`Grade` (ano de escolaridade) e `Class` (turma);
escola, ano e turma ajudam a associar o mesmo educando ao Inovar. O AutoLogin não traz os nomes (só `IdUserChilds`);
se o `GET_UserData` falhar, a app usa "Educando N".

### Serviços/unidades do educando
`GET_UserUnits` — `{"IdUserEncrypted": childE, "UserToken": ut}`
→ `Units[].SubUnits[]` (ex.: unidade "refeições", subunidade "almoço" `IdSubUnit=2`), escalão, permissões,
`IdCalendarTypeRequisition`.

### Ementas
`GET_Year_UserFirmsMenus` — `{"IdUser": child, "IdSubUnit": -1}`
→ `MenuList[]`: `StartDate`, `EndDate`, `FileUrl` (PDF público em `/Ementas_Public/<IdProject>/<IdFirm>/<guid>.pdf`),
`Firm`, `School`, `SubUnit`, `IsActual`, `PeriodType`.

### Refeições marcadas (calendário)
`GET https://nodeN.siga.edubox.pt/apis/requisitions/CalendarGeneric`
query: `IdUserEncrypted=childE&IdSubUnit=2&Date=<ISO>&UserToken=<ut>&IdSchool=<IdSchool>`
→ `ResponseObject.UserPickerDaysCollection[0].UserPickDays[]` (≈ um mês a partir de `Date`), por dia:

| Campo | Significado (inferido) |
|---|---|
| `Date` | dia |
| `Requisition` | `4` = refeição marcada; `-1` = sem marcação/não aplicável |
| `IsRequisitionLocked` | já não pode ser alterada (prazo, fatura, ...) |
| `IdPlate`, `Plate` | prato (ex.: 655 "Normal") |
| `FamilyValue` | preço para a família (ex.: 1.46) |
| `Echelon` | escalão ASE |
| `Attendance`, `IsAttendanceLocked` | presença registada |
| `FineValue`, `RequisitionWithFine`, `FineLimitReached` | multas por marcação fora de prazo |
| `IsRequisitionLockedByInvoice` | bloqueado por já estar faturado |
| `SetRequisition`, `SetAttendance` | flags usadas no POST de alteração |

Também devolve `Balance` (`Balance`, `ReservedBalance`, `AvailableBalance`, `HasWallet`) e `IsLocked`.

### Regras de marcação / pratos
`GET_ProjectAndUserPlates` — `{"IdUserEncrypted": childE, "Date": ISO, "ReturnUserPlates": true, "UserToken": ut, "IdSubUnit": 2}`
→ `SchoolCollection[]`: `LimitPickTime` (ex.: "10:00"), `SchoolPlates[]` com `WeekDayPeriodicity` ([1..5]),
`DaysInAdvance`, `DaysInAdvanceOnWorkingDays`; multas (`FineValue`, `FineLimit`, ...).

### Saldo
- `GET_DASHBOARD_Saldo` — Parameters = `[child]` (array simples) → `[{IdUser, Saldo}]`
- `GET apis/common/Balance/GET_UserBalance?IdUser=<childE>` → `TotalBalance`, `HasWallet`, `BalanceTypes[]`

### Resumo do mês
`GET_DASHBOARD_ScheduleSummary` — `{"IdsUsers": [child], "IdSubUnidade": 2, "StartDate": ISO, "EndDate": ISO}`
→ `TotalRequisitions`, `TotalPresences`.

### Faturas e referências
- `GET_Faturas` — `{"IdUser": child, "IdSchoolYear": .., "IdProject": .., "IdComprovativoHeader": null}`
  → `Documento[]`: `Codigo`, `DataEmissao`, `DataLimitePagamento`, `DataPagamento`, `PeriodoFaturacaoInit/End`,
  `ValorTotal`, `ValorAPagar`, `Estado`, `TipoNumerario` ("Referências Multibanco"), `Detalhes.Unidade[]`,
  `OutrosDocumentos[]` (recibos).
- `GET_Referencias` — `{"IdUser": child, "IdSchoolYear": .., "IdProject": ..}` → referências MB em aberto (NODATA se nada a pagar).
- `GET_ConsultaMovimentos` — devolveu ERROR com os parâmetros testados (falta descobrir `IdSchoolGrade`).

### Notificações
- `GET apis/communications/UserNotifications/GetNotificationsByIdsUser?idUser=<child>&startDate=YYYY-MM-DD&endDate=YYYY-MM-DD`
  → `[{IdNotificationUser, IdNotificationType, Name (HTML), SendDate, WasRead}]`
- `GET .../UserNotifications/GetNotificationsUnreadCount` → `[{IdUser, Total}]`
- `GetNotificationContent`, `SetReadingNotification` (POST) — não testados.

## 5. Escrita (NÃO testado)

Marcar/desmarcar refeições:

```
POST https://nodeN.siga.edubox.pt/apis/requisitions/CalendarGeneric
Authorization: Basic <AuthToken>
[ <UserPickerDaysCollection[0] com UserPickDays alterados (SetRequisition=true, Requisition=...)>, UserToken=ut ]
```

A webapp envia `[collection]` com `collection.UserToken = ut`. Requer teste cuidadoso antes de usar
(ex.: desmarcar e voltar a marcar um dia dentro do prazo). Pode haver confirmação de multa
(`SUBMIT_MEALS_WITH_FINE_CONFIRM`) quando fora de prazo.

## 6. Outros

- Ementas públicas sem login: `https://node1.siga.edubox.pt/webapp/menus` e PDFs em `/Ementas_Public/...`.
- Código de barras Payshop: `https://barcode.edubox.pt/barcode/png?value=<ref>&type=code128...`.
- Configuração por ambiente embutida no bundle JS (`ENVIRONMENT.API.*.EndPoint`).

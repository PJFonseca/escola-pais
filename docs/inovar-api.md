# Inovar Consulta (Inovar+) — API para encarregados de educação

Mapeado a 2026-12-05 a partir do frontend público (`<agrupamento>.inovarmais.com/consulta/app/`,
AngularJS, bundle `all.min.js`) e de pedidos de **leitura** feitos com uma conta real de encarregado
de um agrupamento do concelho de Sintra. API não documentada e não oficial: pode mudar sem aviso.

Base: `https://<agrupamento>.inovarmais.com/consulta/api/`

Referências da comunidade (não oficiais):
- https://github.com/didi600alves/InovarConsulta
- https://github.com/diogotcorreia/inovarmais-discord-bot (2020)

## 1. Cabeçalhos obrigatórios

Todos os pedidos levam (interceptor `requestInterceptor` do frontend):

| Cabeçalho | Valor |
|---|---|
| `X-FESTMANI` | `base64( HMAC-SHA256( key = "0c24b08e-d78b-4d53-96a6-68db2bf2611f", msg = data UTC "YYYYMMDD" ) )` — chave pública embutida no frontend (função `TK()`); o valor muda todos os dias |
| `Authorization` | `Bearer<token>` — **sem espaço** entre `Bearer` e o token (é assim que o frontend envia) |

```kotlin
fun festmani(now: Instant = Instant.now()): String {
    val day = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC).format(now)
    val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(KEY.toByteArray(), "HmacSHA256")) }
    return Base64.getEncoder().encodeToString(mac.doFinal(day.toByteArray()))
}
```

## 2. Autenticação

Seguir **exatamente** o fluxo do browser — sem o passo 2 o login devolve `401`:

1. Gerar um `sessionId` (UUID v4; o frontend guarda-o em `localStorage.mySessionId`).
2. Verificar se é preciso reCAPTCHA:
   ```
   POST login/isUserBurned        {"UserEmail": "<sessionId>"}
   → {"BurnedUser": false}
   ```
   Se `BurnedUser: true`, o frontend mostra reCAPTCHA (`login/getReCapKey/`, `login/validReCapKey/`).
   A app deve, nesse caso, abrir uma WebView em vez de tentar outra vez.
3. Login:
   ```
   POST loginFU/
   Authorization: Basic base64(user:pass)
   X-FESTMANI: ...
   {"username": base64(user), "password": base64(pass), "sessionId": base64(sessionId), "ssoFlow": null}
   ```
   Em caso de falha o frontend regista-a com `POST login/registFailure {"UserEmail": sessionId}`.

Resposta (`IsValid: true`):

| Campo | Uso |
|---|---|
| `token` | JWT para `Authorization: Bearer<token>`; validade 1 h (`Exp - Iat = 3600`) |
| `Alunos[]` | educandos: `idAluno`, `IsEE`, `Parentesco`, `podeJustificarFaltas`, `podeReceberMensagens`, `temAcessoFaturacao` |
| `AlunoId` | `0` quando o utilizador tem de escolher educando (fluxo `studentPicker`) |
| `Aluno`, `Matriculas` | preenchidos quando há só um aluno direto |
| `IsAdmin`, `IsInovar` | perfis de escola (fora do âmbito) |

4. Escolher educando:
   ```
   GET studentPicker/           → [{idAluno, nome, processo, foto (JPEG base64), TotalFaltas, TotalInjustificadas, ...}]
   GET studentPicked/<idAluno>  → {Aluno: {AlunoId, Processo, Nome, Avatar}, Matriculas: [...], token: null, ...}
   ```
   ⚠️ `studentPicked` devolve `token: null` — **continua-se a usar o token do login**.

`Matriculas[]` (uma por ano letivo; usar a de `AnoLectivo` mais alto):
`MatriculaId`, `TurmaId`, `AnoLectivo`, `AnoLectivoDescricao`, `Turma`, `TipoEnsino` (1 = básico regular),
`Escalao`, `IsSecundario`, `DTPodeAtenderEE`, `EEPodeSolicitarReuniaoDT`, ...

Notação abaixo: `M` = `MatriculaId`, `T` = `TipoEnsino`, `TU` = `TurmaId`, `A` = `AlunoId`.

## 3. Endpoints testados (leitura)

| Pedido | Resultado | Notas |
|---|---|---|
| `GET aluno/conf/menus/` | ✅ `[{Id, Visible}]` (63 itens) | menus ativos **neste agrupamento** — usar para esconder secções |
| `GET agenda/semana/{M}/{T}` | ✅ semana atual | **horário + testes + faltas** (ver §4) |
| `GET agenda/{M}/{T}` | — | agenda completa (não testado) |
| `GET infos/datas/{M}/{T}` | ✅ `[{Data, Descricao, GroupId, DataPrettyPrint}]` | datas importantes (início/fim de semestres) |
| `GET infos/avisos/{M}/{T}` | ✅ lista (vazia no teste) | avisos da escola |
| `GET assiduidade/{M}/{T}` | ✅ por disciplina | `FI` injustificadas, `FJ` justificadas, `FM` material, `FD` disciplinares, `FP` pontualidade, `TPC`, `RI/RJ`, `MI/MX` (limites); `RequestDetails` → `faltas/{M}/{T}/{DisciplinaId}` |
| `GET faltas/historico/{M}/{T}` | ✅ lista (vazia no teste) | histórico de faltas |
| `GET avaliacao/global/{M}/{T}` | ✅ por disciplina | `NomeDisciplina`, `P1..P3` (períodos), `S1/S2` (semestres), `T1..T4`, `CIF`, `Ex1/Ex2`, `NF`, `Situacao` |
| `GET comportamento/{M}/{T}` | ✅ `{Comportamentos[], Legenda, NextRequest}` | ocorrências de comportamento |
| `GET documentos/{A}/{TU}/{T}` | ✅ lista (vazia no teste) | documentos; download via `POST documentos/download` |
| `GET Mensagens/` | ✅ lista (vazia no teste) | mensagens; marcar lida: `GET MarcaMensagemLida/{id}` (escrita, não testado) |
| `GET MensagensPorLer/` | ✅ número | contador de não lidas |
| `GET sumarios/{M}/{T}/{?}/{dataDesde}` | ⛔ `401 Unauthorized by configuration` | **desativado pelo agrupamento** para EE |
| `GET notas/{M}/{T}` | ⛔ `401 Unauthorized by configuration` | idem |
| `GET circular/{A}` | ⛔ `403` | circulares não ativas/autorizadas neste agrupamento |
| `GET firstpage/` | ❌ `404` | já não existe |

`Unauthorized by configuration` não é erro de autenticação: o agrupamento escolheu não mostrar essa
informação a encarregados. A app deve tratar estes casos como "não disponível nesta escola".

### Agenda completa (`agenda/{M}/{T}`) — por confirmar

O frontend oficial tem `agendaFactory.getAgendaAgrupada(M, T)` = `GET ../api/agenda/{MatriculaId}/{TipoEnsino}` (a semana
usa `getAgendaAgrupadaDestaSemana` = `agenda/semana/{M}/{T}`). **Não foi testada com conta real**: o formato dos itens é
presumido igual ao da semana (`Fonte` 3 = aula, 1 = teste; `Inicio`/`Termo` em UTC). A app lê-a de forma defensiva
(array simples, `{Eventos:[...]}` ou eventos agrupados por dia: procura objetos com `Inicio`), funde repetidos e, se
falhar ou vier vazia, usa a semana corrente. A resposta é grande: fica em cache cerca de 6 horas (a sincronização em
segundo plano corre poucas vezes por dia). Tempos letivos sem disciplina (ex.: 12:30–13:15) não são mostrados no horário.

## 4. Agenda da semana (`agenda/semana/{M}/{T}`)

Lista de eventos da semana corrente. Cada item:

| Campo | Significado |
|---|---|
| `Fonte` | `3` = **aula** (horário); `1` = **teste/avaliação** marcado (`Titulo` ex.: "Teste de Matemática, <professor>") |
| `Disciplina`, `Professor`, `Titulo`, `Informacao` | |
| `Inicio`, `Termo` (UTC ISO), `InicioPrettyPrint`, `TermoPrettyPrint` | horário do tempo letivo |
| `TemFalta`, `TipoFalta`, `DescricaoFalta`, `DetalheFaltas`, `TemFaltaInjustificavel` | falta marcada nesse tempo |
| `PodeJustificarFaltas`, `EEPodeEnviarMensagensDocentes`, `PodeEnviarInformacao` | permissões do EE |

É a fonte de dados do widget "Horário desta semana" da página inicial. (`horario/{..}/{..}/{..}/{..}`
existe no frontend mas não é usado.)

## 5. Escrita (NÃO testado)

- Justificar faltas: `POST faltas/justificacao/` (+ anexos `faltas/justificacao/anexos?IDMatricula=`).
- Mensagens a docentes / DT: `chat/enviar/`, `agenda/enviar/`.
- Pedido de reunião/atendimento com DT: `atendimento/pedir/`.
- Circulares: `circular/participa`, `circular/vista`.
- Atualização de dados / renovação de matrícula: `atualizadados/*`, `renovacao/*`.

## 6. Notas para a app

- O endereço é **por agrupamento** (`<agrupamento>.inovarmais.com`): pedir ao utilizador ou manter uma lista.
- Token dura 1 h → refazer login quando expira (credenciais no Android Keystore).
- Associar com o SIGA: `studentPicker` devolve o nome completo; a matrícula indica ano e turma.
- Logout: `login/logoutMade/{a}/{n}` (parâmetros por confirmar).
- Uma escola pode desativar secções (sumários, notas, circulares) — consultar `aluno/conf/menus/`.

## 7. Avaliações intercalares e de fim de período (confirmado com conta real, 2026-12-05)

Menus (ids em `aluno/conf/menus/`): `8295371B` "Notas ao longo do ano" (`/notas`), `B4472C86` "Avaliações intercalares"
(`/notasfimperiodointercalar`), `09485683` "Avaliações de fim de momento" (`/notasfimperiodo`).

| Pedido | Uso |
|---|---|
| `GET turmas/config/periodosPrincipais/{TurmaId}/{intercalar true\|false}/{TipoEnsino}` | ✅ `[{Id, numPeriodo, Designacao}]` ex.: `"1.ª Intercalar (1.º Semestre)"`, `"1.º Semestre"` |
| `GET sintese/{MatriculaId}/{TurmaId}/{TipoEnsino}/{PeriodoId}/{intercalar}` | ✅ `{Disciplinas:[{Id, GrupoOpcaoId, Nome, Nota (ex.: "B", "MB", "S"), DescricaoNota ("Bom", "Muito Bom", "Suficiente"), Sintese (texto do professor), EAtividadeExtra}], Apreciacao, Medidas}` — disciplinas sem nota vêm com `Nota: ""` |
| `GET avaliacao/parametros/globais/{MatriculaId}/{PeriodoId}/{intercalar}` | parâmetros globais (ex.: comportamento, assiduidade) |
| `GET avaliacao/parametros/{MatriculaId}/{TipoEnsino}/{PeriodoId}/{intercalar}/{DisciplinaId}/{GrupoOpcaoId}` | parâmetros de uma disciplina |
| `GET avaliacao/global/averbamentoFinal/{MatriculaId}` | `AverbamentoDescricao`, `AlineaDescricao` |
| `GET notas/{MatriculaId}/{TipoEnsino}` | notas ao longo do ano (neste agrupamento: `401 Unauthorized by configuration`) |

## 8. Ligação ao Inovar SIGE (cartão, acessos)
`GET sgi9auth/Redirect/{AlunoId}` (com o token do Consulta) devolve o URL do portal SIGE com um token
(`https://<agrupamento>.unicard.pt/portalunicard?token=…`, portal **Unicard SIGE**, ASP.NET MVC + Kendo).
No agrupamento testado o portal responde **500** a esse URL (o mesmo que o site mostra como "Não foi possível ligar ao
portal sige"); o login direto do portal (`/PortalUnicard/Account/Login`: `User`, `Password`, `Type`) usa credenciais
próprias do SIGE. API do SIGE por mapear.

### 8.1 App "Inovar Sige" (Android `com.magicbehaviour.inovarsige`, .NET MAUI): análise estática
- Inovar: `https://schoolappapi.inovarmais.com/` (`api/schoolapp/...`, OAuth `/token` + `/token/refresh`, cliente `inovarapp`).
- SIGE ("magic") no servidor do agrupamento: `https://<agrupamento>.unicard.pt/PortalUnicard/magic/...`
  (`magic/Sistema/Versao` responde sem login). Login: `magic/Autenticacao/LoginEncarregadoEducacao` (corpo aparente
  `{login, password}`). Dados: `magic/Acessos/ByUtilizadorID?utilizadorID=&linesPerPage=`,
  `magic/Utilizador/GetContasByUtilizadorID?utilizadorID=` (saldos), `magic/Carregamento/GetFaturas`.
- Confirmado num browser real (2026-12-05): o botão "sige" do Consulta → o portal devolve 500 neste agrupamento.
  O Consulta web não tem nenhuma página de acessos (rotas verificadas).
- Por confirmar: que credenciais aceita `LoginEncarregadoEducacao` e o formato das respostas.

### 8.2 Entradas/saídas e saldo via SIGE — fluxo REAL da app (só login Inovar; análise estática 2026-12-05)
A app "Inovar Sige" obtém a sessão SIGE **a partir do login do Inovar** — o backend do Inovar devolve o token do SIGE
já pronto (ponte feita no servidor). O utilizador só escreve o email+password do Inovar. Fluxo (`NewCardViewModel.OnSave`):

1. **Escolas (público, sem login):** `GET {identity}/api/schoolapp/escolas/comsige` (header `apikey`) →
   `EscolaServer{Name, uID, uriInovarAlunos, uriUnicard, uriKids, district, GUID}`. É daqui que vêm `uriInovarAlunos`
   (backend schoolapp da escola) e `uriUnicard` (portal SIGE da escola).
2. **Autenticar no Inovar:** `POST {uriInovarAlunos}api/schoolapp/token` com `{Login, Password}` → bearer + `NumerosDeIdentificacao` (processos). (`GetUserInfoAsync`→`AuthenticateAsync(area="schoolapp")`.)
3. **Alunos (a ponte):** `POST {uriInovarAlunos}api/schoolapp/alunos/V2/` com **Basic auth** `base64(login:password)` e corpo = lista de processos
   → `AlunoInovarServer[]`, cada um com `Nome, Turma, Curso, Escola, TipoDeEnsino, Foto, TipoRefeicoes, ValidadeCartao,
   UrlSige, IDAlunoSige, `**`TokenSige`**`, `**`RefreshTokenSige`**`, PodeJustificarFaltas, Perfil, Menus, Disciplinas`.
   **O `TokenSige` vem daqui, sem nº de cartão nem PIN.**
4. **Entradas/saídas:** `GET {UrlSige}magic/Acessos/ByUtilizadorID?utilizadorID={IDAlunoSige}&linesPerPage={n}&page={p}`
   com `Authorization: Bearer {TokenSige}` e header fixo `Token: {GlobalSetting.TOKEN_SIGE}`.
5. **Saldo/contas:** `GET {UrlSige}magic/Utilizador/GetContasByUtilizadorID?utilizadorID={IDAlunoSige}` (mesmos cabeçalhos);
   movimentos/faturas em `magic/Carregamento/*`. Renovar token SIGE: `magic/Autenticacao/RefreshJwt?refreshToken={RefreshTokenSige}`.

Nota: o caminho `magic/Autenticacao/LoginEncarregadoEducacao {NumeroCartao,Pin}` (modelo `PlayLoadLogin`) é só para quem
regista o cartão à mão; rejeita o email do Inovar. O caminho normal (acima) **não precisa de cartão nem PIN**, só do login
do Inovar. Formato exato das respostas de `magic/Acessos` e `GetContas` por confirmar em runtime (parsing defensivo na app).

### 8.3 Teste no dispositivo (2026-12-05) — o backend bloqueia clientes não oficiais
Instalada a app e lido o `logcat` (tag `SigeShape`), com a conta real:
- `escolas/comsige`: **200** em `https://schoolappapi.inovarmais.com/api/schoolapp/escolas/comsige` com `apikey` **e** `Token` = `22984ebe-790b-4dd4-97a9-04fbb0e0eac4`.
  Para este agrupamento devolve `uriInovarAlunos=https://aeescultorfsa.inovarmais.com/alunos/` e `uriUnicard=https://inovar.escultorfsa.pt/portalunicard/`
  (ou seja, o SIGE real é `inovar.escultorfsa.pt`, não `aeescultorfs.unicard.pt`).
- `POST {uriInovarAlunos}api/schoolapp/token` e `POST {uriInovarAlunos}api/schoolapp/alunos/V2/`: **403 com corpo vazio**, com o User-Agent `okhttp`.
  O servidor do agrupamento (`*.inovarmais.com`) rejeita pedidos que não venham da app oficial. A app oficial (.NET MAUI) usa o
  User-Agent por omissão do Android (Dalvik). **Replicar esse User-Agent seria fazer passar o nosso cliente pela app oficial para
  contornar um controlo de acesso do fornecedor — não é feito.** Logo, entradas/saídas e saldo ficam indisponíveis para um cliente
  independente, por decisão do servidor do Inovar, não por limitação da app. (Só a `escolas/comsige`, pública, responde a terceiros.)


**Confirmado no dispositivo (2026-12-07):** os 403 de `token` e `alunos/V2` vêm do **Cloudflare** (`Server: cloudflare`,
`CF-Ray`, corpo vazio, HTTP/2), não do servidor de origem. O Cloudflare (gestão de bots do Inovar) distingue o cliente pela
impressão digital TLS/HTTP2, por isso mudar o User-Agent (Dalvik ou navegador mobile) **não resolve**. A app oficial (.NET MAUI)
passa porque usa o Android System WebView que tem a impressão digital correta; o OkHttp da app escola-pais tem uma fingerprint
diferente e é bloqueado. Contornar essa proteção (forjar impressões digitais, usar WebView para enganar) seria **circunvenção
de um controlo de segurança do fornecedor** — não é feito, mesmo com a escola a autorizar o uso dos dados. Caminho legítimo:
pedir ao **Inovar** acesso oficial/autorizado (whitelist ou API). Até lá, entradas/saídas e saldo ficam indisponíveis num cliente
independente. Tudo o resto (API Consulta) continua a funcionar.

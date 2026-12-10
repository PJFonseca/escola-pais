# Sistema SIGE / Inovar / Unicard — referência técnica

*Atualizado: 7 de dezembro de 2026. Base: análise ao tráfego descriptografado da app oficial `com.magicbehaviour.inovarsige` ("Inovar Sige"), feita num telemóvel de teste, com autorização, a ler apenas dados do próprio educando.*

Este documento descreve, de forma consolidada, como a app oficial obtém os dados, para que se possa implementar um cliente (a app Escola Pais). Só contém factos finais verificados. O que ainda falta fazer está em [`sige-funcionalidades-todo.md`](sige-funcionalidades-todo.md). O contexto (autorização da escola, questão das chaves, minuta de pedido à edubox) está em [`sige-entradas-saidas.md`](sige-entradas-saidas.md).

Convenções: valores reais (tokens, saldos, nomes, números de documento) nunca são registados aqui; usam-se placeholders (`<idAluno>`, `<turma>`, `x,xx €`, `FSVC23/XXXXXX`).

## Índice

1. [Visão geral: três sistemas distintos](#1-visão-geral-três-sistemas-distintos)
2. [Autenticação](#2-autenticação)
3. [O diretório `comsige`](#3-o-diretório-comsige)
4. [Catálogo de endpoints](#4-catálogo-de-endpoints)
5. [Carregar cartão (top-up)](#5-carregar-cartão-top-up)
6. [Metodologia: como intercetar](#6-metodologia-como-intercetar)
7. [Armadilhas e notas](#7-armadilhas-e-notas)

---

## 1. Visão geral: três sistemas distintos

A app oficial (.NET MAUI) é uma fachada sobre **três sistemas independentes**, com servidores, contas e autenticações diferentes.

| Sistema | O que é | Dados | Servidor |
|---|---|---|---|
| **(a) Unicard** — cartão **NORMAL** | Cartão da escola (compras no bar/papelaria, etc.) | Saldo, extrato (movimentos), detalhe e PDF de documentos, entradas/saídas (acessos), carregamentos | `https://aeescultorfs.unicard.pt/PortalUnicard/magic/` |
| **(b) SIGA / edubox** — **Refeições** | Conta de refeições (modelo pós-pago) | Saldo de refeições, faturas, referências de pagamento da câmara, carteira digital, calendário de refeições | `siga.edubox.pt` (login) e `node2.siga.edubox.pt` (dados) |
| **(c) Inovar Consulta** (`schoolapp`) | Plataforma escolar | Login do encarregado de educação, lista de alunos, foto, notas, horário, mensagens, etc. | `https://aeescultorfs.inovarmais.com/Alunos/api/schoolapp/...` |

**Os blocos "NORMAL" e "SIGA" no ecrã inicial da app oficial** são contas separadas, de sistemas diferentes:

- **NORMAL** = cartão da escola, sistema **Unicard** (saldo `x,xx €`).
- **SIGA** = **refeições**, sistema SIGA/edubox (saldo independente, tipicamente `0,00 €` quando nada foi carregado).

Nota histórica útil: o endpoint SIGA `GET_MicroIO_Balance` ("MicroIO" = picagens/entradas-saídas) também devolve um `SchoolBalance`, mas o extrato completo e as entradas/saídas do cartão NORMAL vêm do Unicard.

Fluxo geral:

```
Inovar schoolapp  --login-->  acessToken (só schoolapp)
        |  --alunos/V2-->  por aluno: idAlunoSige + tokenSige (+ refreshTokenSige, urlSige)
        |                                          |
        |                                          +--> Unicard (Bearer tokenSige)
        +--> SSO (token) --> siga.edubox.pt --> AuthToken --> node2.siga.edubox.pt
```

---

## 2. Autenticação

### 2.1 Chaves estáticas vs. sessões

A app oficial traz embutidas chaves de API fixas (iguais para todos os utilizadores) e obtém tokens de sessão por utilizador:

- Inovar (alguns endpoints, ex. foto): cabeçalho `apikey` fixo + `token` + `authorization`.
- SIGA/edubox, caminho de SSO da app oficial (`CheckAutoLoginExternal`): cabeçalho `x-api-key` fixo.
- Sessões: `acessToken` (Bearer, só `schoolapp`), `tokenSige` (Bearer, por aluno, só Unicard) e `AuthToken` (SIGA).

Uma chave embutida num cliente distribuído não pode ser mantida secreta (ver `sige-entradas-saidas.md`).

### 2.2 Inovar schoolapp → `acessToken`, e `tokenSige` por aluno (Bearer do Unicard)

```
POST https://aeescultorfs.inovarmais.com/Alunos/api/schoolapp/token
Content-Type: application/json
Accept: application/json

{ "login": "<login Inovar do EE>", "password": "<password>" }
```

- **Sem `apikey`** (apenas `Accept` e `Content-Type`). Sem ele o resto do `schoolapp` devolve 403, mas **este** endpoint de token não o leva.
- Resposta: `{ "acessToken": str (curto, ~36 caracteres), "refreshToken": str, "expiresAt": datetime }`.
- O `acessToken` serve **apenas** para o `schoolapp` (`Authorization: Bearer <acessToken>`). **Não** é aceite pelo Unicard.

Lista de alunos (de onde saem o `utilizadorID` e o Bearer do Unicard):

```
POST https://aeescultorfs.inovarmais.com/Alunos/api/schoolapp/alunos/V2/
Authorization: Bearer <acessToken>
```

Resposta (por aluno): `{ nome, numeroIdentificador, idAlunoSige, tokenSige, refreshTokenSige, urlSige, foto, escola, turma, menus[], validadeCartao, tipoRefeicoes, ... }`.

**Autenticação do Unicard (verificada na rede e em dispositivo):**
- `idAlunoSige` é o `utilizadorID` do Unicard.
- `tokenSige` (JWT de ~235 caracteres, **um por aluno**) é o `Authorization: Bearer <tokenSige>` de **todas** as chamadas Unicard. Prova: o SHA-256 do `tokenSige` devolvido em `alunos/V2` coincide com o Bearer das chamadas Unicard que devolvem 200.
- `urlSige` é o URL base do Unicard, quando presente; caso contrário usar o `uriUnicard` do `comsige`.
- **Não existe endpoint de login/token separado para o Unicard.**

Cadeia completa: (1) `schoolapp/token` → `acessToken`; (2) `alunos/V2` com Bearer `acessToken` → `tokenSige` + `idAlunoSige` + `urlSige` por aluno; (3) chamadas Unicard com Bearer `tokenSige`.

### 2.3 Sessão SIGA (refeições)

Dois caminhos equivalentes para obter a sessão:

1. **`AutoLogin` (usado pela Escola Pais, já implementado no `SigaConnector`)**: `POST /api/Login` com a `X-API-Key` pública do SIGA, seguido de `AutoLogin`. Devolve `AuthToken`, `node` e `IdUserChildsEncrypted`. Verificado em dispositivo: o `node2` aceita esta sessão, sem chave nova.
2. **SSO da app oficial**: `GET siga.edubox.pt/initialize?token=…` e depois `POST /api/CheckAutoLoginExternal` (cabeçalho `x-api-key`). Caminho alternativo que a Escola Pais não usa.

Uso da sessão em dois estilos:

- **REST**: `GET https://node2.siga.edubox.pt/apis/...` com `Authorization: Basic ${AuthToken}`.
- **WS (SOAP-like/JSON)**: `POST https://node2.siga.edubox.pt/Services/WSSiga2020/SIGAService2020.svc/<Método>` com corpo
  `{ "Token": "<AuthToken>", "Parameters": "<JSON em texto simples>" }`.
  O `Parameters` **não é cifrado** (ex. `{"IdUserEncrypted": …}`). O `Token` é apenas o `AuthToken` de sessão. O `tink` da app serve para armazenamento local cifrado, não para estes pedidos. Não há cifra de cliente para reproduzir. Os valores como `IdUserEncrypted` são IDs devolvidos pelo servidor no login.

---

## 3. O diretório `comsige`

```
GET https://schoolappapi.inovarmais.com/api/schoolapp/escolas/comsige
```

Devolve **todas** as escolas com SIGE, cada uma com `uriInovarAlunos` e `uriUnicard`. O cliente usa isto para descobrir os servidores da escola do utilizador.

**Regra obrigatória: fazer match pelo rótulo do host EXATO**, nunca por prefixo/`contains`.

Exemplo real que causou um 403 persistente: existem duas escolas com rótulos parecidos.

| | `uriInovarAlunos` | `uriUnicard` |
|---|---|---|
| **Certa** (rótulo `aeescultorfs`) | `https://aeescultorfs.inovarmais.com/Alunos/` | `https://aeescultorfs.unicard.pt/portalunicard/` |
| Errada (rótulo `aeescultorfsa`) | `https://aeescultorfsa.inovarmais.com:443/alunos/` | `https://inovar.escultorfsa.pt/portalunicard/` |

`aeescultorfs` é prefixo de `aeescultorfsa`, pelo que um match por prefixo escolhia a escola errada e os pedidos davam 403. Notar também a diferença `/Alunos/` (A maiúsculo) e a ausência de `:443` na entrada certa.

---

## 4. Catálogo de endpoints

Legenda: **Auth** = `Bearer` (`acessToken` no schoolapp; `tokenSige` no Unicard), `Basic` (REST SIGA com AuthToken), `WS` (POST com `{Token, Parameters}`), `apikey` (cabeçalhos fixos Inovar).

### 4.1 Unicard (cartão NORMAL)

Base: `https://aeescultorfs.unicard.pt/PortalUnicard/magic/` — **Auth: Bearer `<tokenSige>`** (por aluno, vem de `alunos/V2`; `utilizadorID` = `idAlunoSige`). Base alternativa: `urlSige`.

| Método | Caminho e parâmetros (query) | Resposta (campos : tipo) |
|---|---|---|
| GET | `Utilizador/GetContasByUtilizadorID?utilizadorID=` | `[{TipoConta:int, Nome:str, Saldo:float, MostraSaldo:bool}]` — **saldo do cartão NORMAL** |
| GET | `Movimentos/ByUtilizadorID?utilizadorID=&tipoconta=&linesPerPage=&page=` | `[{ID, Descricao:str, Operacao:str, Valor:float, Saldo:float, Data, DocumentoID:int, TemplateName:str}]` — **extrato** com saldo corrido (Factura Simplificada = débito, Carregamento = crédito). Paginado por `linesPerPage`+`page` |
| GET | `Movimentos/DetalhesByMovimento?documentoID=` | `[{Produto:str, Quant:float, Valor:float}]` — linhas de um movimento |
| GET | `Movimentos/DocumentoToPDF?documentoId=` | PDF (bytes) — fatura em PDF |
| GET | `Acessos/ByUtilizadorID?utilizadorID=&linesPerPage=&page=` | `[{Data, PontoAcesso, Local, Sentido, Resultado, Autorizado, UtilizadorExternalID, CodigoEscolaMISI, ID}]` — **entradas/saídas** |
| GET | `Carregamento/CarregamentoDisponivel?utilizadorID=` e `Carregamento/CarregamentoDisponiveis` | disponibilidade de carregamento |
| GET | `Carregamento/GetUrlSIGA?utilizadorID=&perfil=` | URL do carregamento no SIGA |
| GET | `Sistema/GetMoedaUtilizada` | moeda |
| GET | `Sistema/GetMenusMostrar?tipoCredencial=` | menus a mostrar |
| GET | `Sistema/Versao` | versão |
| GET | `Sistema/ConfiguracaoTipoRefeicoes` | configuração dos tipos de refeição |

Exemplo de movimentos como aparecem no ecrã "Saldo e movimentos → Normal": linhas "Factura Simplificada" (débito, ex. `FSVC23/XXXXXX`, `-x,xx €`) e "Carregamento" (crédito, ex. `CR/XXXXXX`, `+x,xx €`), cada uma com data e hora e **saldo corrido** (`Saldo: x,xx €`).

### 4.2 Inovar schoolapp

Base: `https://aeescultorfs.inovarmais.com/Alunos/api/schoolapp/`.

| Método | Caminho | Auth | Resposta |
|---|---|---|---|
| POST | `token` | nenhuma (corpo `{login, password}`, sem apikey) | `{acessToken:str, refreshToken:str, expiresAt:datetime}` |
| POST | `alunos/V2/` | Bearer `acessToken` | lista de alunos: `{nome, numeroIdentificador, idAlunoSige, tokenSige, refreshTokenSige, urlSige, foto, escola, turma, menus[], validadeCartao, tipoRefeicoes, ...}` |
| GET | `aluno_foto/<idAluno>` | `apikey` + `token` + `authorization` (não usa a sessão SIGA) | imagem |

Diretório: `GET https://schoolappapi.inovarmais.com/api/schoolapp/escolas/comsige` (ver secção 3).

Outras funcionalidades do Inovar Consulta (notas, horário, mensagens) usam o mesmo `schoolapp`; o catálogo detalhado está fora do âmbito desta captura.

### 4.3 SIGA / edubox (refeições) — `node2.siga.edubox.pt`

#### REST (`Authorization: Basic ${AuthToken}`)

| Método | Caminho | Parâmetros | Notas |
|---|---|---|---|
| GET | `/apis/common/Balance/GET_UserBalance` | `IdUser=<IdUserEncrypted>` | saldo (via fácil, REST) |
| GET | `/apis/payshopctt/Wallet/GET_WalletAccountCollection` | `IdUser=<IdUserEncrypted>` | contas da carteira; campos `PayShopReference`, `MinimumPayshopLoad` (lista vazia sem carteira) |
| GET | `/apis/payshopctt/Wallet/GET_UserWalletCreate` | `IdUser=<IdUserEncrypted>` | tenta criar carteira; sem carteira devolve `RC=2` "Não é possível aceder/aderir à carteira digital." |
| GET | `/apis/requisitions/CalendarGeneric` | — | calendário de ementas/marcações (conteúdo a confirmar) |
| GET | `/apis/common/ChatAI/GetChatConfig` | — | `EmbedId`, `ChatUrl`, `ApiUrl` (widget AnythingLLM em `studio.ai.edubox.pt`) |
| GET | `/apis/EduConnect/GetOtherPlatforms` | `schoolMISICodes=<código>` | ligação a outras plataformas (SSO) |

Telemetria ignorada de propósito: `apis/externalmanagement/monitorization/set`, `GetServerTime`.

#### WS (`POST /Services/WSSiga2020/SIGAService2020.svc/<Método>`, corpo `{Token, Parameters}`)

Todos os parâmetros vêm do `UserInfo` devolvido no login. Estas assinaturas foram tiradas do JavaScript da web-app `node2.siga.edubox.pt/webapp` (e confirmadas em dispositivo quando indicado).

| Método WS | `Parameters` (chaves) | Resposta (campos) |
|---|---|---|
| `GET_MicroIO_Balance` | `IdUserEncrypted` (e afins) | `RC=1`; `ResponseObject = [{Balance:{SchoolBalance:str, SchoolBalanceError:bool}, IdUser:int}]` — saldo do cartão (validado) |
| `GET_UserData` | — (ids de utilizador) | `Balance`, `TotalBalance`, `HasWallet`, `ChildUsers` |
| `GET_ConsultaMovimentos` | `IdUser, IdSchoolYear, IdProject, IdUserType, IdSchool, SchoolYearDescription:"", Language, IdSchoolGrade` | `ResponseObject.Unidade[]` (movimentos), `SaldoTotal`, `SaldoTotalCreditoDebito`. Tipos de transação: Credits, MunicipalCard, SchoolCard, DigitalVoucher. Campos vistos: `ValorTotal`, `IdComprovativo`, `Saldo`; no ecrã: descrição, data/hora, valor, saldo corrido |
| `GET_Faturas` | `IdUser, IdSchoolYear, IdProject, IdComprovativoHeader` | `ResponseObject.Documento[]`; cada fatura: `Codigo, DataEmissao, Descricao, ValorFinal, Estado, Detalhes.Unidade[]...` (validado, dados reais) |
| `GET_Referencias` | `IdUser, IdSchoolYear, IdProject` | referências de pagamento das refeições geradas pela câmara; `ResponseCode 4 / "NODATA"` quando nada a pagar (validado) |
| `GET_Payments_ReportToken` | `IdReport` (403 = fatura), `ReportParameters` = `"IdComprovativoHeader=<id>"` | `RC=1`; `ResponseObject` = guid. O PDF vem de `GET Services/SigaReportModule/RdlcToOutput.aspx?guid=<guid>&toBackground=false&termico=0&IsEmbedded=true&ExportAsFile=true` (o guid basta, sem cookies nem token). Faturas por pagar trazem no PDF `Entidade:`, entidade, referência, `Montante:`, valor (validado por captura do portal, 10 dez 2026). `GET_MICROIO_Document` devolve sempre erro: não usar |
| `GET_MapaConsumos`, `GET_MapaConsumosMensal`, `GET_MapaConsumosAnual` | `IdUserEncrypted, IdSchool, IdProject, IdUnidade, IdSchoolYear` | mapa de consumos |
| `GET_TransportInfo` | `Iduser, IdSchool, IdProject, IdUnidade, idSchoolYear` | transporte |
| `GET_TC_Faturas`, `GET_TC_FaturasAnoLetivo`, `GET_TC_AnosLetivosComFaturas`, `GET_Pagamentos` | a confirmar | relacionados com faturas/pagamentos |
| `GET_BackofficeListUsersIntolerances` | — | intolerâncias/alergias alimentares |
| `GET_UserUnits` | — | unidades/escolas do utilizador |
| `GET_ProjectAndUserPlates` | — | matrículas/placas (confirmar se viatura ou cartões de acesso) |

Notas de forma:
- `GET_Referencias` com `NODATA` deve ser tratado como sucesso vazio, não como erro.
- `GET_MicroIO_Balance` e `GET_Faturas` têm os campos acima confirmados em dispositivo; os restantes contratos vêm do código JS, não da captura de rede.

### 4.4 Distinção referências vs. carregar cartão

- **`GET_Referencias`** = referências de pagamento das **refeições**, geradas pela câmara municipal quando há valor em dívida (modelo pós-pago). Funcionalidade correta: "Referências a pagar" (mostrar só quando existem). Nomes de código sugeridos: `PaymentReference` / `paymentReferences` (e não `CardTopupReference`).
- **Carregar cartão** (pré-pago) é outro fluxo, ver secção 5.

---

## 5. Carregar cartão (top-up)

**Limitação conhecida: a Escola Pais não implementa pagamento direto.**

Carregar o cartão é um fluxo de **pagamento regulado** (Multibanco, Payshop, cartão via SIBS/IfthenPay/EasyPay), que exige ser comerciante autorizado e responsabilidade legal. Não existe endpoint que apenas some saldo.

- No SIGA o fluxo exige uma **carteira digital**. Sequência observada: `GET_WalletAccountCollection` (vazio) → `GET_UserWalletCreate` → `RC=2` "Não é possível aceder/aderir à carteira digital." Para contas sem carteira, criar uma está bloqueado, logo a referência MB do carregamento não é observável. A geração de referência MB só existe depois de haver carteira.
- Com carteira ativa, `GET_WalletAccountCollection` devolve `PayShopReference` e `MinimumPayshopLoad` (lidos por `walletAccounts()`).
- No Unicard, `Carregamento/CarregamentoDisponivel(s)` indica a disponibilidade e `Carregamento/GetUrlSIGA` devolve o URL do SIGA; abre uma WebView SIGA que exige a carteira.

Decisão: a app só mostra **referência / URL** (quando existirem); o pai paga por fora (homebanking, MB, Payshop) e o saldo é creditado quando o pagamento entra. Tolerar a ausência de carteira (não mostrar nada). Nunca reimplementar pagamento com cartão.

---

## 6. Metodologia: como intercetar

Para contribuidores que queiram descobrir mais endpoints. Usar apenas num telemóvel de teste, com dados do próprio educando.

### 6.1 Preparação

1. Telemóvel Android com root (testado em Android 15).
2. **mitmproxy** no PC; instalar a CA do mitmproxy como **CA de sistema**. No Android 14+/15 o trust store de sistema vive no **APEX** (`/apex/com.android.conscrypt/cacerts`), pelo que é aí que a CA tem de ficar visível (não basta a CA de utilizador, que a app não aceita).
3. Instalar a app oficial no telemóvel e fazer login.

### 6.2 Proxy HTTP só vê WebView

A app oficial é **.NET MAUI** e o seu `HttpClient` **ignora o proxy HTTP global do Android**. Configurar um proxy no Wi-Fi só captura o tráfego da **WebView** (as páginas PWA do SIGA), não as chamadas nativas.

### 6.3 Captura do tráfego nativo: WireGuard

O tráfego nativo tem de ser capturado **ao nível da rede**: usar o modo **WireGuard** do mitmproxy (`mitmproxy --mode wireguard`), com a app WireGuard no telemóvel a encaminhar **todo** o tráfego do dispositivo pelo túnel. Foi assim que se capturaram Unicard, `schoolapp` e SIGA nativos.

### 6.4 Leitura do JavaScript

Para contratos que não se conseguem disparar (cache), ler o JavaScript da web-app (`node2.siga.edubox.pt/webapp`, chunk principal) e extrair nomes de métodos e `Parameters`.

---

## 7. Armadilhas e notas

- **Cache agressiva**: a app oficial serve dados em cache e **não volta a pedir à rede no arranque a frio**; "refresh" nem sempre dispara pedidos. Os ecrãs PWA (movimentos, PDFs) também fazem cache. Para capturar, limpar dados da app ou abrir um ecrã ainda não visitado.
- **QUIC/HTTP3** pode contornar um proxy HTTP; bloquear UDP/443 ou usar o modo WireGuard para forçar HTTP/2 sobre TCP.
- **`FLAG_SECURE`**: a app oficial **não** o define (os ecrãs podem ser capturados); a **Escola Pais define-o**, por isso os seus ecrãs não podem ser fotografados/gravados.
- **Falso diagnóstico anterior**: o 403 inicial nunca foi Cloudflare nem impressão digital TLS. Foi (1) `apikey` em falta nos endpoints que a exigem e, na causa persistente, (2) o matching errado da escola no `comsige` (secção 3).
- **Extrato sem cache**: a estrutura crua de `GET_ConsultaMovimentos` só se confirma quando a Escola Pais o chamar sem cache; o Unicard `Movimentos/ByUtilizadorID` é a fonte principal do extrato do cartão NORMAL.
- **Portal web**: o botão "SIGE" do Inovar Consulta encaminha para `aeescultorfs.unicard.pt/portalunicard?token=…` e dá erro 500; é um problema do portal, não da app.

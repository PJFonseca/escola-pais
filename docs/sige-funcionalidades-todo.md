# Funcionalidades da app oficial (SIGE/edubox) a trazer para a Escola Pais — ToDo

*Atualizado: 7 de dezembro de 2026.*

Backlog de funcionalidades. Os factos técnicos (endpoints, autenticação, formas de resposta, metodologia de captura)
estão em [`sige-sistema-referencia.md`](sige-sistema-referencia.md); o contexto de decisão em
[`sige-entradas-saidas.md`](sige-entradas-saidas.md).

**Legenda:** 🟢 REST + sessão SIGA (`Authorization: Basic ${AuthToken}`) · 🟠 WS + sessão (`{Token, Parameters}`, JSON em texto, sem cifra) · 🔵 Unicard (Bearer `tokenSige`) · 🔑 `apikey` estática Inovar.

## Já validado / disponível

- [x] Sessão SIGA (`SigaConnector`: `/api/Login` + `AutoLogin`), aceite pelo `node2`.
- [x] `Parameters` sem cifra: não é preciso Frida nem engenharia reversa.
- [x] Saldo de refeições/cartão SIGA via `GET_MicroIO_Balance` (parser `SigaCard.balanceOf`).
- [x] `GET_Faturas` com parser nos campos reais.
- [x] `GET_Referencias` tratado como "Referências a pagar" (`NODATA` = vazio, não erro).
- [x] `GET_WalletAccountCollection` (`walletAccounts()`).

## Prioridade 1 — Cartão NORMAL (Unicard)

- [ ] 🔵 Corrigir o match da escola no `comsige` para **rótulo de host exato** (causa do 403).
- [ ] 🔵 Login `schoolapp/token` (sem apikey) e `alunos/V2/` para obter, por aluno, `idAlunoSige` (= `utilizadorID`), `tokenSige` (Bearer do Unicard) e `urlSige`.
- [ ] 🔵 Saldo do cartão NORMAL: `Utilizador/GetContasByUtilizadorID`.
- [ ] 🔵 Extrato: `Movimentos/ByUtilizadorID` (paginado) + `DetalhesByMovimento` + PDF `DocumentoToPDF`.
- [ ] 🔵 Entradas/saídas: `Acessos/ByUtilizadorID` (paginado), no separador "Entradas e saídas".
- [ ] 🔵 `Carregamento/CarregamentoDisponivel` e `GetUrlSIGA`: só mostrar referência/URL (ver limitação abaixo).

## Prioridade 2 — Refeições (SIGA)

- [ ] 🟢 Calendário de refeições: `apis/requisitions/CalendarGeneric` (confirmar conteúdo).
- [ ] 🟠 Intolerâncias/alergias: `GET_BackofficeListUsersIntolerances`.
- [ ] 🟠 Movimentos/gastos SIGA: `GET_ConsultaMovimentos` (estrutura crua a confirmar sem cache).
- [x] PDF de fatura SIGA: `GET_Payments_ReportToken` + `RdlcToOutput.aspx` (v0.5.2); referência MB lida do PDF.
- [ ] 🟠 Mapa de consumos: `GET_MapaConsumos` (+ Mensal/Anual).
- [ ] 🟠 Faturas relacionadas: `GET_TC_Faturas`, `GET_TC_FaturasAnoLetivo`, `GET_TC_AnosLetivosComFaturas`, `GET_Pagamentos`.

## Prioridade 3 — Conta e contexto

- [ ] 🟠 `GET_UserData` (saldo por educando, `ChildUsers`, `HasWallet`).
- [ ] 🟠 `GET_UserUnits` (unidades/escolas).
- [ ] 🟠 `GET_ProjectAndUserPlates` (confirmar se matrículas de viatura ou cartões de acesso).
- [ ] 🔑 Foto do aluno: `aluno_foto/<idAluno>` (usa `apikey`, não a sessão SIGA).
- [ ] 🟠 `GET_TransportInfo`.

## Prioridade 4 — Extras

- [ ] 🟢 Assistente de IA: `apis/common/ChatAI/GetChatConfig`.
- [ ] 🟢 Outras plataformas (EduConnect SSO): `apis/EduConnect/GetOtherPlatforms`.

## Limitação conhecida — carregar cartão

Carregar cartão é pagamento regulado e exige carteira digital; sem carteira, `GET_UserWalletCreate` devolve
"Não é possível aceder/aderir à carteira digital." Só se obtém **referência/URL**, nunca pagamento na app.
Ver secção 5 da referência.

- [ ] Renomear `CardTopupReference`/`topupReferences` para `PaymentReference`/`paymentReferences`.
- [ ] Manter a funcionalidade tolerante: não mostrar nada quando não há carteira nem referências.

## Capturas em falta

Ecrãs da app oficial ainda por capturar (telemóvel de teste, só dados do próprio educando; usar WireGuard, ver
secção 6 da referência, e evitar cache):

- [ ] **Entradas/saídas via SIGA** — confirmar se existe lista no SIGA além do Unicard `Acessos`.
- [ ] **Histórico da carteira** — pista: `apis/payshopctt/Wallet/...`; falta endpoint de movimentos, se existir.
- [ ] **Ementas e detalhe das refeições** — falta o detalhe por dia/refeição (calendário já conhecido).
- [ ] **Mensagens e notificações da escola** — endpoint desconhecido; procurar `Message`, `Notification`, `Inbox`.
- [ ] **Estrutura crua de `GET_ConsultaMovimentos`, `GET_Referencias` (com dívida) e `GET_Faturas` detalhada.**
- [ ] **Referência MB de carregamento** — só observável numa conta com carteira digital.

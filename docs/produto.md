# Produto — escola-pais

Documento de produto (v1). Fontes técnicas: [siga-api.md](siga-api.md), [inovar-api.md](inovar-api.md).
Princípios: sem servidor próprio, credenciais só no telemóvel (Keystore), sem analytics, só leitura na v1.

## 1. Visão e princípio de design

> "Abro a app às 8h e em 5 segundos sei o que o meu filho tem hoje e se tenho de fazer alguma coisa."

- O pai vê a **vida escolar do filho**, não plataformas. SIGA e Inovar são detalhes de implementação.
- **Ação antes de informação**: o que exige decisão/prazo (desmarcar almoço, pagar fatura) aparece antes do resto.
- **Funciona com o que houver**: só SIGA, só Inovar, ou ambos; secções desativadas pela escola desaparecem ou explicam-se.
- **Linguagem simples** (pt-PT), sem jargão ("Marcações", não "requisição"; "Faltas por justificar", não "FI").

## 2. Personas

| Persona | Contexto | Precisa de | Cuidados de design |
|---|---|---|---|
| **Rui, pai de 1 filho (6.º ano)** | Trabalha por turnos; usa telemóvel para tudo | Resumo matinal: horário, almoço, teste amanhã, faltas | Ecrã "Hoje" e notificações são o produto; onboarding < 3 min |
| **Marta, mãe de 3 filhos em 2 agrupamentos e 2 concelhos** | Vários logins, vários prazos | Vista única de todos; ver quem tem o quê; filtrar por educando | Seletor de educando visível; "Hoje" agregado de todos; contas por plataforma reutilizadas entre filhos |
| **Avó Lurdes, 72 anos, vai buscar o neto** | Pouca literacia digital; o telemóvel foi configurado pela filha | Saber só: a que horas sai, se tem almoço, se há algo especial | Modo simples (texto grande, poucos ecrãs), contraste alto, sem termos técnicos; configuração feita por outra pessoa (pai) |
| **Paulo, pai separado, guarda partilhada** | Tem conta própria de EE; a outra parte também | Ver o mesmo que o outro progenitor; não depender dele para saber de testes/faltas/pagamentos | Cada pessoa usa as **suas credenciais**; a app não partilha dados entre dispositivos (sem servidor); mostrar quem/como foi marcada a refeição só se a API o der |

Nota sobre a avó: a v1 não tem "perfil de convidado"; o caminho suportado é o pai instalar/configurar a app no telemóvel dela com as credenciais do pai (decisão do pai) e ativar o **modo simples** (Could). Não se partilham credenciais por rede.

## 3. Problemas e Jobs to be Done

Quando... quero... para...

| # | Job | Fonte |
|---|---|---|
| J1 | De manhã (8h), saber se o almoço de hoje está marcado e até que hora posso desmarcar (ex.: 10:00) | SIGA `CalendarGeneric`, `GET_ProjectAndUserPlates` (`LimitPickTime`) |
| J2 | À noite, saber se há teste amanhã e de que disciplina | Inovar `agenda/semana` (`Fonte=1`) |
| J3 | Saber o horário de hoje/amanhã (o que levar, a que horas sai) | Inovar `agenda/semana` (`Fonte=3`) |
| J4 | Saber se o meu filho teve falta e se está por justificar | Inovar `agenda/semana`, `assiduidade`, `faltas/historico` |
| J5 | Não perder prazos de pagamento nem pagar multas por marcações fora de prazo | SIGA `GET_Faturas`, `GET_Referencias`, `FineValue` |
| J6 | Ver o saldo e se chega para os próximos dias | SIGA `GET_DASHBOARD_Saldo`, `GET_UserBalance` |
| J7 | Ver a ementa da semana | SIGA `GET_Year_UserFirmsMenus` (PDF) |
| J8 | Não perder avisos da escola e notificações da câmara | Inovar `infos/avisos`, `Mensagens`; SIGA `UserNotifications` |
| J9 | Gerir vários filhos/escolas sem trocar de site | modelo comum + associação de educandos |
| J10 | Ver avaliações/comportamento quando a escola o permite | Inovar `avaliacao/global`, `comportamento` |
| J11 | Consultar a referência Multibanco rapidamente para pagar | SIGA `GET_Referencias` |

Dores a resolver: vários sites sem app, sem notificações, páginas não adaptadas a telemóvel, prazos esquecidos que custam dinheiro.

## 4. Âmbito (MoSCoW)

Realidade das APIs a respeitar: não oficiais (podem mudar); sumários, notas e circulares podem estar **desativados por escola** (`aluno/conf/menus/`; `401 Unauthorized by configuration` / `403`); token Inovar dura 1 h; não há push do servidor (só polling); reCAPTCHA pode surgir após falhas; **escrita fora de âmbito (issue #7)**.

### v1 (MVP)

**Must**
- Onboarding: adicionar conta SIGA (concelho/node descoberto no login) e/ou conta Inovar (endereço do agrupamento); credenciais no Keystore.
- Lista de educandos (de ambas as plataformas) e **associação** SIGA↔Inovar confirmada pelo utilizador.
- Ecrã **Hoje** por educando: horário do dia, refeição de hoje (estado, prato, prazo), teste(s) próximo(s), faltas, pendências (fatura, aviso novo).
- **Refeições** (leitura): calendário do mês, estado por dia, prato, preço, bloqueado/multa, saldo; ementa (PDF/link).
- **Escola** (leitura): horário semanal com testes e faltas; assiduidade; datas importantes.
- **Finanças** (leitura): saldo, faturas (estado, prazo, valor), referências Multibanco em aberto.
- **Mensagens**: notificações SIGA + avisos/mensagens Inovar numa caixa, lidas/não lidas (apenas leitura local; sem marcar como lida no servidor).
- Estados de erro claros: sem rede (dados em cache + "atualizado há X"), sessão expirada, credenciais inválidas, captcha, secção indisponível na escola, plataforma em baixo.
- Cache local; User-Agent próprio; atualização espaçada.
- Vários educandos e várias contas/concelhos/agrupamentos.

**Should**
- **Notificações locais** (WorkManager, periódicas): lembrete de desmarcar almoço antes do limite; teste amanhã; nova falta; fatura a vencer; novo aviso. Configuráveis por tipo e por educando.
- **Widget** de ecrã inicial: hoje (almoço + próxima aula/teste) por educando.
- Avaliações e comportamento (quando a escola os disponibiliza).
- Documentos (listagem; download se simples).
- Fluxo captcha via WebView (login SIGA/Inovar).
- Aviso de "mudança na API" amigável + atalho para reportar issue (sem dados pessoais).

**Could**
- Modo simples (texto grande, só "Hoje"), para avós/familiares.
- Código de barras Payshop; copiar referência MB/partilhar.
- Tema escuro/alto contraste; ajustes de tamanho de letra.
- Exportar diagnóstico anonimizado (só estrutura, sem valores) para issues.

**Won't (v1)**
- Marcar/desmarcar refeições, justificar faltas, enviar mensagens, pedir reuniões, marcar mensagens como lidas no servidor (interfaces/TODOs; fase 2, issue #7).
- iOS, Inovar SIGE, GIAE/E360, candidaturas ASE, transportes, pagamentos dentro da app.
- Servidor próprio, push remoto, analytics, contas na nuvem, partilha entre progenitores.

### Depois (fase 2+)
Fase 2: marcar/desmarcar refeições com confirmação explícita e aviso de multa; justificar faltas. Fase 3: SIGE, outras plataformas, KMP/iOS, sumários/notas/circulares onde disponíveis.

## 5. User stories e critérios de aceitação (v1)

Convenção: "Dado/Quando/Então". Todos os testes usam dados fictícios (MockWebServer/fixtures).

### 5.1 Onboarding e contas
**US-1** Como pai, quero adicionar a minha conta SIGA para ver refeições e saldo.
- Dado user/password válidos, quando faço login, então a app guarda a credencial cifrada (Keystore), obtém o node do município e lista os educandos.
- Dada password errada, então vejo "Utilizador ou palavra-passe incorretos" sem expor detalhes técnicos e sem tentar de novo automaticamente.
- Os campos de password nunca vão para logs nem para backups (`allowBackup` desligado/excluído).

**US-2** Como pai, quero adicionar a minha conta Inovar indicando o meu agrupamento.
- Dado o endereço do agrupamento (escolher de lista ou escrever `<agrupamento>.inovarmais.com`), quando faço login, então listam-se os educandos e as matrículas do ano mais recente.
- Endereço inexistente/ inacessível → mensagem específica e possibilidade de corrigir.

**US-3** Como pai, quero que a app associe o mesmo educando nas duas plataformas.
- Quando há nomes semelhantes, a app propõe a associação e pede confirmação uma única vez; posso corrigir depois em Definições.
- Se não confirmar, os dados aparecem como educandos separados sem perder funcionalidade.

**US-4** Como pai, quero usar a app só com uma das plataformas.
- Com apenas SIGA ou apenas Inovar, as secções da outra não aparecem e há um convite discreto a adicionar a conta.

**US-5** Como pai, quero remover uma conta.
- Remover apaga credenciais, tokens e cache dessa conta; confirmado por diálogo.

### 5.2 Hoje
**US-6** Como pai, quero um resumo do dia por educando.
- O ecrã mostra, por esta ordem: pendências com ação (desmarcar almoço antes do limite, fatura a vencer), refeição, horário do dia, testes dos próximos 7 dias, faltas recentes, avisos novos.
- Cada bloco indica a fonte e "atualizado há X"; blocos sem dados mostram texto explicativo, não ficam vazios.
- Cold start com cache: conteúdo visível em < 1 s; refresh em segundo plano; puxar para atualizar.
- Às 8h, "almoço marcado, prazo 10:00" é visível sem scroll em ecrã de 360 dp.

### 5.3 Refeições
**US-7** Como pai, quero saber se hoje há almoço marcado e até quando posso alterar.
- `Requisition=4` → "Almoço marcado"; `-1` → "Sem almoço marcado"; mostra prato, preço (`FamilyValue`) e hora limite (`LimitPickTime`).
- `IsRequisitionLocked`/`IsRequisitionLockedByInvoice` → "Já não pode ser alterado".
- Existência de multa (`FineValue`) é mostrada de forma clara.
- Botão de alterar não existe na v1 (apenas texto "disponível numa versão futura" ou ausente).

**US-8** Como pai, quero ver o calendário do mês.
- Dias úteis coloridos por estado + legenda com texto (não só cor); navegar entre meses; saldo disponível no topo.

**US-9** Como pai, quero ver a ementa.
- Abre o PDF da ementa atual (`IsActual`) por educando/unidade; sem ementa → mensagem clara.

### 5.4 Escola
**US-10** Como pai, quero o horário semanal com testes e faltas.
- `Fonte=3` aparece como aula, `Fonte=1` como teste (destacado); `TemFalta` marca o tempo com tipo e estado (injustificada/justificada).
- Datas e horas convertidas de UTC para fuso Europe/Lisbon (testado em mudança de hora).

**US-11** Como pai, quero ver assiduidade e avaliações.
- Assiduidade por disciplina (faltas injustificadas/justificadas, limites); avaliações por período.
- Se `aluno/conf/menus/` desativa a secção, ou há `401 Unauthorized by configuration`, mostra "A sua escola não disponibiliza esta informação na plataforma" (não é erro nem pede novo login).

### 5.5 Finanças
**US-12** Como pai, quero ver o que tenho a pagar.
- Faturas ordenadas por prazo; estado (paga/por pagar/vencida); `ValorAPagar` e `DataLimitePagamento`.
- Referência Multibanco (entidade, referência, valor) com botão copiar; sem referências → "Nada a pagar".
- Saldo da carteira visível e coerente com `GET_UserBalance`.

### 5.6 Mensagens
**US-13** Como pai, quero uma caixa única de avisos.
- Lista cronológica de notificações SIGA e avisos/mensagens Inovar com origem identificada; HTML sanitizado (sem executar scripts/ links perigosos).
- Não lidas assinaladas localmente; contador no ícone; abrir uma mensagem não altera estado no servidor (v1).

### 5.7 Notificações
**US-14** Como pai, quero lembretes úteis, sem ruído.
- Permissão `POST_NOTIFICATIONS` pedida em contexto (explicando valor), não no arranque.
- Lembrete de almoço só se o dia tem refeição marcada e o limite ainda não passou; enviado X minutos antes (configurável).
- Sem duplicados: a mesma notificação não é emitida duas vezes; tocar abre o ecrã relevante.
- Poupança de bateria/rede: verificação periódica espaçada (≥ 15 min, por omissão poucas vezes por dia), respeita Doze; desligar por tipo/educando.

### 5.8 Widget
**US-15** Como pai, quero ver o essencial sem abrir a app.
- Widget mostra almoço de hoje e próximo tempo letivo/teste do educando escolhido; tocar abre o "Hoje".
- Sem dados/sem sessão → estado "Abrir a app" em vez de vazio; atualiza ao abrir a app e periodicamente com cache.

### 5.9 Vários educandos
**US-16** Como mãe, quero ver todos os filhos.
- Seletor de educando no topo (com foto/iniciais); vista "Todos" no Hoje com resumo por filho.
- Educandos de contas diferentes (concelhos/agrupamentos) aparecem juntos; falha de uma conta não bloqueia as outras (erro localizado).
- Lembretes identificam o educando pelo nome próprio.

### 5.10 Erros, captcha, sem rede
**US-17** Como pai, quero perceber o que se passa quando algo falha.
- Sem rede: banner "Sem ligação — a mostrar dados de há X"; nenhuma ação falha silenciosamente.
- Sessão expirada (Inovar 1 h): re-login automático com credenciais guardadas, invisível; se falhar, pedir password só dessa conta.
- reCAPTCHA exigido (`requiresAndIsMissingCaptcha` / `BurnedUser`): a app não repete tentativas; abre WebView para resolver; explica "A plataforma pediu confirmação de que não é um robô".
- Resposta inesperada (API mudou): ecrã "Esta secção deixou de funcionar; a plataforma pode ter mudado" + botão para reportar (sem dados pessoais); resto da app continua.
- Rate limiting/ 5xx: backoff exponencial; sem martelar as plataformas.

## 6. Requisitos transversais
- Acessibilidade: TalkBack com descrições; alvos ≥ 48 dp; informação nunca só por cor; fonte escalável.
- Privacidade: sem analytics, sem rede além das plataformas, sem logs de credenciais/dados pessoais; ecrã de "O que a app guarda" em Definições.
- i18n: pt-PT; datas/moeda (€) formatadas em locale pt-PT.
- Transparência: ecrã "Sobre" com aviso de projeto não oficial, GPL-3.0 e como reportar problemas.

## 7. Métricas de sucesso (qualitativas, sem analytics)
- **Tempo para valor**: em testes com 5+ pais reais (incluindo pouco técnicos), o primeiro "Hoje" aparece em < 3 min a partir da instalação, sem ajuda.
- **Teste da manhã**: 4/5 testadores respondem corretamente em < 10 s a "o almoço de hoje está marcado? até quando?" e "há teste amanhã?".
- **Compatibilidade**: nº de concelhos/agrupamentos confirmados via issues "O meu concelho / agrupamento" (meta: 5 concelhos e 5 agrupamentos na 1.ª fase).
- **Confiança**: feedback de testadores sobre privacidade ("percebo onde ficam os meus dados"); zero issues de segurança abertas.
- **Qualidade**: issues recorrentes de "deixou de funcionar" respondidas/corrigidas em ≤ 7 dias; avaliação e comentários na loja (se publicada) e conversas com associações de pais.
- **Retenção percebida**: testadores continuam a usá-la após 4 semanas (inquérito voluntário/ issue de feedback).
- **Redução de custo**: testadores relatam menos multas/refeições esquecidas.

## 8. Riscos e mitigações

| Risco | Impacto | Mitigação |
|---|---|---|
| API não oficial muda sem aviso (SIGA/Inovar) | App quebra | Conectores isolados com fixtures/contract tests; parsing tolerante; erro por secção; processo rápido de patch; contactar Edubox/Inovar+/municípios para acesso oficial |
| reCAPTCHA / bloqueios após falhas | Utilizador não entra | Nunca repetir login automático; WebView; não contornar captcha; limitar tentativas |
| Chaves públicas embutidas (X-API-Key, HMAC FESTMANI) alteradas | Login falha | Configuração isolada e atualizável; mensagens claras; testes de contrato |
| Termos de uso não autorizam expressamente clientes de terceiros | Risco legal/reputacional | Uso apenas com credenciais do próprio, User-Agent identificado, poucos pedidos, cache; abertura para colaboração |
| Secções desativadas por escola | Perceção de app incompleta | Detetar via `aluno/conf/menus/`; mensagem explicativa; documentar por agrupamento |
| Variação entre concelhos/agrupamentos (nós, unidades, ids) | Falhas parciais | Testes com várias fixtures; issues por concelho; fluxo de diagnóstico sem dados pessoais |
| Credenciais sensíveis no telemóvel | Fuga de dados | Keystore, sem backup, sem logs, bloqueio opcional por biometria (Could) |
| Notificações dependem de polling e do Doze | Lembretes tardios | Expectativas claras (aproximado), alarme exato só para lembrete de almoço quando permitido; documentar limites |
| Associação errada de educandos (nomes iguais/gémeos) | Dados trocados | Confirmação do utilizador; mostrar escola/turma; edição fácil |
| Utilizadores pouco técnicos não completam o onboarding | Não adoção | Testes com pais reais; lista de agrupamentos/concelhos; ajuda contextual; modo simples |
| Dependência de um único mantenedor | Projeto parado | Documentação, GPL-3.0, CONTRIBUTING, testes automatizados |
| Escritas indevidas (fase 2) com custo financeiro | Multas | Só com confirmação explícita; fora da v1 |

## 9. Questões em aberto
- Lista pública de concelhos (nodes SIGA) e agrupamentos (Inovar): onde manter e como descobrir.
- Granularidade e canal das notificações: um canal por tipo? Resumo diário opcional?
- Que campos de `ScheduleSummary`/`GET_ConsultaMovimentos` valem a pena para a v1 (este último ainda não mapeado).
- Distribuição: F-Droid/GitHub Releases vs. Play Store.

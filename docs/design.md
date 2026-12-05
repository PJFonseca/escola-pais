# Design UI/UX — escola-pais

Documento de design para a v1. Sem código. UI em português de Portugal. Complementa `docs/produto.md` (âmbito e histórias) e as docs de API.

## 1. Princípios

1. **O pai vê o filho, não plataformas.** A informação organiza-se por educando e por tema (almoço, escola, dinheiro, avisos). SIGA e Inovar aparecem apenas como pequena etiqueta de origem.
2. **Uma ação principal por ecrã.** Cada ecrã tem uma resposta óbvia a "o que faço aqui?". Ações secundárias ficam em menus ou links de texto.
3. **Linguagem simples, sem jargão.** "Almoço marcado", não "requisição". "Falta por justificar", não "falta injustificada em aberto". "Saldo", não "carteira". Nunca mostrar códigos, ids ou mensagens técnicas.
4. **Resposta primeiro, detalhe depois.** O ecrã Hoje responde em 10 segundos: tenho almoço? até quando? há teste? há falta? Detalhe a um toque.
5. **Honestidade sobre o estado dos dados.** Cada bloco diz de onde vem e há quanto tempo foi atualizado. Nunca mostrar dados velhos como se fossem de agora.
6. **Erros localizados, nunca bloqueantes.** Se uma secção falha, o resto funciona. Todos os erros dizem o que aconteceu e o que fazer a seguir, sem culpar o utilizador.
7. **Privacidade visível.** O onboarding explica, em linguagem humana, onde ficam as credenciais.
8. **Sem pressão nem ruído.** Notificações raras e úteis; sem gamificação; sem alarmismo.
9. **Funciona para todos.** Texto grande, contraste forte, alvos grandes, TalkBack completo. A vovó é utilizadora de referência.

## 2. Arquitetura de informação e navegação

### 2.1 Estrutura

```
App
├─ Onboarding (primeira vez)
├─ Navegação inferior (5 destinos)
│   ├─ Hoje        resumo do dia por educando (ecrã inicial)
│   ├─ Refeições   hoje/calendário do mês/ementa/saldo
│   ├─ Escola      horário · testes · faltas · avaliações · comportamento · datas
│   ├─ Finanças    a pagar · faturas · saldo · referência Multibanco
│   └─ Mensagens   caixa única (avisos escola + notificações câmara)
├─ Seletor de educando (barra superior, persistente)
├─ Definições (menu ⋮ no topo): contas, educandos e associação, notificações, widget, privacidade, sobre, reportar problema
└─ Ecrãs de detalhe (empilhados): dia do horário, mensagem, fatura, ementa PDF, WebView de captcha
```

### 2.2 Regras de navegação

- **Barra inferior** (Material 3 NavigationBar): 5 itens, ícone + texto sempre visíveis (nunca só ícone). Ordem: Hoje · Refeições · Escola · Finanças · Mensagens.
- Destinos sem conta correspondente: se só há Inovar, "Refeições" e "Finanças" mostram convite a adicionar o SIGA em vez de desaparecerem (a barra mantém-se estável e previsível). Alternativa aceitável: ocultar os itens. Decisão: **manter e mostrar convite**, para a barra não mudar de forma sem aviso.
- **Badge** no item Mensagens com o número de não lidas (também anunciado por TalkBack).
- **Seletor de educando** no topo, comum a todos os destinos: chip com iniciais coloridas + nome próprio + seta. Toque abre folha inferior com a lista e a opção "Todos os educandos" (só no Hoje e em Mensagens). Com 1 só educando mostra apenas o nome, sem seta.
- A escolha de educando persiste entre destinos e entre sessões.
- Botão "voltar" do sistema volta sempre ao nível anterior; no nível raiz, sai da app. Do Hoje, voltar não percorre outros separadores.
- Sem menus escondidos (hambúrguer). Definições através do ícone de engrenagem/menu no canto superior direito.

## 3. Wireframes

Notação: `[ ]` botão, `( )` chip, `▸` linha tocável, `●` ponto de estado. Largura de referência 360 dp. Todos os dados são fictícios.

### 3.1 Onboarding

**3.1.1 Boas-vindas**
```
┌────────────────────────────────┐
│                                │
│          (logótipo)            │
│                                │
│   Tudo da escola dos seus      │
│   filhos, num só sítio         │
│                                │
│   Almoços, horário, faltas,    │
│   avisos e pagamentos.         │
│                                │
│   ┌──────────────────────────┐ │
│   │       Começar            │ │
│   └──────────────────────────┘ │
│   Como funciona?  (link)       │
└────────────────────────────────┘
```

**3.1.2 Aviso "não oficial" e privacidade** (obrigatório, antes de pedir qualquer credencial)
```
┌────────────────────────────────┐
│ ←                         1/4  │
│  Antes de começar              │
│                                │
│  ⓘ Esta app é feita por        │
│  voluntários. Não é da escola, │
│  da câmara nem das empresas    │
│  das plataformas.              │
│                                │
│  🔒 As suas palavras-passe     │
│  ficam guardadas só neste      │
│  telemóvel, cifradas.          │
│  Não existe nenhum servidor    │
│  nosso. Não recolhemos dados   │
│  nem usamos estatísticas.      │
│                                │
│  A app fala diretamente com    │
│  as plataformas, com os seus   │
│  próprios dados de acesso.     │
│                                │
│  Código aberto (ver código)    │
│  ☐ Percebi e quero continuar   │
│  [ Continuar ]  (ativo ao ☑)   │
└────────────────────────────────┘
```

**3.1.3 Escolher plataformas**
```
┌────────────────────────────────┐
│ ←                         2/4  │
│  O que usa para os seus filhos?│
│  Pode juntar uma ou as duas.   │
│                                │
│  ┌──────────────────────────┐  │
│  │ 🍽 Refeições e pagamentos │  │
│  │ Portal da câmara (SIGA)  │  │
│  │ [ Adicionar ]            │  │
│  └──────────────────────────┘  │
│  ┌──────────────────────────┐  │
│  │ 🎓 Escola                 │  │
│  │ Portal do agrupamento    │  │
│  │ (Inovar)  [ Adicionar ]  │  │
│  └──────────────────────────┘  │
│  Não sei qual uso (ajuda)      │
│  [ Continuar ]  (≥1 conta)     │
└────────────────────────────────┘
```
"Não sei qual uso" abre explicação com exemplos do aspeto de cada portal e dica: "é o site onde marca as refeições / onde vê o horário".

**3.1.4 Login SIGA**
```
┌────────────────────────────────┐
│ ←  Portal da câmara (SIGA)     │
│  Utilize os mesmos dados que   │
│  usa no site da câmara.        │
│  Utilizador                    │
│  [____________________]        │
│  Palavra-passe          👁     │
│  [____________________]        │
│  [ Entrar ]                    │
│  Esqueci-me da palavra-passe ↗ │
│  (abre o site da câmara)       │
└────────────────────────────────┘
```

**3.1.5 Login Inovar** (campo de agrupamento primeiro)
```
┌────────────────────────────────┐
│ ←  Portal da escola (Inovar)   │
│  Agrupamento                   │
│  [ Pesquisar pelo nome...  ]   │
│  ▸ Agrupamento Exemplo         │
│  ▸ Outro agrupamento           │
│  Não encontra? Escreva o       │
│  endereço do portal (link).    │
│  Utilizador / Palavra-passe    │
│  [ Entrar ]                    │
└────────────────────────────────┘
```

**3.1.6 A verificar** (progresso com texto, sem spinner mudo)
```
│   A iniciar sessão…            │
│   ✓ Ligação à câmara           │
│   ● A obter os seus educandos  │
```

**3.1.7 Confirmar educandos** (associação SIGA/Inovar, feita uma só vez)
```
┌────────────────────────────────┐
│ ←                         3/4  │
│  Encontrámos estes educandos   │
│                                │
│  ┌──────────────────────────┐  │
│  │ (AE) Ana Exemplo         │  │
│  │ 6.º ano · Escola Exemplo │  │
│  │ (SIGA) (Inovar)          │  │
│  │ É a mesma pessoa nas duas│  │
│  │ plataformas?             │  │
│  │ [ Sim, é a mesma ]       │  │
│  │ Não, são pessoas diferentes│ │
│  └──────────────────────────┘  │
│  Cor do educando: ( ● ● ● ● )  │
└────────────────────────────────┘
```
Só aparece quando há dúvida; se os nomes coincidem exatamente propõe já "Sim" pré-escolhido. Pode ser corrigido em Definições.

**3.1.8 Notificações (opcional)** — pedido em contexto, no fim do onboarding, não no arranque.
```
│  Quer ser avisado?       4/4   │
│  Por exemplo: "Hoje a Ana tem  │
│  almoço marcado. Pode         │
│  desmarcar até às 10:00."      │
│  [ Ativar avisos ]             │
│  Agora não                     │
```

### 3.2 Hoje (destino inicial)

```
┌────────────────────────────────┐
│ (AE) Ana ▾             ⚙       │  ← seletor + definições
│ Terça-feira, 8 de dezembro     │
│ Atualizado há 3 min            │
│                                │
│ ┌─ Precisa de atenção ───────┐ │  ← só se houver
│ │ 🍽 Almoço marcado. Pode    │ │
│ │ desmarcar até às 10:00.    │ │
│ │ (SIGA)                     │ │
│ │ 💶 Fatura de dezembro      │ │
│ │ vence em 3 dias · 26,28 €  │ │
│ │ (SIGA)       [ Ver como pagar ]│
│ └────────────────────────────┘ │
│ ┌─ Almoço ───────────────────┐ │
│ │ Almoço marcado ✓           │ │
│ │ Frango assado com arroz    │ │
│ │ Sopa de legumes · 1,46 €   │ │
│ │ (SIGA)                  ▸  │ │
│ └────────────────────────────┘ │
│ ┌─ Hoje na escola ───────────┐ │
│ │ 08:00 Português            │ │
│ │ 09:00 Português            │ │
│ │ 10:15 Matemática (TESTE)   │ │
│ │ ver horário completo ▸     │ │
│ │ (Inovar)                   │ │
│ └────────────────────────────┘ │
│ ┌─ Próximos testes ──────────┐ │
│ │ Quinta · Ciências Naturais │ │
│ └────────────────────────────┘ │
│ ┌─ Faltas ───────────────────┐ │
│ │ 1 falta por justificar     │ │
│ │ Matemática, segunda        │ │
│ └────────────────────────────┘ │
│ ┌─ Avisos novos (2) ─────────┐ │
│ └────────────────────────────┘ │
│ Hoje · Refeições · Escola · …  │
└────────────────────────────────┘
```
- Ordem fixa: Precisa de atenção → Almoço → Hoje na escola → Próximos testes → Faltas → Avisos novos.
- **Ação principal:** a pendência no topo; sem pendências, o cartão Almoço. Em ecrã 360 dp, almoço e prazo visíveis sem scroll às 8h.
- Puxar para atualizar. Cartão sem dados mostra frase explicativa (ver secção 4), nunca fica vazio.
- Fim de semana/férias: cartão "Hoje não há aulas" + próximo dia com aulas e próximo almoço marcado.
- **Vista "Todos os educandos"** (mais de um): um cartão-resumo por filho, com cor e nome, 1 linha cada para almoço/testes/faltas; tocar abre o Hoje desse filho.
```
│ ┌ (AE) Ana ─────────────────┐  │
│ │ 🍽 Almoço marcado          │  │
│ │ 📝 Teste quinta (CN)       │  │
│ │ ⚠ 1 falta por justificar   │  │
│ └───────────────────────────┘  │
│ ┌ (BE) Bruno ───────────────┐  │
│ │ 🍽 Sem almoço marcado      │  │
│ │ ✓ Tudo em ordem            │  │
```

### 3.3 Refeições

```
┌────────────────────────────────┐
│ (AE) Ana ▾             ⚙       │
│ Saldo disponível: 12,40 €      │
│ (SIGA)                         │
│ ┌ Hoje ──────────────────────┐ │
│ │ Almoço marcado ✓           │ │
│ │ Pode ser alterado até 10:00│ │
│ │ Frango assado, arroz       │ │
│ │ Preço: 1,46 €              │ │
│ └────────────────────────────┘ │
│ ◂  dezembro 2026  ▸            │
│ S  T  Q  Q  S  S  D            │
│ 1  2  3  4  5                  │
│ ✓  ✓  ✓  –  ✓                  │
│ …                              │
│ Legenda: ✓ marcado  – sem      │
│ almoço  ✕ falta  🔒 fechado    │
│ [ Ver ementa da semana ]       │
└────────────────────────────────┘
```
- Cada dia tem **símbolo + cor** (nunca só cor). Tocar num dia abre folha inferior com estado, prato, preço e limite.
- Estados: Almoço marcado; Sem almoço marcado; Já não pode ser alterado (bloqueado); Multa a pagar (com valor, só se existir).
- **v1 só leitura.** Não há botão "Desmarcar". Pode existir texto discreto: "Para alterar, use o portal da câmara." com link externo. (Escritas: issue #7.)
- Ementa: abre PDF no visualizador do sistema; sem ementa: "A câmara ainda não publicou a ementa."

### 3.4 Escola

Separadores no topo (TabRow, deslizáveis, scrollable): **Horário · Faltas · Avaliações · Comportamento · Datas**. Secções desativadas pela escola mostram-se como separador normal com o estado "não disponível" no conteúdo (ver 4.4), para o utilizador perceber que existe mas a escola não a disponibiliza.

**Horário**
```
┌────────────────────────────────┐
│ ◂  Semana de 7 a 11 dez  ▸     │
│ ( S )( T )( Q )( Q )( S )      │  ← dia selecionado
│ ┌─ Terça, 8 dez ─────────────┐ │
│ │ 08:00–09:00 Português      │ │
│ │ 09:00–10:00 Português ⚠    │ │ ← falta
│ │ 10:15–11:15 Matemática 📝  │ │ ← teste
│ │ Sala 12 · Prof. Exemplo    │ │
│ └────────────────────────────┘ │
│ Legenda: 📝 teste  ⚠ falta     │
└────────────────────────────────┘
```
Em telemóvel mostra um dia de cada vez (alternar por chips). Em ecrãs largos/tablet: grelha semanal. Tocar num tempo abre detalhe (sumário, se existir; estado da falta).

**Faltas**: lista de disciplinas com contagem "2 por justificar · 1 justificada" e limite, se existir; tocar abre faltas por data. Sem botão de justificar na v1.
**Avaliações**: por período, em cartões por disciplina; sem comparações nem "semáforos" de cor.
**Comportamento / Datas**: lista cronológica simples.

### 3.5 Finanças
```
┌────────────────────────────────┐
│ (AE) Ana ▾             ⚙       │
│ ┌ A pagar ───────────────────┐ │
│ │ 26,28 €                    │ │
│ │ Até 15 dez · Fatura de dez │ │
│ │ Entidade 21000             │ │
│ │ Referência 123 456 789 [📋]│ │
│ │ [ Copiar referência ]      │ │
│ └────────────────────────────┘ │
│ Saldo: 12,40 €                 │
│ Faturas                        │
│ ▸ Novembro · 26,28 € · Paga ✓  │
│ ▸ Outubro  · 24,82 € · Paga ✓  │
└────────────────────────────────┘
```
- Ação principal: **Copiar referência** (entidade + referência + valor ficam copiáveis separadamente por toque longo/ícone).
- Nada a pagar: "Está tudo pago. Obrigado!" com ícone ✓.
- Fatura vencida: etiqueta "Em atraso" com ícone e texto, não só vermelho.

### 3.6 Mensagens
```
┌────────────────────────────────┐
│ (Todos ▾)     ( Todas ) (Escola)(Câmara)│
│ ● Reunião de pais – 3.º período│
│   Escola · há 2 dias           │
│ ● Pagamento de novembro        │
│   Câmara · há 5 dias           │
│   Visita de estudo             │
│   Escola · 28 nov              │
└────────────────────────────────┘
```
- ● = não lida (além do ponto, texto a negrito e descrição "não lida" para TalkBack). Lidas só localmente.
- Detalhe: título, origem, data, corpo (HTML sanitizado), anexos (abrir fora da app).
- Sem enviar/responder na v1.

### 3.7 Definições
```
Contas
 ▸ Portal da câmara (SIGA) · ligado ✓
 ▸ Portal da escola (Inovar) · ligado ✓
 ▸ Adicionar outra conta
Educandos e associação ▸
Notificações ▸  (por tipo e por educando, antecedência do lembrete)
Widget ▸ (como adicionar)
Aspeto: tamanho do texto (segue o sistema) · tema claro/escuro/sistema · alto contraste
Privacidade ▸ (o que fica guardado, como apagar tudo)
Ajuda ▸ · Reportar um problema ▸ · Sobre / código aberto / licença
```
- "Remover conta" pede confirmação: "Vai apagar a palavra-passe e os dados guardados desta conta. Os dados no portal não são afetados."
- "Apagar todos os dados" na Privacidade.

## 4. Estados especiais (todos os ecrãs)

Todos os estados usam o mesmo padrão: **ícone + título curto + 1 frase + 1 ação**. Cada um é localizado: afeta só o cartão/secção em causa.

### 4.1 Vazio
```
   🍽
   Sem almoço marcado hoje
   A Ana não tem almoço marcado para hoje.
```
Vazio nunca é um ecrã em branco. Exemplos: "Sem testes nos próximos 7 dias", "Sem faltas — tudo em ordem", "Sem avisos novos".

### 4.2 Primeira carga
Esqueleto (skeleton) em vez de spinner centrado; se há cache, mostra a cache imediatamente e atualiza em segundo plano com barra de progresso fina no topo (indicador também anunciado).

### 4.3 Sem rede
Banner persistente no topo (não bloqueia):
```
┌────────────────────────────────┐
│ ☁✕ Sem ligação à internet.     │
│ A mostrar dados de há 2 h.     │
│                  [ Tentar de novo ] │
└────────────────────────────────┘
```
Sem cache e sem rede: "Ainda não temos dados guardados. Ligue-se à internet para os ver." [Tentar de novo].

### 4.4 "Não disponível nesta escola"
Quando a plataforma desativa a secção (por configuração da escola). **Não é erro e não pede novo login.**
```
   🏫
   A sua escola não disponibiliza
   esta informação
   Algumas escolas não ativam esta
   secção no portal. Não é um
   problema da app nem da sua conta.
   (sem botão de repetir)
```
Estilo neutro (cinzento), nunca vermelho. Nenhum alarme, nenhuma notificação. Mesma lógica para "A câmara não disponibiliza esta informação".

### 4.5 Erro de ligação à plataforma (5xx, tempo esgotado)
```
   ⚠ Não conseguimos falar com o portal da câmara
   O portal pode estar em manutenção. Vamos tentar mais tarde.
   [ Tentar agora ]   Ver dados guardados
```
Repetições com espera progressiva; o botão "Tentar agora" tem tempo de espera visível se demasiado frequente ("tente daqui a 1 minuto").

### 4.6 Sessão expirada / credenciais inválidas
- Inovar com token de 1 h: renovação silenciosa; o utilizador não vê nada.
- Falha ao renovar (password mudou):
```
   🔑 A palavra-passe do portal da escola mudou?
   Introduza-a de novo para continuar a ver os dados.
   [ Atualizar palavra-passe ]
```
Só pede a conta afetada; as outras continuam a funcionar.

### 4.7 Captcha
A app **nunca repete o login sozinha** quando a plataforma pede captcha.
```
   🤖 O portal quer confirmar que é uma pessoa
   Isto acontece por vezes por segurança do próprio portal.
   Vai ver uma página do portal para confirmar.
   [ Confirmar no portal ]     Agora não
```
"Confirmar no portal" abre WebView dentro da app (barra de título com o domínio e botão Fechar). No fim: "Feito! A voltar à app…". "Agora não" mostra dados guardados e um lembrete discreto (cartão no topo do Hoje) até resolver.

### 4.8 Secção deixou de funcionar (API mudou)
```
   🛠 Esta secção deixou de funcionar
   O portal pode ter mudado. Estamos a par: reportar ajuda a corrigir.
   [ Reportar problema ]   (nenhum dado pessoal é enviado)
```
O resto da app continua normal. O relatório é pré-preenchido (versão, secção, código de erro) e abre o GitHub/e-mail do utilizador; nada é enviado automaticamente.

### 4.9 Educando sem dados numa plataforma
Chip de origem em falta no cartão e convite discreto: "Junte a conta da escola para ver horário e faltas." (link para Definições).

## 5. Design system (Material 3)

### 5.1 Fundamentos
- Material 3 com cor dinâmica **desligada por omissão** (a cor por educando tem de ser consistente); tema claro/escuro; opção de alto contraste.
- Forma: cantos 16 dp nos cartões, 12 dp em chips/campos, 28 dp em botões principais (forma arredondada).
- Elevação mínima: cartões com cor de superfície e contorno subtil, não sombras fortes.

### 5.2 Paleta

Base (marca): azul-petróleo, calmo e sério.

| Papel | Claro | Escuro |
|---|---|---|
| Primary | #00606E | #7DD3E3 |
| On primary | #FFFFFF | #00363E |
| Primary container | #BDEBF3 | #004D58 |
| Surface | #F9FAFA | #101415 |
| On surface | #191C1D | #E1E3E3 |
| Outline | #70797B | #8A9294 |

Semânticas (sempre acompanhadas de ícone e texto):

| Estado | Claro | Escuro | Ícone |
|---|---|---|---|
| Sucesso (almoço marcado, pago) | #1B6B3A | #8FD9A6 | ✓ |
| Atenção (prazo, falta por justificar) | #8A5100 | #FFBE6B | ⚠ |
| Erro/urgente (em atraso) | #B3261E | #F2B8B5 | ! |
| Informação/neutro (não disponível) | #4A5568 | #B8C0CC | ⓘ |

Cor por educando (8 opções, escolhida automaticamente e editável; usadas em avatar, barra lateral dos cartões e cabeçalho do seletor). Todas com contraste ≥ 4,5:1 com texto branco no modo claro (e variante clara no escuro):

| Nome | Claro | Escuro |
|---|---|---|
| Azul | #1F5FBF | #A9C7FF |
| Verde | #2E6B34 | #A5D6A7 |
| Laranja | #A34A00 | #FFB77C |
| Roxo | #6B3FA0 | #D7BAFF |
| Rosa | #A8326A | #FFB0D0 |
| Turquesa | #006A60 | #6FD9CB |
| Dourado | #7A5A00 | #F2C94C |
| Cinza-azul | #4B5F7A | #B6C7E3 |

Regra: a cor por educando **identifica**, nunca **significa** estado. O nome e as iniciais aparecem sempre junto à cor. As cores de origem (SIGA/Inovar) **não** existem: ambas usam um chip neutro com texto, para não competir com a cor do educando.

### 5.3 Tipografia
- Fonte: **Roboto Flex/Roboto** do sistema (sem descarregar fontes; arranque rápido, privacidade). Tamanhos em `sp`.

| Estilo | sp | Uso |
|---|---|---|
| Headline small | 24 | título de ecrã, valor principal ("26,28 €") |
| Title medium | 16 (peso 500) | título de cartão |
| Body large | 16 | texto corrente |
| Body medium | 14 | texto secundário (mínimo para texto informativo) |
| Label large | 14 (500) | botões, chips |
| Label small | 12 | só rótulos auxiliares (hora de atualização); nunca informação essencial |

- Linhas de texto a 1,4× o tamanho; largura de leitura máx. ~60 caracteres em ecrãs largos.
- Datas por extenso em PT-PT ("terça-feira, 8 de dezembro"); horas 24 h ("10:00"); valores "26,28 €" (vírgula, espaço antes de €).

### 5.4 Espaçamento e grelha
- Grelha de 4 dp; espaçamentos 4 · 8 · 12 · 16 · 24 · 32.
- Margens de ecrã 16 dp; espaço entre cartões 12 dp; padding interno de cartão 16 dp.
- Largura < 600 dp: 1 coluna; 600–840 dp: 2 colunas no Hoje; > 840 dp: navigation rail em vez de barra inferior.
- Bottom bar: 80 dp de altura; botões principais 56 dp.

### 5.5 Componentes

**Cartão do Hoje** (`TodayCard`)
```
┌▌ Título do cartão ─────────── (SIGA) ┐
│▌ Resposta principal (Body large)      │
│▌ Detalhe secundário                   │
│▌ [Ação principal opcional]        ▸   │
└──────────────────────────────────────┘
```
- Barra lateral de 4 dp na cor do educando (só no modo "Todos").
- Estrutura fixa: título → resposta → detalhe → ação. Toda a área é tocável (≥ 48 dp de altura); ação principal visível só se for realmente necessária.
- Variantes: normal, atenção (fundo container âmbar + ícone ⚠), sucesso, neutro/não disponível, erro localizado, carregando (skeleton).

**Chip de origem** (`SourceChip`): "SIGA · Câmara" ou "Inovar · Escola". Pequeno (Label small, contorno, sem preenchimento), ícone neutro, 24 dp visual mas **área de toque 48 dp** (tocar explica "Estes dados vêm do portal da câmara (SIGA)"). Mostra "há 3 min" opcionalmente.

**Badges**
- **Teste** (`📝 Teste`): fundo container primário, texto escuro; ícone obrigatório.
- **Falta** (`⚠ Falta`): contentor âmbar para "por justificar"; neutro com ✓ para "justificada".
- **Em atraso**: erro com ícone "!" e texto.
- **Não lidas** (contador): fundo erro/primário, máx. "9+".
- Cada badge tem texto + ícone + contraste ≥ 4,5:1; descrição completa para TalkBack ("Teste de Matemática às 10:15").

**Seletor de educando** (`ChildSwitcher`): avatar circular 40 dp (iniciais, cor do educando) + nome próprio + seta; área 48 dp mínimo; folha inferior com lista e radio.

**Banner de estado** (`StatusBanner`): sem rede, captcha pendente, sessão a renovar.

**Estado vazio/erro** (`EmptyState`): ícone 48 dp + título + frase + ação opcional.

**Outros:** campos de texto M3 outlined (rótulo sempre visível, não só placeholder), botões preenchido (principal) / tonal (secundário) / texto (terciário); folha inferior para detalhes; snackbar para confirmações ("Referência copiada"); diálogos só para ações destrutivas.

**Ícones:** Material Symbols (outlined); ícone sempre acompanhado de texto, exceto ações universais (voltar, definições) com descrição de conteúdo.

### 5.6 Movimento
Transições curtas (150–250 ms), padrão M3; respeitar "remover animações" do sistema; sem animações a piscar.

## 6. Acessibilidade

Meta: **WCAG 2.2 AA** em todos os ecrãs.

### 6.1 Cor e contraste
- Texto normal ≥ 4,5:1; texto grande e componentes de UI ≥ 3:1, em claro e escuro.
- **Nunca depender só da cor**: todo estado tem ícone e texto (✓ marcado, ⚠ por justificar, "Em atraso"). O calendário de refeições usa símbolo + cor + legenda em texto.
- Teste obrigatório com simulador de daltonismo e com modo de alto contraste.

### 6.2 Tamanho do texto
- Tudo em `sp`; **testado até 200 %** (escala de fonte do sistema e "tamanho de exibição" grande) sem perda de conteúdo nem sobreposição.
- Layouts adaptáveis: a 150–200 %, linhas de chips passam a empilhar, cartões crescem em altura, tabs do separador deslizam; nenhuma altura fixa em contentores de texto; textos não são truncados em informação essencial (nome da disciplina, hora, valor).
- Barra inferior: com escala > 150 %, etiquetas podem quebrar em 2 linhas; ícones mantêm-se.

### 6.3 Alvos e toque
- Alvos tocáveis ≥ **48 × 48 dp**, com 8 dp de espaço entre alvos adjacentes; chips pequenos expandem a área de toque.
- Nenhuma ação depende de gesto complexo (deslizar, toque longo). Gestos têm sempre alternativa (botão). Puxar para atualizar tem também botão "Atualizar" no menu.

### 6.4 TalkBack e tecnologias de apoio
- Cada cartão é **um único elemento** com descrição completa e ordenada: "Almoço. Almoço marcado. Frango assado com arroz. Pode alterar até às 10:00. Origem: portal da câmara. Atualizado há 3 minutos."
- Cabeçalhos marcados como tal (navegação por cabeçalhos); ordem de foco igual à ordem visual.
- Badges/contadores descritos ("2 mensagens não lidas"). Estados com `stateDescription` (marcado/não marcado).
- Mudanças dinâmicas (atualização concluída, erro) anunciadas por região viva (`liveRegion` educada), sem interromper.
- Campos de login com rótulo, dica e erro associados; botão mostrar/ocultar password com estado anunciado; gestor de palavras-passe compatível (autofill) e sem bloquear colar.
- Calendário: cada dia lido como "terça, 8 de dezembro: almoço marcado".
- Imagens decorativas ignoradas; ícones informativos com descrição.
- Compatível com Switch Access e teclado (ordem de tabulação, foco visível ≥ 3:1).
- Idioma da app marcado como `pt-PT` para o sintetizador de voz.

### 6.5 Outros
- Sem limites de tempo; sem conteúdo intermitente; orientação vertical e horizontal; zoom de ecrã suportado.
- Linguagem: nível de leitura simples, frases curtas, voz ativa, **tratamento neutro, sem pronome** (formas verbais sem pronome: "Pode desmarcar até às 10:00").
- Checklist antes de cada release: Accessibility Scanner, TalkBack a percorrer os fluxos principais, fonte a 200 %, modo escuro, daltonismo, só teclado.

## 7. Microcopy (PT-PT)

Tom: calmo, direto, respeitoso. Sem exclamações excessivas, sem calão, sem jargão. Nunca culpar. Usar o nome próprio do educando.

### 7.1 Vocabulário

| Em vez de... | Escrever... |
|---|---|
| Requisição / requisitado | Almoço marcado |
| Anular requisição | Desmarcar almoço |
| Token expirado | A sessão terminou |
| Falta injustificada | Falta por justificar |
| Autenticação falhou | Utilizador ou palavra-passe incorretos |
| Erro 401/403/500 | (frase humana; ver abaixo) |
| Sincronizar | Atualizar |
| Carteira / wallet | Saldo |
| Notificação | Aviso |
| Endpoint / API / servidor | Portal |
| Offline | Sem ligação à internet |
| Captcha / reCAPTCHA | Confirmar que é uma pessoa |

### 7.2 Mensagens importantes

| Situação | Mensagem |
|---|---|
| Almoço marcado | Almoço marcado. Pode desmarcar até às 10:00. |
| Sem almoço | Sem almoço marcado hoje. |
| Já não pode alterar | Já não pode alterar o almoço de hoje. |
| Multa | Atenção: este almoço tem uma multa de 1,50 €. |
| Teste amanhã | Amanhã, a Ana tem teste de Matemática. |
| Falta nova | Nova falta da Ana: Matemática, 10:15. |
| Fatura a vencer | A fatura de dezembro vence em 3 dias (26,28 €). |
| Fatura em atraso | A fatura de novembro está em atraso (26,28 €). |
| Nada a pagar | Está tudo pago. |
| Saldo baixo | O saldo da Ana é 2,30 €. Pode não chegar para os próximos almoços. |
| Password errada | Utilizador ou palavra-passe incorretos. Confirme os dados no site do portal. |
| Agrupamento não encontrado | Não encontrámos esse agrupamento. Confirme o endereço do portal. |
| Sem rede | Sem ligação à internet. A mostrar dados de há 2 h. |
| Portal indisponível | O portal da câmara não está a responder. Tentamos de novo mais tarde. |
| Secção desativada | A sua escola não disponibiliza esta informação no portal. |
| Captcha | O portal quer confirmar que é uma pessoa. Toque para confirmar. |
| API mudou | Esta secção deixou de funcionar. O portal pode ter mudado. |
| Conta removida | Conta removida. As suas palavras-passe foram apagadas deste telemóvel. |
| Referência copiada | Referência copiada. |
| Atualizado | Atualizado há 3 min / agora mesmo / ontem às 18:30 |

### 7.3 Texto de privacidade (curto, onboarding)
"As suas palavras-passe ficam guardadas só neste telemóvel, cifradas. Não temos servidor, não recolhemos dados e não usamos estatísticas. A app fala diretamente com o portal da câmara e da escola."

### 7.4 Aviso não oficial (curto)
"Esta app é feita por voluntários e não tem qualquer ligação à Edubox, à Inovar+, à câmara ou à escola. Os portais podem mudar a qualquer momento e a app deixar de mostrar algum dado."

## 8. Notificações

Princípios: poucas, úteis, acionáveis, identificam o educando pelo nome próprio, nunca revelam mais do que o necessário no ecrã bloqueado (a 1.ª linha basta). Canais separados por tipo para o utilizador controlar. Verificação periódica espaçada (≥ 15 min, poucas vezes por dia); sem duplicados; tocar abre o ecrã relevante.

| Canal | Quando | Título | Texto |
|---|---|---|---|
| Almoço | X min antes do limite, só se há almoço marcado | Almoço da Ana | Está marcado. Pode desmarcar até às 10:00. |
| Testes | Véspera, ao fim da tarde | Teste amanhã | Amanhã, a Ana tem teste de Matemática. |
| Faltas | Nova falta registada | Nova falta | Ana: Matemática, hoje às 10:15. |
| Pagamentos | 3 dias antes do prazo e no dia | Fatura a vencer | A fatura de dezembro (26,28 €) vence a 15 dez. |
| Avisos | Aviso novo da escola/câmara | Aviso da escola | Reunião de pais – 3.º período. |
| Estado da conta | Só quando necessário (captcha, password) | Precisa de si | O portal da escola pede confirmação. Toque para resolver. |

- Importância normal para todos; "Estado da conta" alta; nenhuma emite som por omissão exceto Almoço e Pagamentos (configurável).
- Lembretes de almoço e pagamentos agrupados quando há vários filhos ("Almoços de hoje: Ana e Bruno").
- Ações na notificação: apenas "Abrir". Sem ações de escrita na v1.
- Definições: ligar/desligar por canal e por educando; hora de silêncio (por omissão 21:00–07:00); antecedência do lembrete (15 / 30 / 60 min).
- Permissão `POST_NOTIFICATIONS` pedida só após o utilizador tocar em "Ativar avisos", com explicação prévia (ver 3.1.8). Se recusar, a app funciona normalmente e mostra, no Hoje, um convite discreto uma única vez.

## 9. Widget

Dois tamanhos, Material 3 (Glance), com cantos arredondados e cor do educando.

**Pequeno (2×2): almoço de hoje**
```
┌──────────────┐
│ Ana          │
│ 🍽 Almoço    │
│ marcado ✓    │
│ até 10:00    │
└──────────────┘
```
**Médio (4×2): hoje**
```
┌────────────────────────────┐
│ Ana · terça, 8 dez         │
│ 🍽 Almoço marcado          │
│ 10:15 Matemática (teste)   │
│ ⚠ 1 falta por justificar   │
│ Atualizado há 20 min       │
└────────────────────────────┘
```
- Configuração ao adicionar: escolher o educando (e "Todos" no médio, alternando).
- Tocar abre o Hoje desse educando.
- **Estados:** sem sessão/sem dados: "Abra a app para começar" (toque abre a app); sem ligação: mostra última cache com "há X"; dados com mais de 24 h: texto cinzento e "Desatualizado". Nunca mostra ecrã em branco.
- Contraste e texto conforme secção 6; texto do widget respeita a escala de fonte (tamanho médio passa a mostrar menos linhas em vez de cortar texto); descrição única para TalkBack.
- Atualiza ao abrir a app, após atualização em segundo plano e periodicamente (limitado pelo sistema); sem polling dedicado agressivo.
- Por privacidade, opção "Esconder detalhes no ecrã de bloqueio/no ecrã inicial" (mostra só "Almoço: marcado").

## 10. Modo simples (Could)

Para utilizadores pouco técnicos (ex.: avós): texto 130 %, só 3 destinos (Hoje, Refeições, Mensagens), cartões maiores e uma pergunta por ecrã; ativado em Definições > Aspeto. Não requer outro código de dados; apenas outra apresentação.

## 11. Responsividade e orientação

- Telemóvel (< 600 dp): barra inferior; 1 coluna.
- Tablet/dobrável (≥ 600 dp): 2 colunas no Hoje; ≥ 840 dp: navigation rail à esquerda e master-detail em Mensagens.
- Horizontal: mesmo conteúdo, sem esconder ações.

## 12. Instruções para a equipa de implementação

### 12.1 Consistência
- Implementar `TodayCard`, `SourceChip`, `EmptyState`, `StatusBanner`, `ChildSwitcher` como componentes reutilizáveis num módulo de design system; nenhum ecrã reimplementa cartões à mão.
- Todos os textos em `strings.xml` (pt-PT como idioma base), nenhum texto visível hardcoded; usar `plurals` para contagens ("1 falta" / "2 faltas") e formatação de data/moeda com `Locale("pt","PT")`.
- Todos os estados da secção 4 têm *preview* e teste de UI (Compose) com dados fictícios ("Ana Exemplo").

### 12.2 Economia de tokens e escolha de modelo (para as equipas)
Para não gastar tokens sem necessidade, adequar o modelo e o esforço à tarefa:
- **Tarefas mecânicas** (renomear, formatar, strings, fixtures, boilerplate, testes simples, atualizar docs): usar o modelo mais leve/rápido e raciocínio curto.
- **Tarefas de implementação normais** (ecrãs, repositórios, parsers com testes): modelo intermédio, raciocínio moderado.
- **Tarefas difíceis ou de risco** (autenticação/Keystore, criptografia, captcha, concorrência, WorkManager, migrações, depuração de bugs não óbvios, decisões de arquitetura): modelo mais capaz e raciocínio mais profundo, mas só aí.
- Ler apenas os ficheiros necessários: `ls`/`grep` antes de abrir; ler intervalos de linhas em vez do ficheiro todo; não reler o que já se sabe.
- Correr só a task Gradle do módulo em que se trabalha; o build completo apenas no fim; usar `--offline`.
- Sem subagentes/revisões multi-agente para alterações pequenas; tarefas grandes divididas por módulo, com contexto mínimo para cada.
- Relatórios finais curtos e objetivos; não gerar documentos de resumo extra.

## 13. Questões em aberto
- Tratamento por "você" implícito vs. "o/a senhor/a" em escolas com público mais velho (testar com utilizadores reais).
- Cor dinâmica Material You como opção, desde que as cores por educando se mantenham reconhecíveis.
- Fonte/estilo do logótipo e ícone da app (fora do âmbito deste documento).
- Se a barra inferior deve ocultar destinos sem conta (decisão atual: manter com convite).

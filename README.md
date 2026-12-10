# 🎒 escola-pais

**Uma app Android open-source para encarregados de educação que junta, num só ecrã, tudo o que hoje está
espalhado por várias plataformas escolares portuguesas — refeições, ementas, horário, faltas, sumários,
avaliações, avisos e pagamentos.**

> ⚠️ **Projeto comunitário e não oficial.** Não tem qualquer ligação à Edubox S.A., à Inovar+,
> aos municípios ou aos agrupamentos de escolas. Cada encarregado usa **as suas próprias credenciais**
> para aceder **aos seus próprios dados**.

---

## 🤔 O problema

Para acompanhar a vida escolar de um filho, um encarregado de educação em Portugal tem hoje de usar
**várias plataformas diferentes**, cada uma com o seu login, o seu site e o seu aspeto:

| Plataforma | Quem gere | O que tem | App para pais? |
|---|---|---|---|
| **SIGA** (Edubox) | Câmara Municipal | marcar/desmarcar refeições, ementas, saldo, faturas, notificações da câmara, candidaturas ASE | ❌ só web |
| **Inovar Consulta** (Inovar+) | Agrupamento de escolas | horário, faltas, sumários, avaliações, avisos, documentos | ❌ só web |
| **Inovar SIGE** | Agrupamento | cartão escolar, bar, refeitório | ✅ (app separada) |

Resultado: para saber *"a minha filha tem almoço marcado amanhã, qual é a ementa, a que horas sai e
se tem alguma falta"* é preciso abrir dois ou três sites diferentes, no telemóvel, em páginas que não
foram pensadas para telemóvel. E esquecer-se de desmarcar uma refeição até às 10h custa dinheiro.

## 💡 A solução

Uma única app onde o encarregado faz login **uma vez em cada plataforma que o seu concelho/escola usa**,
e a partir daí vê **tudo consolidado por educando**:

```
┌─ Ana · 6.º ano · terça, 8 dez ─────────────────────────────┐
│ 08:00 PORT   09:00 PORT   10:15 MAT   11:15 CN  …           │  ← Inovar
│ 🍽  Almoço marcado · Normal · 1,46 €     [Desmarcar até 10:00] │  ← SIGA
│     Ementa: sopa de legumes, frango assado com arroz…       │  ← SIGA
│ ⚠  1 falta esta semana (MAT, segunda)                       │  ← Inovar
│ 📝 Sumário PORT: "Texto narrativo: estrutura…"              │  ← Inovar
│ 💶 Fatura de novembro · 26,28 € · paga                       │  ← SIGA
│ 🔔 2 avisos novos (escola + câmara)                          │  ← Inovar + SIGA
└──────────────────────────────────────────────────────────────┘
```

O encarregado não precisa de saber de onde vem cada informação — vê *a vida escolar do filho*.

### Funcionalidades

- **Ecrã "Hoje"** por educando: mostra só os blocos que importam hoje — horário, entradas/saídas, saldo do cartão, faltas por justificar, próximos testes e desmarcar almoço — e cada bloco leva ao sítio certo. Os dados são obtidos da rede logo ao abrir a app.
- **Refeições**: calendário do mês com dias marcados, preço, prazos; **marcar/desmarcar almoços (beta)**, sempre com confirmação, aviso de multa e verificação no calendário da câmara.
- **Lembretes inteligentes**: "Ainda podes desmarcar o almoço de hoje até às 10:00", "Falta marcar refeições para a próxima semana".
- **Ementas**: ementa do dia/semana, com widget no ecrã inicial.
- **Escola**: horário do ano letivo (vista de semana e de mês, com os testes marcados), faltas, sumários, **avaliações organizadas por disciplina** (notas intercalares e nota final do semestre, com descrição, observação do professor, e apreciação/medidas por período; aviso quando saem), comportamento, documentos, e um separador **Eventos** com testes, atividades e datas importantes (próximos por semana, anteriores recolhidos, distintivo com os dos próximos 7 dias). Navegação só com ícones (com nome ao premir longamente).
- **Entradas e saídas** (separador «Acessos» em Escola): horas a que o educando entrou/saiu da escola, por dia, só com o login do Inovar (depende de a escola ter o sistema SIGE/torniquetes). Aviso opcional por educando ao entrar/sair (desligado por omissão).
- **Finanças** (por separadores): **Cartão da escola** (cartão NORMAL via Inovar SIGE/Unicard — saldo, extrato de movimentos, detalhe de cada compra e carregamento, fatura em PDF e validade do cartão), **Refeições** (saldo e referências da câmara) e **Faturas** (faturas, recibos, prazos; nas faturas por pagar, **Entidade, Referência e Valor** com botão de copiar em cada um, para pagar na app do banco, e **Transferir fatura** com o PDF oficial, o mesmo do portal SIGA). Aviso opcional de saldo baixo (desligado por omissão).
- **Mensagens**: notificações da câmara e avisos da escola numa só caixa, com aviso (e toque para abrir) quando chega uma nova.
- **Referências Multibanco**: a referência de cada fatura por pagar aparece na app (lida do PDF oficial da fatura, quando a câmara não a dá de outra forma), pronta a copiar; aviso quando surge uma referência nova (com a nota de que normalmente só se pode pagar a partir do dia seguinte), lembrete na manhã seguinte e dois dias antes do prazo.
- **Calendário do telemóvel (opcional)**: botão "Adicionar ao calendário" em cada teste e sincronização opcional com um calendário à sua escolha; a app só mexe nos eventos que criou.
- **Vários educandos** e **vários concelhos/agrupamentos** na mesma app.
- **Partilhar com outro encarregado**: o outro telemóvel fica configurado lendo dois códigos QR (cifrados, sem internet nem servidores, sem reescrever palavras-passe).
- **Funciona com o que houver**: só SIGA, só Inovar, ou ambos.

## 📲 Como instalar

A app ainda não está na Google Play. Para instalar:

1. No telemóvel Android (versão 8.0 ou mais recente), vá a
   **[Releases](https://github.com/PJFonseca/escola-pais/releases)** e transfira o ficheiro `.apk`
   da versão mais recente.
2. Permita a instalação a partir do navegador ou do gestor de ficheiros quando o Android pedir.
3. Abra o ficheiro e toque em **Instalar**.

**Atualizações automáticas:** depois da primeira instalação, a app procura sozinha versões novas
nos Releases (ao abrir e uma vez por dia) e oferece-se para as instalar. O Android pede, uma única vez,
autorização para a app instalar atualizações («instalar apps desconhecidas»). Também pode tocar em
**Definições → Sobre → Procurar atualizações**.

Passo a passo completo, com as contas do SIGA e do Inovar, em **[docs/guia-pais.md](docs/guia-pais.md)**.

## 🛠️ Como compilar

Requisitos: JDK 21, Android SDK com as plataformas `android-35`/`android-36` e as build-tools 34/35.
O projeto usa o Gradle wrapper (Gradle 8.11.1).

```bash
export JAVA_HOME=/caminho/para/java-21
export ANDROID_HOME=$HOME/Android/Sdk

./gradlew --offline --console=plain test          # testes unitários (dados fictícios)
./gradlew --offline --console=plain :app:assembleDebug   # APK de depuração
```

Se o `--offline` falhar por falta de dependências, corra sem essa opção uma vez para as descarregar.
Os testes não fazem pedidos de rede ao SIGA nem ao Inovar.

## 🔐 Privacidade em primeiro lugar

- **Sem servidor intermédio.** A app comunica **diretamente** do telemóvel com o SIGA e o Inovar —
  exatamente como o browser do encarregado. Não existe nenhum servidor deste projeto.
- **As credenciais ficam no telemóvel**, cifradas no Android Keystore. Nunca são enviadas a terceiros.
- **Sem analytics, sem publicidade, sem rastreio.** Detalhes em [PRIVACY.md](PRIVACY.md).
- **Código aberto** (GPL-3.0): qualquer pessoa pode verificar o que a app faz.

## 🤝 Ser um bom cidadão

A app foi desenhada para não sobrecarregar as plataformas oficiais:

- identifica-se com um `User-Agent` próprio (`escola-pais/<versão> (+github.com/PJFonseca/escola-pais)`);
- atualiza poucas vezes por dia e guarda os dados localmente (cache);
- só altera dados (ex.: marcar refeições) com **confirmação explícita** do utilizador;
- não tenta contornar reCAPTCHA ou outros mecanismos de segurança.

## 🏗️ Arquitetura

```
app (Android · Kotlin · Jetpack Compose)
 ├─ ui/         Hoje · Calendário · Refeições · Escola · Finanças · Mensagens
 ├─ core-model/ Educando, Aula, Refeição, Ementa, Falta, Avaliação, Sumário, Documento, Mensagem, Pagamento
 └─ connectors/
     ├─ siga/      SIGA (Edubox)        → docs/siga-api.md
     └─ inovar/    Inovar Consulta + SIGE/Unicard (cartão, acessos) → docs/inovar-api.md, docs/sige-sistema-referencia.md
```

- Cada **conector** trata do login e da comunicação com uma plataforma e converte os dados para o
  **modelo comum**. A interface só conhece o modelo comum.
- A **mesma criança** em plataformas diferentes é associada automaticamente (nome + escola) e
  confirmada uma vez pelo encarregado.
- Cada concelho usa um servidor SIGA próprio (`node1`, `node2`, …) e cada agrupamento um endereço
  Inovar próprio (`<agrupamento>.inovarmais.com`) — a app descobre/pede isso no login.

## 🗺️ Estado e roadmap

Projeto **lançado**: validado em dispositivo com contas reais e publicado nas *Releases* (versão atual: **v0.5.2**). Continua a crescer em cobertura de concelhos/agrupamentos e funcionalidades.

| Fase | Estado |
|---|---|
| Mapeamento da API do SIGA (leitura) | ✅ [docs/siga-api.md](docs/siga-api.md) |
| Mapeamento do Inovar Consulta (leitura) | ✅ [docs/inovar-api.md](docs/inovar-api.md) |
| Modelo de dados comum (`core-model`) | ✅ |
| Conectores SIGA e Inovar (Kotlin, com testes com dados fictícios) | ✅ implementados e validados com contas reais |
| App: login, ecrã "Hoje", refeições, escola, finanças, mensagens | ✅ implementada e validada em dispositivo |
| Notificações e widget | 🟡 implementados; falta afinar textos e agrupamento por educando |
| Guia para pais e política de privacidade | 🟡 [guia](docs/guia-pais.md) e [PRIVACY.md](PRIVACY.md) |
| Versões (APK) publicadas nas *Releases* (atual v0.5.2) | ✅ |
| Marcar/desmarcar refeições (SIGA) | 🟡 beta na v0.2.0: implementado a partir do frontend oficial; falta validar com conta real ([#7](https://github.com/PJFonseca/escola-pais/issues/7)) |
| Justificar faltas | ⏳ fase 2 |
| Acessibilidade (tipos de letra grandes, TalkBack, tema escuro) | ⏳ por verificar |
| Cartão da escola (Inovar SIGE/Unicard): saldo, extrato, detalhe, fatura PDF, entradas/saídas | ✅ v0.5.0 |
| Faturas da câmara (SIGA): PDF oficial e referência Multibanco para copiar | ✅ v0.5.2 |
| Outras plataformas (ex.: GIAE, E360) | 💭 ideias |

## 🧪 Ferramentas de exploração

A pasta [`tools/`](tools/) tem scripts Python **só de leitura** usados para documentar as APIs.
Por omissão mostram apenas a **estrutura** das respostas (nomes de campos), não os valores,
para que os resultados possam ser partilhados sem expor dados pessoais.

```bash
# credenciais FORA do repositório
mkdir -p ~/.config/escola-pais && chmod 700 ~/.config/escola-pais
printf 'user=...\npass=...\n' > ~/.config/escola-pais/siga.cred && chmod 600 ~/.config/escola-pais/siga.cred

pip install requests
SIGA_CRED=~/.config/escola-pais/siga.cred python3 tools/siga_explore.py
```

## 🙋 Como ajudar

Este projeto só funciona bem se cobrir muitos concelhos e agrupamentos. Podes ajudar:

- **Testando no teu concelho/agrupamento** e abrindo uma issue a dizer se funciona
  (usa o template *"O meu concelho / agrupamento"*).
- **Indicando escolas em falta**: o agrupamento Inovar não aparece na lista da app? Abre uma issue com o nome e o
  endereço (`xxx.inovarmais.com`). A lista fica em `app/src/main/assets/inovar-agrupamentos.json` e pode ser
  atualizada com `tools/update_agrupamentos.py`.
- **Documentando** endpoints novos ou diferenças entre concelhos (sem dados pessoais!).
- **Programando**: Kotlin/Android, design, testes.
- **Divulgando** junto da associação de pais da tua escola.

Lê o [CONTRIBUTING.md](CONTRIBUTING.md) antes de contribuir.

## ❓ Perguntas frequentes

**Isto é legal?**
A app faz, por conta do encarregado e com as credenciais dele, o mesmo que ele faria no browser.
Os termos de utilização das plataformas não proíbem clientes de terceiros, mas também não os autorizam
expressamente, e as APIs não são oficiais — podem mudar a qualquer momento. Estamos abertos a colaborar
com a Edubox, a Inovar+ e os municípios para ter acesso oficial.

**Porque não usar só o site?**
Porque são vários sites, sem notificações, pouco adaptados ao telemóvel, e sem vista consolidada.

**A app vai guardar os meus dados num servidor?**
Não. Não existe servidor. Tudo fica no teu telemóvel.

**E iOS?**
Para já Android. A arquitetura (conectores + modelo comum) permite no futuro usar Kotlin Multiplatform.

**Foi feito com inteligência artificial?**
Sim, em parte — ver a secção seguinte.

## 🤖 Desenvolvido com ajuda de IA

Este projeto está a ser criado com a ajuda de inteligência artificial — o assistente
[Claude Code](https://claude.com/claude-code) (Anthropic). A IA foi usada para:

- analisar o funcionamento das plataformas e mapear as APIs (`docs/`);
- escrever a documentação, as ferramentas de exploração e o código;
- propor a arquitetura e o roadmap.

Todas as decisões, testes com contas reais e revisões são feitos por pessoas. Os commits com
contribuição da IA estão identificados com `Co-Authored-By: Claude`.

Acreditamos que a IA e a automação podem ajudar as famílias a lidar com a burocracia escolar — e
que fazê-lo de forma aberta e transparente é a melhor maneira.

## 📄 Licença

[GPL-3.0](LICENSE) — podes usar, estudar, modificar e partilhar; versões modificadas distribuídas
têm de continuar abertas.

Marcas e nomes (SIGA, Edubox, Inovar, Inovar+) pertencem aos respetivos titulares e são usados
apenas para identificar as plataformas com que a app é compatível.

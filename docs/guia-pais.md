# Guia para encarregados de educação

Este guia explica, passo a passo, como instalar e usar a **Escola Pais** no telemóvel.

> A Escola Pais é uma app **comunitária e não oficial**. Não tem ligação à Edubox, à Inovar+,
> às câmaras municipais nem aos agrupamentos de escolas. Usa **as suas próprias credenciais**
> para ver **os seus próprios dados**. Se tiver dúvidas sobre a sua conta, fale com a escola ou
> com a câmara.

---

## 1. Antes de começar

Vai precisar de:

- um telemóvel Android (versão 8.0 ou mais recente);
- o **nome de utilizador e a palavra-passe** do portal da câmara (SIGA) e/ou do portal da escola
  (Inovar Consulta). São os mesmos que usa no computador ou no browser;
- o **endereço do agrupamento** no Inovar (ver secção 4.2).

Não precisa de criar nenhuma conta nova na Escola Pais.

---

## 2. Instalar a app (ficheiro APK)

A app não está (para já) na Google Play. Instala-se a partir de um ficheiro chamado **APK**,
publicado na página de *Releases* do projeto:

1. No telemóvel, abra o navegador e vá a **github.com/PJFonseca/escola-pais/releases**.
2. Toque no ficheiro **.apk** da versão mais recente (por exemplo `escola-pais-1.0.0.apk`).
3. Quando o download acabar, toque na notificação ou abra o ficheiro a partir da pasta **Transferências**.

### Permitir instalar fontes desconhecidas

O Android pede uma autorização especial para instalar apps fora da Play Store:

1. Quando aparecer *"Instalar apps desconhecidas"* ou *"Por motivos de segurança…"*, toque em **Definições**.
2. Ative **Permitir desta fonte** (ou **Permitir instalação de apps desconhecidas**) para o navegador
   ou o gestor de ficheiros que usou.
3. Volte atrás e toque em **Instalar**.

Depois de instalar, pode desativar de novo esta autorização, se quiser.

> Os caminhos das Definições mudam um pouco consoante a marca do telemóvel (Samsung, Xiaomi, etc.).
> Se não encontrar, procure "instalar apps desconhecidas" na barra de pesquisa das Definições.

### Atualizações da app

Depois de instalada, a app **procura versões novas sozinha** (sempre que a abre e uma vez por dia
em segundo plano, com um aviso no canal «Atualizações»). Quando existe uma, aparece o aviso
**«Nova versão disponível»** com as novidades:

1. Toque em **Atualizar** (ou em **Mais tarde**).
2. Na primeira atualização, o Android pede para permitir que a **Escola Pais** instale apps
   (**instalar apps desconhecidas**). Ative **Permitir desta fonte** e volte à app. Só é preciso fazê-lo uma vez.
3. Toque em **Instalar** quando o Android pedir confirmação. Os seus dados e contas mantêm-se.

Para verificar à mão: **Definições → Sobre → Procurar atualizações** (mostra também a versão instalada).
A app só aceita ficheiros publicados no repositório oficial e confirma a sua integridade (SHA-256)
antes de os entregar ao Android, que recusa qualquer atualização assinada por outra chave.

---

## 3. Primeira utilização

1. Abra a **Escola Pais**.
2. No ecrã de boas-vindas, pode:
   - **Adicionar conta** — recomendado, para ver os dados reais; ou
   - **Ver primeiro com dados fictícios** (modo demonstração) — mostra dados de exemplo, sem tocar nos seus dados.
3. Se lhe for perguntado se quer **avisos**, toque em **Ativar avisos** ou em **Agora não**.
   Pode mudar isto mais tarde em **Definições > Avisos**.

---

## 4. Adicionar as contas

Pode adicionar a conta da câmara, a da escola, ou as duas. A app funciona com **o que houver**.

Vá a **Definições > Contas > Adicionar outra conta** e escolha a plataforma.

### 4.1 Conta da câmara (SIGA)

Usada para refeições, ementas, saldo, faturas e notificações da câmara.

1. Escolha **SIGA (câmara municipal)**.
2. Escreva o **endereço do portal** da câmara, tal como aparece no site da câmara (ou no portal que usa no computador).
3. Escreva o **utilizador** e a **palavra-passe**.
4. Toque em **Entrar**.

### 4.2 Conta da escola (Inovar Consulta)

Usada para horário, faltas, sumários, avaliações, avisos e mensagens.

1. Escolha **Inovar Consulta**.
2. Escreva o **endereço do agrupamento**. Normalmente tem a forma `nome-do-agrupamento.inovarmais.com`.
   - Não sabe qual é? Veja o endereço no site que usa no computador para o Inovar, ou pergunte na
     **secretaria** da escola.
3. Escreva o **utilizador** e a **palavra-passe**.
4. Toque em **Entrar**.

### 4.3 Confirmar os educandos

Depois de entrar, a app mostra os **educandos** (os seus filhos ou netos) que encontrou.
Confirme se é cada um deles. Se o mesmo educando aparecer na câmara e na escola, a app tenta
juntá-los automaticamente; confirme se estiver certo.

Se alguém aparecer por confirmar, veja **Definições > Educandos e associação**.

### 4.4 Configurar o telemóvel do outro encarregado

Se a mãe e o pai (ou outro encarregado) quiserem os dois a app, não é preciso escrever as
palavras-passe outra vez. Com os dois telemóveis lado a lado:

1. No **telemóvel novo**, instale a app e, nas boas-vindas, toque em **Receber de outro encarregado**
   (se a app já estiver configurada: **Definições > Receber de outro encarregado**). Aparece um código QR
   e um **código de 4 algarismos**.
2. No **telemóvel que já tem a app**, vá a **Definições > Partilhar com outro encarregado** e confirme
   com o PIN, padrão ou impressão digital.
3. Escolha o que partilhar (por omissão, todas as contas e os educandos, com os nomes e cores que deu).
4. Toque em **Ler o código do outro telemóvel** e aponte para o QR do telemóvel novo (a app pede
   acesso à câmara só para isto).
5. Confirme que os **4 algarismos** são iguais nos dois telemóveis e toque em **É igual**. Se forem
   diferentes, toque em **É diferente** e recomece: nada foi partilhado.
6. Aparece um segundo código QR. No telemóvel novo, toque em **Ler o código do outro telemóvel**,
   aponte para ele, confira o resumo e toque em **Configurar este telemóvel**.

O telemóvel novo entra em cada conta para confirmar que funciona. Se alguma falhar (por exemplo, o
portal pedir uma verificação), adicione-a à mão em **Definições > Adicionar outra conta**.

Bom saber:

- Tudo passa só pelos códigos no ecrã, cifrado, sem internet nem servidores.
- Os códigos valem 5 minutos e só uma vez; os ecrãs de partilha não deixam tirar capturas.
- Quem recebe fica com **acesso total** às contas (é a mesma palavra-passe). Partilhe só com o outro
  encarregado. Se a câmara ou a escola derem credenciais próprias a cada um, é preferível usá-las.

---

## 5. Usar a app

A parte de baixo do ecrã tem cinco separadores:

| Separador | O que mostra |
|---|---|
| **Hoje** | Resumo de cada educando: horário do dia, almoço marcado, ementa, faltas, sumários e avisos. |
| **Refeições** | Calendário do mês, com os dias de almoço marcados, preços e prazos. |
| **Escola** | Horário do ano letivo (semana ou mês; ao fim de semana abre na semana seguinte), faltas, sumários, avaliações (intercalares e de fim de período, por período, mais recentes primeiro; o resumo do ano fica por baixo), comportamento. O separador **Acessos** mostra, por dia, as entradas e saídas da escola («Entrou 08:12», «Saiu 13:20») e o saldo do cartão de refeições, usando só o login do Inovar; se a escola não tiver este sistema, a app diz que não está disponível. Em Definições > Avisos pode ligar «Avisar quando (nome) entra/sai» e «Avisar saldo do cartão baixo» (desligados por omissão; a verificação corre no mínimo de 15 em 15 minutos, por isso o aviso pode chegar com atraso). O separador **Eventos** junta tudo o que não é aula: testes (vários tempos seguidos do mesmo teste aparecem como um só), atividades e as datas importantes da escola, por semana e com «Hoje», «Amanhã», «Daqui a 3 dias»; os anteriores ficam recolhidos no fim. Tocar num evento abre esse dia no horário, e o número no ícone diz quantos há nos próximos 7 dias. Os separadores têm só ícones: prima longamente um ícone para ver o nome. |
| **Finanças** | Saldo, faturas e formas de pagamento (referência Multibanco). |
| **Mensagens** | Avisos da escola e notificações da câmara, numa só lista. |

- Para ver dados novos, **puxe o ecrã para baixo**. A app também atualiza sozinha, poucas vezes por dia,
  quando há ligação à internet.
- Se aparecer **"atualizado há …"**, a app está a mostrar os últimos dados que conseguiu obter. Isto
  acontece, por exemplo, quando o portal está em baixo ou sem internet.
- Na app **pode marcar e desmarcar almoços** (ver abaixo). Justificar faltas continua a fazer-se no
  portal da escola.

### Marcar e desmarcar almoços (beta)

1. No separador **Refeições**, toque no dia no calendário.
2. Na folha que abre aparece o estado do almoço, o prato, o preço e até quando pode alterar
   (por exemplo, "Pode desmarcar até às 10:00 de segunda, 7 de dezembro").
3. Toque em **Desmarcar almoço** ou **Marcar almoço**. Se houver mais de um prato, escolha primeiro o prato.
4. Se a marcação estiver **fora de prazo e tiver multa**, a app mostra o valor da multa **antes** de confirmar.
5. Confirme no diálogo ("Desmarcar o almoço de segunda, 7 de dezembro?"). A app envia o pedido para a
   câmara e volta a ler o calendário: só diz que ficou feito quando a câmara o confirma.

Bom saber:

- Na primeira vez, a app explica que a alteração vai para o **sistema da câmara** e pode ter custos.
- Se já passou a hora-limite, o dia já foi faturado ou o almoço está marcado noutra escola, a app
  diz porquê e não deixa alterar.
- A app **nunca** marca nem desmarca sozinha: os avisos e o widget só mostram informação. O aviso
  "pode desmarcar até às 10:00" abre diretamente o dia certo.
- Se algo parecer errado, confirme no portal da câmara. Pode desligar esta opção em
  **Definições > Marcar refeições (beta)**.

---

## 6. Notificações (avisos)

A app pode avisá-lo de:

- almoço marcado (com lembrete antes da hora-limite para desmarcar);
- testes do dia seguinte;
- novas faltas;
- avaliações intercalares ou de fim de período que acabam de sair (ao tocar abre Escola > Avaliações; também aparece um cartão "Novas avaliações" no Hoje durante cerca de 7 dias);
- faturas a vencer ou em atraso;
- novas mensagens da escola e da câmara (ao tocar abre a mensagem; na primeira vez que a app lê, as antigas não geram avisos);
- novas referências Multibanco. Se a referência foi emitida hoje, o aviso lembra que normalmente só é possível pagar a partir de amanhã; na manhã seguinte a app avisa que já pode pagar (se ainda estiver por pagar) e volta a lembrar dois dias antes do prazo.

Para escolher o que quer receber, vá a **Definições > Avisos**.

- A app **não avisa entre as 21:00 e as 07:30**, exceto o lembrete do almoço e problemas com a conta.
- Se não aparecerem avisos, verifique se a app tem permissão: **Definições > Avisos > Permitir avisos**
  (ou **Abrir definições do Android**).
- Quando há avisos de vários educandos, a notificação indica o nome do educando.

### Testes no calendário do telemóvel

- Em **Escola > Horário**, toque numa aula com teste e escolha **Adicionar ao calendário**: abre o editor do seu calendário e é você que confirma (não precisa de permissões).
- Em **Definições > Calendário do telemóvel** pode ligar a sincronização automática. A app pede permissão de calendário, mostra os calendários onde é possível escrever e deixa-o **escolher um** ou **criar o calendário «Escola Pais»** (nunca cria sem lhe perguntar).
- Se já tiver no dia um evento equivalente (por exemplo «Teste de Matemática»), a app não cria outro nem lhe mexe. A app só altera e apaga os eventos que ela própria criou; ao desligar, apaga só esses (e pergunta se quer apagar também o calendário «Escola Pais», se foi a app a criá-lo).

---

## 7. Widget no ecrã inicial

1. Carregue numa zona vazia do ecrã inicial e escolha **Widgets**.
2. Procure **Escola Pais** e arraste o widget **2x2** para o ecrã.

O widget mostra o almoço de hoje (marcado ou não, e até quando se pode desmarcar) e o próximo teste, sem usar a internet. Se aparecer **"Desatualizado"**,
abra a app para atualizar os dados.

---

## 8. Se aparecer uma verificação (captcha)

Por vezes, o portal pede para confirmar que é uma pessoa (por exemplo, marcar uma caixa ou
resolver um desenho). A app **não consegue fazer isto por si**, por razões de segurança.

O que fazer:

1. Toque em **Confirmar no portal**. A app abre a página do portal.
2. **Entre uma vez no site oficial**, com o seu utilizador e palavra-passe, e confirme que é uma pessoa.
3. Volte à app e puxe o ecrã para baixo para atualizar.

Se a página não abrir, abra o portal no navegador do telemóvel, entre uma vez e depois volte à app.

A app **não guarda** nem reenvia nenhuma verificação. Por isso, se a conta ficar bloqueada, só
volta a funcionar depois de entrar no site oficial.

---

## 9. Palavra-passe alterada ou conta bloqueada

Se a app disser **"Entre de novo no portal"** ou aparecer uma notificação "Entre de novo":

1. Veja se a palavra-passe mudou no portal (câmara ou escola).
2. Em **Definições > Contas**, escolha a conta e volte a entrar com a palavra-passe atual.

Se a mensagem for **"Falta um passo no site"**, abra o site oficial, conclua o passo indicado
e depois abra a app.

---

## 10. Remover contas e apagar dados

- **Remover uma conta:** vá a **Definições > Contas**, escolha a conta e toque em **Remover**.
  Os dados dessa plataforma deixam de aparecer na app.
- **Apagar tudo:** vá a **Definições > Privacidade > Apagar todos os dados** e confirme. A app apaga as contas, as
  credenciais guardadas no telemóvel, a cache e os avisos.
- **Desinstalar:** também remove tudo o que a app guardou no telemóvel.

As contas nos portais da câmara e da escola **não são alteradas** por apagar a app. Continuam
a existir como sempre.

Para mais detalhes sobre os dados, veja o ficheiro [PRIVACY.md](../PRIVACY.md).

---

## 11. Privacidade em resumo

- A app **não tem servidor**. Fala diretamente com o portal da câmara e com o do Inovar, como o browser.
- As suas credenciais ficam **no telemóvel**, guardadas no armazenamento seguro do Android.
- **Não há analytics, publicidade nem rastreio.**
- O código é aberto (GPL-3.0), por isso qualquer pessoa pode verificar o que a app faz.

---

## 12. Perguntas frequentes

**A app gasta dados do telemóvel?**
Pouco. Só atualiza poucas vezes por dia, e só quando há ligação. Os dados ficam em cache.

**Posso usar a app no telemóvel de outra pessoa, por exemplo de um familiar?**
Sim, pode configurar a app no telemóvel de um familiar (por exemplo, de um avô ou avó), desde que use
as credenciais do encarregado e a pessoa esteja de acordo. Os avisos e os dados ficam nesse telemóvel.

**Vi um dado errado ou a app não encontrou a escola. O que faço?**
Confirme que o endereço do agrupamento e a palavra-passe estão certos. Se continuar, reporte o problema
em **Definições > Ajuda > Reportar um problema**, sem enviar nomes, números de identificação ou
outros dados pessoais.

**Se eu marcar ou desmarcar uma refeição na app, ela muda no portal?**
Sim. A app altera a marcação no sistema da câmara, como o portal oficial, e confirma o resultado
relendo o calendário. Esta função ainda é *beta*: na dúvida, confirme no portal. Justificar faltas
ainda não está disponível na app.

**A app vê as minhas outras contas ou os meus outros dados?**
Não. A app só lê os dados dos educandos que tem associados às contas que adicionou.

**É uma app oficial?**
Não. É um projeto comunitário, feito por pessoas e com ajuda de ferramentas de IA. Não está
ligado à Edubox, à Inovar+, às câmaras nem aos agrupamentos.

**Os meus dados podem ficar bloqueados se usar a app?**
A app tenta não sobrecarregar os portais: tenta entrar de novo só quando faz sentido, e não repete
sozinha quando a palavra-passe está errada ou há uma verificação pendente, para não bloquear a conta.

**Posso usar só uma das contas?**
Sim. A app funciona só com a câmara, só com a escola, ou com as duas.

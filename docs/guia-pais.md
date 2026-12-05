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

---

## 5. Usar a app

A parte de baixo do ecrã tem cinco separadores:

| Separador | O que mostra |
|---|---|
| **Hoje** | Resumo de cada educando: horário do dia, almoço marcado, ementa, faltas, sumários e avisos. |
| **Refeições** | Calendário do mês, com os dias de almoço marcados, preços e prazos. |
| **Escola** | Horário da semana, faltas, sumários, avaliações, comportamento e datas. |
| **Finanças** | Saldo, faturas e formas de pagamento (referência Multibanco). |
| **Mensagens** | Avisos da escola e notificações da câmara, numa só lista. |

- Para ver dados novos, **puxe o ecrã para baixo**. A app também atualiza sozinha, poucas vezes por dia,
  quando há ligação à internet.
- Se aparecer **"atualizado há …"**, a app está a mostrar os últimos dados que conseguiu obter. Isto
  acontece, por exemplo, quando o portal está em baixo ou sem internet.
- Na app **não é possível** marcar nem desmarcar refeições, nem justificar faltas. Essas ações continuam
  a fazer-se no portal da câmara ou da escola.

---

## 6. Notificações (avisos)

A app pode avisá-lo de:

- almoço marcado (com lembrete antes da hora-limite para desmarcar);
- testes do dia seguinte;
- novas faltas;
- faturas a vencer ou em atraso;
- novas mensagens da escola e da câmara.

Para escolher o que quer receber, vá a **Definições > Avisos**.

- A app **não avisa entre as 21:00 e as 07:30**, exceto o lembrete do almoço e problemas com a conta.
- Se não aparecerem avisos, verifique se a app tem permissão: **Definições > Avisos > Permitir avisos**
  (ou **Abrir definições do Android**).
- Quando há avisos de vários educandos, a notificação indica o nome do educando.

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
Não. Nesta versão a app só mostra os dados. Marcar e desmarcar refeições e justificar faltas
ainda não estão disponíveis; fazem-se no portal da câmara ou da escola.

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

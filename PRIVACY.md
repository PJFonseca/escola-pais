# Política de privacidade — Escola Pais

Última atualização: dezembro de 2026.

A Escola Pais é uma app Android de código aberto (GPL-3.0), feita por voluntários, para
encarregados de educação. Não é oficial e não tem ligação à Edubox, à Inovar+, às câmaras
municipais nem aos agrupamentos de escolas.

## 1. Quem gere os dados

Não existe servidor da Escola Pais. Os dados não são enviados para o projeto nem para
qualquer pessoa ligada a ele. Tudo fica no seu telemóvel.

## 2. Que dados a app usa

- **Credenciais** (utilizador e palavra-passe) das contas do SIGA (câmara) e do Inovar Consulta
  (agrupamento). Ficam guardadas no telemóvel, cifradas com a chave de segurança do Android (Android Keystore).
- **Dados escolares e de refeições** que as plataformas mostram: horário, faltas, sumários,
  avaliações, avisos, refeições, ementas, saldo e faturas. Ficam numa cache no telemóvel,
  para a app funcionar sem ligação e abrir mais depressa.
- **Entradas e saídas da escola e saldo do cartão**: a app lê do backend do Inovar/SIGE (com o mesmo login do Inovar, sem número de cartão nem PIN) as horas a que o educando entrou e saiu da escola e o saldo do cartão de refeições. Ficam só no telemóvel (cache e registo de avisos vistos), nunca em servidores do projeto.
- **Lista de educandos** e a sua associação entre plataformas.
- **Preferências** de avisos e de aspeto, e o registo dos avisos já vistos, para não repetir notificações.

## 3. Para onde vão os dados

A app liga-se **diretamente** do seu telemóvel aos portais que escolheu:

- o portal SIGA da sua câmara municipal;
- o portal Inovar Consulta do seu agrupamento;
- o serviço «schoolapp» do Inovar e o servidor SIGE da escola (entradas/saídas e saldo do cartão), com o mesmo login do Inovar.

Os pedidos são os mesmos que faria no navegador, com as suas credenciais. A app identifica-se
com um cabeçalho `User-Agent` próprio (`escola-pais/<versão> (+https://github.com/PJFonseca/escola-pais)`).

**Nada mais sai do telemóvel.** Não há envio para servidores do projeto, serviços de terceiros,
publicidade, redes sociais ou ferramentas de estatística.

## 4. O que a app não faz

- Não tem **analytics** nem relatórios de falhas automáticos (não há bibliotecas deste tipo no código) e não usa identificadores de publicidade.
- Não tem **publicidade** nem rastreio entre apps.
- Não guarda dados num servidor nem sincroniza com a nuvem.
- Não contorna verificações de segurança (como o captcha) dos portais. Quando um portal pede
  uma verificação, a app abre a página oficial e é você que a faz.
- Não altera dados nos portais sem lhe pedir. A única alteração possível é marcar ou desmarcar
  almoços (opção "Marcar refeições (beta)"), sempre com confirmação explícita sua; vai diretamente do
  telemóvel para o sistema da câmara, como no portal oficial. Justificar faltas não está disponível.

## 5. Permissões do Android

- **Internet**: para falar com os portais.
- **Notificações**: para avisos, que pode desligar em Definições > Avisos.
- **Calendário** (opcional, só se ligar «Sincronizar testes com o calendário»): para criar os testes no
  calendário que escolher. A app lê os eventos desse calendário apenas para não criar duplicados e só
  altera ou apaga os eventos que ela própria criou.
- **Instalar atualizações**: para instalar novas versões da app descarregadas do GitHub, sempre com a sua confirmação.
- **Câmara** (opcional, só em «Partilhar com outro encarregado» / «Receber de outro encarregado»): para ler
  o código QR do outro telemóvel. A permissão é pedida só quando abre o leitor; a imagem não é gravada nem
  enviada. A partir do Android 13 a app devolve a permissão ao fechar.

A app não pede acesso a contactos, localização, microfone nem ficheiros. As atualizações
em segundo plano usam apenas as tarefas agendadas do próprio Android, sem permissões extra.

### Partilhar com outro encarregado

Em Definições > Contas > **Partilhar com outro encarregado** pode configurar o telemóvel do outro
encarregado de educação sem escrever palavras-passe:

- tudo passa por **dois códigos QR** mostrados no ecrã, de um telemóvel para o outro, **sem internet e sem
  servidores**; o conteúdo vai **cifrado** (só o telemóvel que mostrou o primeiro código o consegue abrir);
- antes de partilhar, o telemóvel pede o seu PIN, padrão ou impressão digital, e os dois telemóveis mostram
  o mesmo **código de 4 algarismos**, que deve confirmar;
- o código expira em 5 minutos, só pode ser usado uma vez e o ecrã não permite capturas;
- vão as contas que escolher (utilizador e palavra-passe) e, se quiser, os educandos (nomes que lhes deu,
  cores e associação entre plataformas). Nada fica guardado a não ser, no outro telemóvel, o mesmo que ficaria
  se as contas fossem adicionadas à mão.

**Atenção:** quem recebe fica com acesso total a essas contas, porque usa a mesma palavra-passe. Partilhe só
com o outro encarregado de educação. Se a câmara ou a escola derem credenciais próprias a cada encarregado,
é preferível cada um usar as suas.

## 6. Como apagar os dados

- **Remover uma conta**: Definições > Contas > escolher a conta > **Remover**. Apaga a palavra-passe
  e os dados guardados dessa conta. Os dados no portal não são afetados.
- **Apagar todos os dados**: Definições > Privacidade > **Apagar todos os dados** e confirmar.
  Apaga contas, palavras-passe, preferências, cache, avisos e dados do widget.
- **Desinstalar a app**: remove tudo o que a app guardou no telemóvel.

Os dados que existem nos portais do SIGA e do Inovar não são apagados pela app. Para os alterar
ou apagar, contacte a câmara ou a escola.

## 7. Segurança

- As credenciais ficam no armazenamento seguro do Android.
- O código é público e pode ser verificado por qualquer pessoa.
- A app não guarda o conteúdo de verificações de segurança nem reenvia credenciais.

Nota: a cache e as preferências são guardadas em ficheiros JSON no espaço privado da app. Só a app
os consegue ler, mas o telemóvel desbloqueado ou com acesso root pode ver esses ficheiros. Está
prevista a cifragem completa destes ficheiros.

## 8. Menores

A app é usada por encarregados de educação para dados dos seus educandos. Não recolhe dados de
forma consciente de ninguém além do próprio utilizador.

## 9. Alterações a esta política

Se a app passar a recolher algum dado novo, esta política será atualizada no repositório antes da
publicação da versão correspondente.

## 10. Contacto

Dúvidas ou problemas: abra uma issue em **github.com/PJFonseca/escola-pais**. Não envie
credenciais, nomes de educandos, números de identificação nem outros dados pessoais.

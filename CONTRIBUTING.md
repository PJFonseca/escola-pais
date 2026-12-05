# Contribuir para o escola-pais

Obrigado por quereres ajudar! Algumas regras importantes, porque lidamos com **dados de menores**.

## 🔒 Regra n.º 1: nunca partilhar dados pessoais

- **Nunca** coloques credenciais, tokens, cookies, ficheiros HAR, NIF, nomes, moradas, ids de
  utilizador reais ou respostas completas das APIs em issues, pull requests ou commits.
- Ao documentar uma API, usa **valores fictícios** (`IdUser: 1234567`, `"Nome": "Aluno Exemplo"`).
- As ferramentas em `tools/` mostram só a estrutura das respostas por omissão — usa-as assim.
- Credenciais ficam **fora do repositório** (ex.: `~/.config/escola-pais/`). O `.gitignore` bloqueia
  `*.cred` e `*.har`, mas confirma sempre antes de fazer commit.

## 🧭 Regra n.º 2: só leitura, salvo combinado

- Ao explorar uma plataforma, faz apenas pedidos de **consulta**.
- Funcionalidades de escrita (marcar refeições, submeter candidaturas, pagamentos) são desenvolvidas
  com cuidado, testadas primeiro de forma reversível, e exigem sempre confirmação do utilizador na app.
- Não tentes contornar reCAPTCHA, limites de pedidos ou outros mecanismos de segurança.

## 🛠️ Como contribuir

1. Abre uma issue a descrever o que queres fazer (bug, funcionalidade, novo concelho/agrupamento).
2. Faz fork, cria um branch (`feat/...`, `fix/...`, `docs/...`).
3. Commits pequenos e claros, em português ou inglês.
4. Abre um pull request a referir a issue.

## 🗺️ Documentar um concelho / agrupamento novo

Abre uma issue com o template *"O meu concelho / agrupamento"* e indica:

- plataforma (SIGA, Inovar, outra) e o **endereço** usado (ex.: `node2.siga.edubox.pt`, `<agr>.inovarmais.com`);
- menus disponíveis para o encarregado;
- se a app/ferramenta funcionou, e o erro (sem dados pessoais) se não funcionou.

## Código de conduta

Sê simpático e paciente. Muitos contribuidores são pais e mães a fazer isto no tempo livre.

## Uso de IA

Este projeto foi iniciado com a ajuda de IA (Claude Code). Contribuições feitas com ajuda de IA são
bem-vindas, desde que revistas por quem as submete e identificadas no commit (ex.: `Co-Authored-By:`).

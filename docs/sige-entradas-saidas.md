# Entradas/saídas e saldo do cartão (SIGE) — contexto e decisões

*Atualizado: 7 de dezembro de 2026*

> **Referência técnica:** endpoints, autenticação, `comsige` e metodologia de captura estão em
> [`sige-sistema-referencia.md`](sige-sistema-referencia.md). Este documento guarda apenas o contexto, a questão
> das chaves e as opções de decisão. O backlog está em [`sige-funcionalidades-todo.md`](sige-funcionalidades-todo.md).

Destina-se aos pais, à associação de pais, à escola e, se for o caso, à Inovar/edubox.

---

## 1. Resumo

- A **escola autorizou** (através da associação de pais) que a app leia as entradas/saídas e o saldo do cartão.
- A análise ao tráfego da **app oficial** (telemóvel de teste, com autorização, a ler os dados do próprio
  educando) mostrou que a informação vem de **três sistemas distintos**:
  - **Unicard** — cartão **NORMAL**: **saldo do cartão, extrato, entradas/saídas** e PDF de documentos.
  - **SIGA/edubox** — **Refeições**: conta de refeições, faturas e referências de pagamento da câmara.
  - **Inovar Consulta** (`schoolapp`) — login do encarregado de educação, alunos, e restante informação escolar.
- O bloqueio (403) que a Escola Pais sofria **não** era do Cloudflare nem de "impressão digital" TLS. Era um
  **erro de correspondência da escola** no diretório `comsige` (prefixo em vez de rótulo de host exato). Ver
  a secção 3 da referência.
- No SIGA, o campo `Parameters` das chamadas WS é **JSON em texto simples** (não cifrado); o único campo opaco
  é o `Token`, que é a sessão (`AuthToken`) obtida no login. Não há cifra de cliente para reproduzir.

---

## 2. Como a app oficial obtém os dados (resumo)

| Dado | Sistema | Autenticação |
|---|---|---|
| Login, lista de alunos | Inovar `schoolapp` | `POST schoolapp/token` com `{login, password}` (sem `apikey`) → `acessToken` (só schoolapp); `alunos/V2` devolve por aluno `idAlunoSige` e `tokenSige` |
| Saldo do cartão NORMAL, extrato, entradas/saídas | **Unicard** | `Authorization: Bearer <tokenSige>` (por aluno, de `alunos/V2`; sem login Unicard separado) |
| Refeições, faturas, referências da câmara, carteira | **SIGA** (`node2.siga.edubox.pt`) | sessão SIGA (`AuthToken`) |

A Escola Pais já faz login no SIGA (`SigaConnector`, `/api/Login` + `AutoLogin`) com a sua `X-API-Key` pública, e o
`node2` aceita essa sessão. Para o Unicard basta o `tokenSige` que o `alunos/V2` devolve por aluno (sem `apikey` nem login separado).
Detalhe completo em [`sige-sistema-referencia.md`](sige-sistema-referencia.md).

---

## 3. Estado da app Escola Pais

| Funcionalidade | Estado |
|---|---|
| Horário, faltas, sumários, avaliações | Funciona |
| Sessão SIGA (refeições, faturas, referências) | Funciona |
| Saldo, extrato e entradas/saídas do cartão NORMAL (Unicard) | Em implementação (ver ToDo) |
| Carregar cartão | Fora de âmbito: só referência/URL (secção 5 da referência) |

---

## 4. Sobre chaves estáticas

A app oficial traz embutidas chaves de API fixas (por exemplo `apikey` no Inovar e `x-api-key` no caminho de SSO do
SIGA). Para as funcionalidades acima a Escola Pais **não precisa** de nenhuma chave nova: usa o login do próprio
utilizador (`schoolapp/token`) e a sua `X-API-Key` pública do SIGA. Fica a reflexão de fundo, válida para qualquer
chave que venha a ser embutida:

- **Uma chave embutida num cliente distribuído NÃO pode ser mantida secreta.** Qualquer pessoa com um telemóvel e
  ferramentas comuns a extrai. Cifrá-la ou ofuscá-la é só "segurança por obscuridade".
- Pôr a chave num **servidor nosso** obrigaria a Escola Pais a ter servidor (contra o princípio de "os dados
  ficam só no telemóvel") e agravaria a questão de responsabilidade.
- Reutilizar a chave privada de outro fornecedor numa **app pública open-source** expõe o projeto e a associação a
  problemas legais e ao risco de revogação sem aviso.

Por isso, qualquer decisão sobre chaves é de **modelo e de risco**, não de engenharia.

---

## 5. Opções

### Opção A — Chave/API oficial da edubox/Inovar (a única verdadeiramente limpa)

Pedir à **edubox/Inovar** uma chave de API própria para a Escola Pais (e, idealmente, uma API para encarregados de
educação com autenticação do próprio utilizador). Não depende de engenharia reversa e serve todas as escolas.
Depende do fornecedor e pode demorar.

### Opção B — Via técnica, com qualquer chave fora do repositório público

Caso venha a ser necessária uma chave que não deva estar no repositório:

1. **"Traz a tua própria chave" (BYOK):** a app não traz chave; quem quiser a funcionalidade fornece a sua.
2. **Chave cifrada no APK:** só cosmético; derrotável (secção 4).
3. **Compilação privada:** funcionalidade ativa apenas em *builds* privados.

### Opção C — A escola/edubox corrigir o portal web

O botão "SIGE" do Inovar Consulta encaminha para `aeescultorfs.unicard.pt/portalunicard?token=…` e dá **erro 500**.
Se a escola/edubox corrigir o SSO, os pais veem os dados no browser mesmo sem a app.

---

## 6. Próximos passos

Ver [`sige-funcionalidades-todo.md`](sige-funcionalidades-todo.md). Em resumo: implementar o cliente Unicard
(saldo, extrato, entradas/saídas) com match exato da escola no `comsige`, integrar no separador "Entradas e saídas",
e, opcionalmente, pedir à edubox/Inovar uma API oficial (minuta abaixo).

---

## 7. Minuta de pedido à edubox/Inovar

> **Assunto:** Pedido de acesso autorizado (Unicard/SIGA) para a app "Escola Pais"
>
> Exmos. Senhores,
>
> A associação de pais do Agrupamento de Escolas [nome], com autorização da direção, apoia a app **Escola Pais**,
> aplicação open-source e gratuita para encarregados de educação (https://github.com/PJFonseca/escola-pais),
> sem servidor próprio (os dados ficam apenas no telemóvel do encarregado de educação).
>
> O agrupamento autorizou a app a mostrar aos encarregados de educação as entradas/saídas e o saldo do cartão
> dos seus educandos. Verificámos que esses dados são servidos pelas plataformas **Unicard** (cartão, extrato e
> acessos) e **SIGA/edubox** (refeições e faturas), mediante a autenticação do utilizador.
>
> Para o fazermos de forma legítima, pedimos uma das seguintes soluções:
> 1. uma **chave de API própria** para a Escola Pais, reconhecida pelas plataformas; ou
> 2. uma **API oficial para encarregados de educação**, com autenticação do próprio utilizador.
>
> Estamos disponíveis para cumprir os requisitos técnicos e de proteção de dados que entenderem necessários.
>
> Com os melhores cumprimentos,
> [nome], [associação de pais / agrupamento], [contacto]

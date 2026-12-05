# Arquitetura do escola-pais

Documento de referência para quem programa (pessoas ou agentes de IA). Curto de propósito:
**lê a secção do teu papel e a dos contratos; não precisas de ler o resto do repositório.**

## 1. Módulos

```
escola-pais/
├── core-model/            Kotlin/JVM puro. Modelo, erros, interfaces de conector, SchoolRepository, matching.
├── connectors/siga/       Kotlin/JVM. SigaConnector (OkHttp + kotlinx-serialization). Ver docs/siga-api.md
├── connectors/inovar/     Kotlin/JVM. InovarConnector (OkHttp + kotlinx-serialization). Ver docs/inovar-api.md
├── app/                   Android (Compose M3, Navigation, ViewModel, WorkManager, Glance, DataStore, security-crypto)
├── gradle/libs.versions.toml   catálogo de versões (TODAS as dependências já lá estão)
└── docs/                  siga-api.md, inovar-api.md, produto.md, design.md, arquitetura.md
```

Dependências: `app → connectors:* → core-model`. `core-model` não conhece Android nem OkHttp.
Os conectores não se conhecem entre si. A UI só fala com `SchoolRepository`.

Pacotes: `pt.escolapais.core.{model,connector,result,matching,repository,serialization}`,
`pt.escolapais.connectors.siga`, `pt.escolapais.connectors.inovar`, `pt.escolapais.app.*`.

## 2. Quem toca em quê (trabalho em paralelo)

| Papel | Pode editar | Não edita |
|---|---|---|
| **Programador SIGA** | `connectors/siga/**` (código, testes, fixtures em `src/test/resources/siga/`) | tudo o resto |
| **Programador Inovar** | `connectors/inovar/**` (idem, fixtures em `src/test/resources/inovar/`) | tudo o resto |
| **Programador App** | `app/**` | `core-model`, conectores, build raiz |
| **Tech Lead / Gestor** | `core-model/**`, `settings.gradle.kts`, `build.gradle.kts`, `gradle/**`, `gradle.properties`, `docs/arquitetura.md` | — |

- **Ninguém além do Tech Lead/Gestor edita** `settings.gradle.kts`, `gradle/libs.versions.toml`, o `build.gradle.kts`
  raiz ou `core-model`. Precisas de mudar um contrato? Pede-o (descreve a alteração e porquê) — não contornes
  com cópias de tipos no teu módulo.
- Os `build.gradle.kts` dos módulos pertencem ao dono do módulo, mas só podem usar entradas que já existem no catálogo.
- Commits/push: só o Gestor, no fim.
- O construtor público de `SigaConnector`/`InovarConnector` é contrato com a app (ver §3.5): não o mudes sem avisar.

## 3. Contratos (`core-model`)

### 3.1 Resultados e erros — `pt.escolapais.core.result`
- `ConnectorResult<T>` = `Success(value)` | `Failure(error)`; helpers `map`, `flatMap`, `onSuccess`, `onFailure`,
  `getOrNull`, `errorOrNull`, `getOrElse`.
- `ConnectorError` (sealed): `AuthFailed`, `CaptchaRequired(webLoginUrl)`, `NotAvailableAtSchool(feature)`,
  `Network(httpCode, cause)`, `SessionExpired`, `ActionRequiredOnWebsite(url)`, `Unexpected(message, cause)`.
  A UI decide pelo **tipo**, nunca pelo texto. `message` nunca leva credenciais/tokens/dados pessoais.
- `connectorCatching { }`: converte `ConnectorException(error)` → esse erro, `IOException` → `Network`,
  resto → `Unexpected`; relança `CancellationException`. Usa-o à volta de cada operação de conector.
- `Feature`: funcionalidades que uma escola pode desligar (para `NotAvailableAtSchool`).

### 3.2 Modelo — `pt.escolapais.core.model`
Todos os tipos levam `source: Source` (`SIGA` | `INOVAR`). Datas: `LocalDate`/`Instant`; fuso `SCHOOL_ZONE`
(Europe/Lisbon). Dinheiro: `Money` (cêntimos; `Money.ofEuros("1,46")`, `format()` → "1,46 €").

| Tipo | Notas |
|---|---|
| `PlatformStudent` | educando visto por UMA conta: `source`, `accountKey`, `externalId`, nome, escola, turma, foto, `attributes` (opacos, só o conector os lê; chaves em `PlatformStudent.Keys`). `key` = `"SOURCE\|accountKey\|externalId"` |
| `Student` | educando na app: `id` (UUID local), `displayName`, `links: List<PlatformStudent>` |
| `AgendaEvent` | `kind` (`LESSON`, `TEST`, ...), `start/end: Instant`, disciplina, professor, `absence: LessonAbsence?` (falta na aula) |
| `Meal` / `MealStatus` / `MealLockReason` | dia, marcada (`BOOKED`/`NOT_BOOKED`/`UNAVAILABLE`), prato, preço, `locked`+motivo, `bookingDeadline`, `canChange(now)` |
| `MenuDocument` | ementa (PDF/URL) com `period: DateRange`, `current` |
| `AbsenceSummary` / `AbsenceRecord` | totais por disciplina / histórico |
| `Evaluation` (+`Grade`), `BehaviorRecord` | avaliações por período, comportamento |
| `ImportantDate` | datas da escola |
| `Message` / `MessageKind` | `NOTIFICATION` (SIGA), `NOTICE` (aviso Inovar), mensagens; `sentAt`, `read` |
| `Balance`, `Invoice`, `PaymentReference`, `InvoiceStatus` | finanças SIGA |

### 3.3 Conectores — `pt.escolapais.core.connector`
- `SchoolConnector`: `source`, `login(Credentials): ConnectorResult<LoginInfo>`, `students()`, `logout()`, `isLoggedIn`.
  **Uma instância = uma conta.** Regras (KDoc de `SchoolConnector`): nunca lançar exceções; User-Agent
  `ConnectorEnvironment.userAgent` em todos os pedidos; 1 re-login automático em sessão expirada; reCAPTCHA →
  `CaptchaRequired` (nunca contornar); só leitura (exceto `MealBookingProvider`); dispatcher IO interno.
- Capacidades (sub-interfaces; cada conector implementa só as que tem):
  - SIGA: `MealsProvider.meals(student, YearMonth)`, `MenusProvider.menus`, `MessagesProvider.messages/unreadCount`,
    `FinanceProvider.balance/invoices`.
  - Inovar: `AgendaProvider.currentWeek` (+`week(date)` opcional), `AbsencesProvider.absenceSummary/absenceHistory`,
    `EvaluationsProvider.evaluations/behavior`, `SchoolInfoProvider.importantDates/notices`, `MessagesProvider`.
  - `SchoolConnector.capabilities: Set<Capability>` deriva das interfaces.
- Escrita: só `MealBookingProvider.setMeal(student, date, booked, plateId, acceptFine)` (SIGA, `Capability.MEAL_BOOKING`,
  issue #7). Regras: um único POST por pedido (nunca repetido automaticamente, nem após 401/5xx); antes do POST relê o
  mês do servidor e aplica as regras da webapp (`SigaMealBooking`, funções puras); depois do POST relê e só devolve
  sucesso se o servidor mostrar o estado pedido; recusas/não-confirmações = `ConnectorError.Rejected(userMessage)`.
  Só a UI escreve (com confirmação); `CachingSchoolRepository.cacheOnlyView()` (lembretes/widget) recusa escrever.
  Justificar faltas: não implementado.
- `ConnectorEnvironment(appVersion, clock)`: User-Agent `escola-pais/<versão> (+https://github.com/PJFonseca/escola-pais)`
  e relógio injetável.

### 3.4 Repositório — `pt.escolapais.core.repository`
- `SchoolRepository` (o que a UI consome):
  - `students: StateFlow<List<Student>>`, `pendingLinks: StateFlow<List<PendingLink>>`
  - contas: `addAccount(connector, credentials)`, `removeAccount(accountKey)`, `accounts()`, `refreshStudents()`
  - associação: `confirmLink(candidateKey, studentId)`, `createStudent(candidateKey)`, `unlink`, `rename`
  - `capabilities(studentId)` → que separadores mostrar
  - dados (todos por `studentId`, em paralelo por todas as ligações): `meals(id, YearMonth)`, `menus`,
    `agendaWeek(id, date?)`, `absenceSummary`, `absenceHistory`, `evaluations`, `behavior`, `importantDates`,
    `messages(id, since?)` (junta mensagens + avisos), `balance`, `invoices`.
- `Aggregate<T>(items, failures: Map<Source, ConnectorError>)`: dados parciais são normais.
  `visibleFailures` exclui `NotAvailableAtSchool`; `notAvailableAnywhere` → esconder a secção.
- `DefaultSchoolRepository(store: StudentStore)`: implementação de referência (sem cache de dados).
  `StudentStore` = persistência dos educandos (app: DataStore; testes: `InMemoryStudentStore`).

### 3.5 Associação entre plataformas — `pt.escolapais.core.matching.StudentMatcher`
Nome normalizado (sem acentos/maiúsculas, tokens) + escola → `score` 0..1 → `MatchConfidence` HIGH/MEDIUM/LOW.
**Nunca liga automaticamente**: `reconcile` devolve `PendingLink`s com sugestões e a app pergunta
"É a mesma pessoa que Ana?". Uma conta nunca tem o mesmo educando duas vezes.

### 3.6 Construtores dos conectores (contrato com a app)
```kotlin
SigaConnector(env: ConnectorEnvironment, centralUrl: HttpUrl = "https://siga.edubox.pt/", client: OkHttpClient = ..., nodeUrlOverride: HttpUrl? = null)
InovarConnector(env: ConnectorEnvironment, baseUrl: HttpUrl, client: OkHttpClient = ...)
InovarConnector.baseUrlFor("agr-exemplo") // → https://agr-exemplo.inovarmais.com/consulta/api/
```
A app cria-os só em `AppContainer` e passa o `OkHttpClient` partilhado.

## 4. Regras duras
- **Sem pedidos de rede reais** a `siga.edubox.pt`, `*.siga.edubox.pt` ou `*.inovarmais.com` em código de teste ou
  durante o desenvolvimento. Testes = `MockWebServer` + fixtures JSON **fictícias** ("Ana Exemplo", ids inventados).
  Nunca nomes reais, NIF, emails ou ids reais em código, fixtures, logs ou commits.
- Sem servidor próprio, sem analytics. Credenciais só no Android Keystore (security-crypto). `allowBackup=false`.
- Sem logging de corpos HTTP (dados de menores). `toString()` de tipos com dados sensíveis é mascarado.
- Só leitura, exceto marcar/desmarcar almoços por ação confirmada do encarregado (issue #7).

## 5. Convenções
- Kotlin, identificadores em inglês; KDoc e textos de UI em **português de Portugal** ("ecrã", "palavra-passe",
  "encarregado de educação").
- JVM 17 em todos os módulos. Testes JUnit4 + `kotlin.test` + `kotlinx-coroutines-test` (`runTest`).
- Parsing: DTOs `@Serializable` **internos** ao conector (`internal`), com `Json { ignoreUnknownKeys = true }`;
  mapear para o modelo de `core-model` numa função pura testável. Nunca expor DTOs.
- Fixtures: `src/test/resources/<siga|inovar>/<endpoint>.json`, lidas com `javaClass.getResource(...)`.
- Erros HTTP: 401/403 por configuração → `NotAvailableAtSchool`; 401 de sessão → re-login → `SessionExpired`;
  5xx/IO → `Network`; JSON inesperado → `Unexpected`.

## 6. Build
```bash
export JAVA_HOME=$HOME/Android/jdk/jdk-21.0.12+8   # JDK 21 (o Gradle 8.11.1 não corre em Java 25)
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew --console=plain --offline :connectors:siga:test       # programador SIGA
./gradlew --console=plain --offline :connectors:inovar:test     # programador Inovar
./gradlew --console=plain --offline :app:assembleDebug           # programador App
./gradlew --console=plain --offline :core-model:test             # Tech Lead
```
Todas as dependências do catálogo já estão em cache: `--offline` funciona. Sem `--offline` só se faltar algo.

## 7. Economia de tokens (para quem trabalha com agentes de IA)
O modelo deve gastar esforço à medida da tarefa, não ler o projeto inteiro a cada passo.

- **Lê só o teu bloco**: este documento (§2, §3 e a secção do teu papel) + o doc da tua API
  (`siga-api.md` **ou** `inovar-api.md`, não os dois). A app lê `produto.md`/`design.md` só para ecrãs.
- **Procura antes de abrir**: `grep -n`/`ls` para encontrar a assinatura; abre só as linhas de que precisas.
  Os contratos estão resumidos acima — não precisas de abrir `core-model` para os usar.
- **Não releias** ficheiros que acabaste de escrever, nem a mesma documentação duas vezes.
- **Builds focados**: corre só a task do teu módulo (§6), com `-q`, e filtra a saída (`| tail -30`).
  Build completo só uma vez, no fim. Nunca `clean` sem motivo.
- **Esforço consoante a tarefa**:
  - mecânico (fixtures, DTOs, strings, renomear) → respostas curtas, sem planos longos, sem explorar;
  - parsing/mapeamento de um endpoint → um endpoint de cada vez: fixture → DTO → mapper → teste;
  - desenho de contratos, sessões/re-login, concorrência → aí sim, pensar com calma.
- **Relatórios curtos**: o que mudou, ficheiros, comando de teste e resultado, problemas em aberto. Sem recapitular código.
- Dúvida de contrato? Pergunta ao Tech Lead em vez de explorar o repositório à procura da resposta.

## 8. Integração na app (camadas e persistência)
```
UI (ViewModels) -> CachingSchoolRepository -> DefaultSchoolRepository -> conectores (SIGA, Inovar)
                        |  cache JSON (filesDir/cache)        |  educandos: filesDir/students.json
                   AccountSessions (re-login) <- PrefsCredentialVault (EncryptedSharedPreferences + Keystore)
```
- `AppContainer` é o único sítio que cria conectores e liga as camadas; `EscolaPaisApp.onCreate` chama `container.start()`
  (canais de notificação, WorkManager periódico). O restauro das sessões **não** corre no arranque: `AppContainer.ensureRestored()`
  (idempotente, no scope da app) é chamado em `MainActivity.onStart`. Os lembretes e o widget usam `SyncRunner.run(refresh=false)`,
  que só lê `AccountSessions.loadLocal()` (sem rede nem logins); o `SyncWorker` continua a esperar pelo `awaitRestored`.
- **Cache** (`data/CachingSchoolRepository`): dados com menos de 20 min vêm da cache; "puxar para atualizar" chama
  `invalidateCache()` e vai à rede. Falha de uma plataforma = dados dela em cache + falha visível (a UI mostra "atualizado há X").
- **Sessões** (`session/AccountSessions`): ao primeiro uso na sessão do processo (`ensureRestored`) faz login com as credenciais do cofre. Falha transitória
  (rede ou 5xx) fica registada no instante da falha e `currentToken()` (Inovar) / `recoverSession()` (SIGA) tenta de novo
  uma vez passados 60 s. `restore()` só marca como restaurado quando termina, por isso um cancelamento a meio não bloqueia a próxima tentativa. `AuthFailed`, `CaptchaRequired` e `ActionRequiredOnWebsite` **bloqueiam** a conta (gravado no cofre):
  nunca se repete sozinho, até o utilizador entrar de novo (evita bloquear a conta por tentativas). A UI vê estes
  problemas como falha dessa plataforma nos dados (captcha -> WebView / "entre uma vez no site oficial").
- **Avisos** (`notify/`): `SyncWorker` (6 h, com rede) atualiza a cache, decide avisos (`NotificationPlanner`, puro e testado:
  linha de base sem avisar do histórico, sem duplicados, silêncio 21:00-07:30 exceto lembrete do almoço) e escreve os dados
  do widget. `ReminderWorker` dispara à hora-limite menos a antecedência, só com a cache. Definições > Avisos.
- **Cache de secções não disponíveis na escola** (`NotAvailableAtSchool`): `CacheEntry.notAvailable` guarda as fontes desativadas
  (formato `SIGA:MEALS,...`); a resposta vinda da cache devolve-as em `Aggregate.failures`. O ficheiro (`millis;complete;notAvailable`) lê o formato antigo.
- **Escrita em cache**: `FileDataCache.put` usa `File.createTempFile`, por isso escritas concorrentes não se misturam.
- **Widget** (`widget/`, Glance 2x2): lê `filesDir/widget/snapshot.json`, nunca faz rede; mostra "Desatualizado" após 36 h.
- **Modo demonstração**: Boas-vindas ou Definições; usa `FakeSchoolRepository` sem tocar nos dados reais (`DemoMode`).
- Alteração ao `core-model`: `DefaultSchoolRepository.removeAccount` remove também contas não ligadas (sem sessão).

## 9. Partilhar com outro encarregado (resumo do protocolo, v1)

Resumo; a fonte de verdade é `app/.../share/ShareCrypto.kt` (testes em `ShareTest`). Sem rede, sem servidor, só ecrã + câmara.

- **QR1 (recetor)**: `ep1:` + base64url(versão 1 | chave pública X25519 efémera 32 B | sessão 16 B aleatórios | expira, epoch s, 8 B).
  O par de chaves vive só no `ReceiveShareViewModel` (`ReceiverSession`); prazo 5 min.
- **Código de verificação**: 4 algarismos de SHA-256(rótulo | chave pública do recetor | sessão), mostrado nos dois telemóveis.
  O emissor só cifra e mostra o QR2 depois de o encarregado confirmar que é igual.
- **QR2 (emissor)**: `ep2:` + base64url(versão | chave pública efémera do emissor | IV 12 B | AES-256-GCM).
  Chave = HKDF-SHA256(X25519(emissor, recetor), salt = sessão, info = `escola-pais share v1`);
  AAD = `ep2:` | versão | ambas as chaves públicas | sessão. X25519/HKDF do Tink (`subtle`), AES-GCM do JCA.
- **Conteúdo** (`SharePayload`, JSON com nomes curtos): sessão, data, contas `{fonte, agrupamento, utilizador, palavra-passe}`,
  educandos `{nome, cor, ligações [{fonte, externalId}]}`. Cabe num QR versão ≤ 25 / ECC M (2 contas + 3 educandos ≈ 730 carateres).
- **Recetor**: recusa QR alterado, para outra chave/sessão (sessão comparada em tempo constante), fora de prazo, ou repetido
  (a sessão é consumida e a chave privada apagada no primeiro sucesso).
- **Importação** (`ShareImporter`): pelo caminho normal — `repository.addAccount` (login real) + `vault.save` + reconciliação;
  conta já existente (mesma fonte + utilizador [+ agrupamento]) é atualizada; depois aplica nomes, cores e junções/separações
  casando por `source + externalId`.
- **Segurança da UI**: `FLAG_SECURE` nos dois ecrãs; emissor pede autenticação do dispositivo (BiometricPrompt com credencial,
  ou KeyguardManager < Android 11); nada em `rememberSaveable`, disco ou logs; câmara via ZXing (`zxing-android-embedded`), sem ML Kit.

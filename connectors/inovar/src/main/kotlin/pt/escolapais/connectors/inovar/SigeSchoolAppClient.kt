package pt.escolapais.connectors.inovar

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.CipherSuite
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.TlsVersion
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.model.AccessKind
import pt.escolapais.core.model.CardAccount
import pt.escolapais.core.model.CardStatementEntry
import pt.escolapais.core.model.CardStatementLine
import pt.escolapais.core.model.InvoiceDocument
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.SCHOOL_ZONE
import pt.escolapais.core.model.SchoolAccessEvent
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorException
import pt.escolapais.core.result.Feature
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import kotlin.math.roundToLong

/**
 * Cliente do backend "schoolapp" do Inovar + Unicard (cartão NORMAL: saldo, extrato, entradas/saídas). Backend DIFERENTE da
 * API Consulta usada por [InovarConnector]; só precisa do login+password do Inovar (docs/sige-entradas-saidas.md, "RESOLVIDO").
 *
 * Fluxo capturado do app oficial:
 * 1. `GET {identity}api/schoolapp/escolas/comsige` (público) → escola EXATA pelo rótulo do host (ver [matchSchool]).
 * 2. `POST {uriInovarAlunos}api/schoolapp/token` `{login, password}` (sem apikey) → `{acessToken, refreshToken, expiresAt}`.
 * 3. `POST {uriInovarAlunos}api/schoolapp/alunos/V2/` com `Authorization: Bearer <acessToken>` → alunos: `idAlunoSige`
 *    (= `utilizadorID` do Unicard), `tokenSige` (JWT do Unicard), `refreshTokenSige`, `urlSige`, `validadeCartao`.
 * 4. Unicard `{urlSige ou uriUnicard}magic/...` com `Authorization: Bearer <tokenSige>` do aluno (NÃO o `acessToken`, que só
 *    serve para o schoolapp). Não há login separado do Unicard: em 401 repete-se token → alunos/V2 e tenta-se uma vez de novo.
 * Chamadas bloqueantes: o conector chama-as dentro do seu `io {}`. O parsing é tolerante e nunca lança por formato
 * (formato desconhecido = lista vazia).
 */
internal class SigeSchoolAppClient(
    private val env: ConnectorEnvironment,
    private val client: OkHttpClient,
    private val identityUrl: HttpUrl = DEFAULT_IDENTITY_URL.toHttpUrl(),
    private val fallbackSchoolAppUrl: HttpUrl = DEFAULT_SCHOOLAPP_URL.toHttpUrl(),
    /** Primeiro rótulo do host Consulta do agrupamento (ex.: `aeescultorfs`), para escolher a escola em `comsige` (match EXATO). */
    private val schoolHint: String,
) {
    private class Reply(val code: Int, val body: String, val bytes: ByteArray = ByteArray(0))

    /**
     * Dados Unicard de um educando de `alunos/V2`: [url] = `urlSige` (senão o `uriUnicard` da escola), [userId] = `idAlunoSige`,
     * [token] = `tokenSige` (JWT que vai em `Authorization: Bearer` nas chamadas Unicard), [cardValidity] = `validadeCartao`.
     */
    internal data class Sige(
        val name: String, val url: String, val userId: String, val token: String, val refreshToken: String?,
        val cardValidity: String? = null,
    )

    internal class SchoolUrls(val schoolApp: HttpUrl, val unicard: String?)

    private val lock = Any()
    @Volatile private var urls: SchoolUrls? = null
    @Volatile private var sessions: List<Sige>? = null

    // ---------------------------------------------------------------- API

    fun access(student: PlatformStudent, creds: Credentials): List<SchoolAccessEvent> = logged("acessos") { accessImpl(student, creds) }

    fun accounts(student: PlatformStudent, creds: Credentials): List<CardAccount> = logged("contas") { accountsImpl(student, creds) }

    /** Extrato do cartão NORMAL, [page] 1-based; [linesPerPage] por omissão [STATEMENT_PAGE_SIZE]. */
    fun statement(student: PlatformStudent, creds: Credentials, page: Int, linesPerPage: Int = STATEMENT_PAGE_SIZE): List<CardStatementEntry> =
        logged("extrato") {
            val tipo = normalAccountType(sigeGet(student, creds, Feature.CARD_STATEMENT, "contas") { s -> "magic/Utilizador/GetContasByUtilizadorID".toSigeUrl(s) })
            val json = sigeGet(student, creds, Feature.CARD_STATEMENT) { s ->
                "magic/Movimentos/ByUtilizadorID".toSigeUrl(
                    s, "tipoconta" to (tipo?.toString() ?: ""), "linesPerPage" to linesPerPage.toString(), "page" to page.toString(),
                )
            }
            parseStatement(json)
        }

    fun statementDetails(student: PlatformStudent, creds: Credentials, documentId: Int): List<CardStatementLine> = logged("detalhes") {
        parseStatementLines(sigeGet(student, creds, Feature.CARD_STATEMENT, "detalhes") { s ->
            "magic/Movimentos/DetalhesByMovimento".toSigeBase(s, "documentoID" to documentId.toString())
        })
    }

    /** PDF da fatura (`DocumentoToPDF`): devolve os bytes em base64. */
    fun statementDocument(student: PlatformStudent, creds: Credentials, documentId: Int): InvoiceDocument = logged("pdf") {
        val reply = sigeCall(student, creds, Feature.CARD_STATEMENT, "pdf") { s ->
            "magic/Movimentos/DocumentoToPDF".toSigeBase(s, "documentoId" to documentId.toString())
        }
        pdfOf(reply.bytes, documentId)
    }

    private inline fun <T> logged(step: String, block: () -> T): T = try { block() } catch (e: Exception) {
        SigeShapeLog.log("step=$step exception=${e.javaClass.simpleName}" + ((e as? ConnectorException)?.error?.javaClass?.simpleName?.let { " error=$it" } ?: ""))
        throw e
    }

    private fun accessImpl(student: PlatformStudent, creds: Credentials): List<SchoolAccessEvent> {
        val json = sigeGet(student, creds, Feature.SCHOOL_ACCESS) { s ->
            "magic/Acessos/ByUtilizadorID".toSigeUrl(s, "linesPerPage" to "100", "page" to "1")
        }
        return parseAccessEvents(json)
    }

    private fun accountsImpl(student: PlatformStudent, creds: Credentials): List<CardAccount> {
        var validity: String? = null
        val json = sigeGet(student, creds, Feature.CARD_BALANCE) { s ->
            validity = s.cardValidity
            "magic/Utilizador/GetContasByUtilizadorID".toSigeUrl(s)
        }
        return parseAccounts(json, parseValidity(validity))
    }

    // ---------------------------------------------------------------- fluxo

    /** `{uriUnicard}magic/...?utilizadorID=<id>&extra`. */
    private fun String.toSigeUrl(s: Sige, vararg extra: Pair<String, String>): HttpUrl {
        val b = baseUrl(s).addEncodedPathSegments(this).addQueryParameter("utilizadorID", s.userId)
        extra.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build()
    }

    /** Como [toSigeUrl] mas sem `utilizadorID` (as chamadas por documento só levam o id do documento). */
    private fun String.toSigeBase(s: Sige, vararg extra: Pair<String, String>): HttpUrl {
        val b = baseUrl(s).addEncodedPathSegments(this)
        extra.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build()
    }

    private fun baseUrl(s: Sige): HttpUrl.Builder =
        (s.url.ensureSlash().toHttpUrlOrNull() ?: throw ConnectorException(ConnectorError.Unexpected("SIGE: URL inválido"))).newBuilder()

    private fun sigeGet(student: PlatformStudent, creds: Credentials, feature: Feature, step: String = stepOf(feature), url: (Sige) -> HttpUrl): JsonElement =
        parseTolerant(sigeCall(student, creds, feature, step, url).body)

    /** GET Unicard (Bearer = `tokenSige` do aluno) com re-login único em 401 (token → alunos/V2 → `tokenSige` novo); devolve só respostas 2xx (as outras viram [ConnectorException]). */
    private fun sigeCall(student: PlatformStudent, creds: Credentials, feature: Feature, step: String = stepOf(feature), url: (Sige) -> HttpUrl): Reply {
        var s = resolve(student, creds, feature, force = false)
        var reply = send(sigeRequest(url(s), s.token), step)
        if (reply.code == 401) {
            s = resolve(student, creds, feature, force = true)
            reply = send(sigeRequest(url(s), s.token), step)
        }
        return when {
            reply.code in 200..299 -> reply
            // 401 mesmo com um tokenSige acabado de obter: o login Inovar passou (token/alunos 200), por isso NÃO é
            // palavra-passe errada; evita o falso aviso "palavra-passe alterada" ([ConnectorError.SessionExpired]).
            reply.code == 401 -> throw ConnectorException(ConnectorError.Unexpected("Unicard: HTTP 401 mesmo após renovar o token"))
            reply.code == 403 -> throw ConnectorException(ConnectorError.NotAvailableAtSchool(feature))
            reply.code == 408 || reply.code == 429 || reply.code >= 500 ->
                throw ConnectorException(ConnectorError.Network("SIGE: HTTP ${reply.code}", httpCode = reply.code))
            else -> throw ConnectorException(ConnectorError.Unexpected("SIGE: HTTP ${reply.code}"))
        }
    }

    private fun resolve(student: PlatformStudent, creds: Credentials, feature: Feature, force: Boolean): Sige {
        val list = synchronized(lock) {
            if (force) sessions = null
            sessions ?: loadSessions(creds, feature).also { sessions = it }
        }
        val mine = pickStudent(list, student.fullName)
        if (mine == null || mine.token.isBlank() || mine.url.isBlank()) {
            throw ConnectorException(ConnectorError.NotAvailableAtSchool(feature))
        }
        return mine
    }

    /** Passos 2-3: token do schoolapp e alunos (com o `idAlunoSige` do Unicard). Falha de autenticação = indisponível. */
    private fun loadSessions(creds: Credentials, feature: Feature): List<Sige> {
        val u = schoolUrls()
        val unicard = u.unicard ?: throw ConnectorException(ConnectorError.NotAvailableAtSchool(feature))
        val auth = send(
            plain(u.schoolApp.newBuilder().addEncodedPathSegments("api/schoolapp/token").build())
                .post(tokenBody(creds.username, creds.password)).build(),
            "token",
        )
        if (auth.code == 401 || auth.code == 403) throw ConnectorException(ConnectorError.NotAvailableAtSchool(feature))
        if (auth.code !in 200..299) throw ConnectorException(failureFor(auth.code))
        val tokenJson = parseTolerant(auth.body)
        // O `acessToken` só serve para o schoolapp (alunos/V2); o Unicard usa o `tokenSige` de cada aluno.
        val token = extractToken(tokenJson) ?: throw ConnectorException(ConnectorError.NotAvailableAtSchool(feature))

        // TODO(confirmar): o corpo do alunos/V2 não ficou documentado; o Bearer identifica o encarregado, por isso vai `[]`.
        val alunos = send(
            plain(u.schoolApp.newBuilder().addEncodedPathSegments("api/schoolapp/alunos/V2/").build())
                .header("Authorization", "Bearer $token").post("[]".toRequestBody(JSON)).build(),
            "alunosV2",
        )
        if (alunos.code == 401 || alunos.code == 403) throw ConnectorException(ConnectorError.NotAvailableAtSchool(feature))
        if (alunos.code !in 200..299) throw ConnectorException(failureFor(alunos.code))
        return parseSigeStudents(parseTolerant(alunos.body), unicard)
    }

    private fun tokenBody(login: String, password: String) =
        JsonObject(mapOf("login" to JsonPrimitive(login), "password" to JsonPrimitive(password))).toString().toRequestBody(JSON)

    /** Passo 1 (público, em cache): escola do agrupamento em `escolas/comsige`; sem correspondência, o URL por omissão. */
    private fun schoolUrls(): SchoolUrls {
        urls?.let { return it }
        val found = runCatching {
            val r = send(
                Request.Builder().url(identityUrl.newBuilder().addEncodedPathSegments("api/schoolapp/escolas/comsige").build())
                    .header("User-Agent", OKHTTP_UA).header("apikey", API_KEY).header("Token", API_KEY).header("Accept", "application/json").get().build(),
                "comsige",
            )
            if (r.code !in 200..299) null else matchSchool(parseTolerant(r.body), schoolHint)
        }.getOrNull()
        return (found ?: SchoolUrls(fallbackSchoolAppUrl, null)).also { urls = it }
    }

    // ---------------------------------------------------------------- HTTP

    /** Pedido ao schoolapp: SÓ Accept/Content-Type (+ User-Agent); sem `apikey`. */
    private fun plain(url: HttpUrl) = Request.Builder().url(url).header("User-Agent", OKHTTP_UA).header("Accept", "application/json")

    private fun stepOf(f: Feature) = when (f) {
        Feature.CARD_BALANCE -> "contas"
        Feature.CARD_STATEMENT -> "extrato"
        else -> "acessos"
    }

    private fun sigeRequest(url: HttpUrl, token: String) = Request.Builder().url(url)
        .header("User-Agent", OKHTTP_UA).header("Accept", "application/json, application/pdf")
        .header("Authorization", "Bearer $token").get().build()

    /** [step] só serve para o diagnóstico estrutural ([SigeShapeLog]); nunca regista valores. */
    private fun send(request: Request, step: String): Reply {
        val reply = try {
            client.newCall(request).execute().use { r ->
                val bytes = r.body?.bytes() ?: ByteArray(0)
                Reply(r.code, if (step == "pdf") "" else String(bytes, Charsets.UTF_8), bytes)
            }
        } catch (e: Exception) {
            SigeShapeLog.log("step=$step status=- exception=${e.javaClass.simpleName}")
            throw e
        }
        SigeShapeLog.log("step=$step status=${reply.code} len=${reply.bytes.size}")
        if (step == "alunosV2" || step == "acessos" || step == "contas" || step == "extrato") {
            SigeShapeLog.log("step=$step shape=" + SigeShapeLog.shape(parseTolerant(reply.body)))
        }
        return reply
    }

    private fun failureFor(code: Int): ConnectorError =
        if (code == 408 || code == 429 || code >= 500) ConnectorError.Network("Inovar: HTTP $code", httpCode = code)
        else ConnectorError.Unexpected("Inovar: HTTP $code")

    companion object {
        const val DEFAULT_IDENTITY_URL = "https://schoolappapi.inovarmais.com/"
        const val DEFAULT_SCHOOLAPP_URL = "https://schoolappapi.inovarmais.com/"
        // Constantes públicas da app oficial (não são dados pessoais).
        private const val API_KEY = "22984ebe-790b-4dd4-97a9-04fbb0e0eac4"
        // User-Agent do Android Dalvik (o que a app oficial usa); o Cloudflare aceita este padrão
        private const val OKHTTP_UA = "Dalvik/2.1.0 (Linux; U; Android 13; Pixel 7 Build/TQ3A.230901.001)"
        /** Linhas por página do extrato. TODO(confirmar): o valor usado pela app oficial não ficou documentado. */
        const val STATEMENT_PAGE_SIZE = 50
        private val JSON = "application/json".toMediaType()

        private fun String.ensureSlash() = if (endsWith("/")) this else "$this/"

        /**
         * Cria um OkHttpClient customizado que imita a app oficial do Inovar.
         * Usa cipher suites e TLS versões que o Cloudflare da Inovar aceita.
         */
        internal fun createOfficialClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                // Configura ConnectionSpec para imitar navegadores modernos
                .connectionSpecs(listOf(
                    ConnectionSpec.MODERN_TLS,
                    ConnectionSpec.CLEARTEXT
                ))
                .followRedirects(true)
                .retryOnConnectionFailure(false)
                .build()
        }

        /** Nunca lança: corpo vazio/inválido = [JsonNull]. Aceita também um JWT "cru" (sem aspas). */
        internal fun parseTolerant(body: String): JsonElement {
            val t = body.trim()
            if (t.isEmpty()) return JsonNull
            return try { Json.parseToJsonElement(t) } catch (e: Exception) { JsonPrimitive(t.trim('"')) }
        }

        private val TOKEN_KEYS = listOf("acessToken", "AcessToken", "AccessToken", "access_token", "accessToken", "Token", "token", "Jwt", "jwt")

        internal fun extractToken(json: JsonElement): String? = when (json) {
            is JsonPrimitive -> json.content.trim().takeIf { it.length > 20 && !it.contains(' ') && !it.startsWith("{") }
            is JsonObject -> json.str(*TOKEN_KEYS.toTypedArray())
                ?: json.values.firstNotNullOfOrNull { (it as? JsonObject)?.str(*TOKEN_KEYS.toTypedArray()) }
            else -> null
        }

        /**
         * Alunos de `alunos/V2`: `nome`, `idAlunoSige` (= `utilizadorID` do Unicard; em falta, `numeroIdentificador`),
         * `tokenSige` (Bearer do Unicard), `refreshTokenSige`, `urlSige` (base do Unicard; em falta, [unicard] do comsige),
         * `validadeCartao`. Alunos sem `tokenSige` ficam com token vazio (= indisponível).
         */
        internal fun parseSigeStudents(json: JsonElement, unicard: String): List<Sige> =
            json.list("Value", "Items", "value", "items", "Alunos", "alunos").mapNotNull { it.obj() }.mapNotNull { o ->
                val name = o.str("nome", "Nome") ?: return@mapNotNull null
                Sige(
                    name = name,
                    url = o.str("urlSige", "UrlSige")?.takeIf { it.toHttpUrlOrNull() != null } ?: unicard,
                    userId = o.str("idAlunoSige", "IDAlunoSige", "IdAlunoSige", "numeroIdentificador", "NumeroIdentificador").orEmpty(),
                    token = o.str("tokenSige", "TokenSige").orEmpty(),
                    refreshToken = o.str("refreshTokenSige", "RefreshTokenSige"),
                    cardValidity = o.str("validadeCartao", "ValidadeCartao"),
                )
            }

        /**
         * Escola de `escolas/comsige` por correspondência EXATA do rótulo do host (primeiro rótulo, sem prefixo/contains):
         * `aeescultorfs` NÃO é `aeescultorfsa`. Campo comparado: o host de `uriInovarAlunos` (ex.: `aeescultorfs.inovarmais.com`);
         * só se nenhuma escola casar por aí tenta o host de `uriUnicard` (ex.: `aeescultorfs.unicard.pt`).
         */
        internal fun matchSchool(json: JsonElement, hint: String): SchoolUrls? {
            val h = hint.trim().lowercase().takeIf { it.isNotEmpty() } ?: return null
            val schools = json.list("Value", "Items", "value", "items").mapNotNull { it.obj() }
            fun label(o: JsonObject, vararg keys: String) =
                o.str(*keys)?.toHttpUrlOrNull()?.host?.substringBefore('.')?.lowercase()
            val school = schools.firstOrNull { label(it, "uriInovarAlunos", "UriInovarAlunos") == h }
                ?: schools.firstOrNull { label(it, "uriUnicard", "UriUnicard") == h }
                ?: return null
            val schoolApp = school.str("uriInovarAlunos", "UriInovarAlunos")?.ensureSlash()?.toHttpUrlOrNull() ?: return null
            return SchoolUrls(schoolApp, school.str("uriUnicard", "UriUnicard"))
        }

        // ------------------------------------------------------------ extrato

        /** `TipoConta` da conta NORMAL (nome "Normal"; senão a primeira com `TipoConta`). `null` se não houver. */
        internal fun normalAccountType(json: JsonElement): Int? {
            val items = json.list(*WRAPPERS, "Contas", "contas").mapNotNull { it.obj() }
            fun tipo(o: JsonObject) = o.int("TipoConta", "tipoConta")
            return items.firstOrNull { normalize(it.str("Nome", "nome").orEmpty()) == "normal" && tipo(it) != null }?.let(::tipo)
                ?: items.firstNotNullOfOrNull(::tipo)
        }

        /**
         * Extrato (`Movimentos/ByUtilizadorID`): `[{ID, Descricao, Operacao, Valor, Saldo, Data, DocumentoID, TemplateName}]`.
         * Nunca lança; linhas sem `Valor` são ignoradas. Mais recentes primeiro. `Data` = data+hora (formato por confirmar).
         */
        internal fun parseStatement(json: JsonElement): List<CardStatementEntry> = runCatching {
            json.list(*WRAPPERS, "Movimentos", "movimentos").mapNotNull { it.obj() }.mapNotNull { o ->
                val amount = euroToCents(o.field("Valor", "valor")) ?: return@mapNotNull null
                CardStatementEntry(
                    source = Source.INOVAR,
                    at = o.str("Data", "data")?.let(::parseStatementDate),
                    description = o.str("Descricao", "descricao", "Description") ?: o.str("Operacao", "operacao") ?: "Movimento",
                    operation = o.str("Operacao", "operacao"),
                    amountCents = amount,
                    balanceCents = euroToCents(o.field("Saldo", "saldo")),
                    documentId = o.int("DocumentoID", "DocumentoId", "documentoID"),
                    externalId = o.str("ID", "Id", "id"),
                )
            }.sortedByDescending { it.at }
        }.getOrDefault(emptyList())

        /** Data+hora; só data = meia-noite local. TODO(confirmar): formato real de `Data`. */
        internal fun parseStatementDate(text: String): Instant? =
            parseDateTime(text) ?: parseDate(text)?.atStartOfDay(SCHOOL_ZONE)?.toInstant()

        /** `Movimentos/DetalhesByMovimento`: `[{Produto, Quant, Valor}]`. Nunca lança. */
        internal fun parseStatementLines(json: JsonElement): List<CardStatementLine> = runCatching {
            json.list(*WRAPPERS, "Detalhes", "detalhes").mapNotNull { it.obj() }.mapNotNull { o ->
                val product = o.str("Produto", "produto", "Descricao") ?: return@mapNotNull null
                CardStatementLine(
                    Source.INOVAR, product,
                    quantity = (o.field("Quant", "quant", "Quantidade") as? JsonPrimitive)?.content?.replace(',', '.')?.toDoubleOrNull(),
                    amountCents = euroToCents(o.field("Valor", "valor")),
                )
            }
        }.getOrDefault(emptyList())

        /**
         * PDF de `DocumentoToPDF`: bytes crus (`%PDF`) ou, por omissão de formato, texto base64 (eventualmente entre aspas).
         * TODO(confirmar): a resposta real é PDF cru; o ramo base64 é só tolerância.
         */
        internal fun pdfOf(bytes: ByteArray, documentId: Int): InvoiceDocument {
            val name = "fatura-$documentId.pdf"
            if (bytes.isEmpty()) throw ConnectorException(ConnectorError.Unexpected("Unicard: PDF vazio"))
            if (bytes.size >= 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "%PDF") {
                return InvoiceDocument(Base64.getEncoder().encodeToString(bytes), name, "application/pdf")
            }
            val text = String(bytes, Charsets.UTF_8).trim().trim('"')
            if (text.length > 100 && runCatching { Base64.getMimeDecoder().decode(text) }.isSuccess) {
                return InvoiceDocument(text, name, "application/pdf")
            }
            throw ConnectorException(ConnectorError.Unexpected("Unicard: resposta não é um PDF"))
        }

        internal fun normalize(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

        internal fun pickStudent(list: List<Sige>, fullName: String): Sige? {
            val withSige = list.filter { it.userId.isNotBlank() }
            val n = normalize(fullName)
            return withSige.firstOrNull { normalize(it.name) == n }
                ?: withSige.firstOrNull { normalize(it.name).let { x -> x.isNotEmpty() && n.isNotEmpty() && (x.contains(n) || n.contains(x)) } }
                ?: withSige.singleOrNull()
        }

        // ------------------------------------------------------------ acessos

        private val WRAPPERS = arrayOf("Value", "value", "Items", "items", "Data", "data", "Result", "result", "Results", "Registos", "registos", "Acessos", "acessos", "Lista", "Rows", "rows")

        /** Nunca lança. Eventos sem data ou sem tipo reconhecível são ignorados. Mais recentes primeiro. */
        internal fun parseAccessEvents(json: JsonElement): List<SchoolAccessEvent> = runCatching {
            json.list(*WRAPPERS).mapNotNull { it.obj() }.mapNotNull(::parseAccessEvent)
                .distinctBy { it.at to it.kind }.sortedByDescending { it.at }
        }.getOrDefault(emptyList())

        private fun parseAccessEvent(o: JsonObject): SchoolAccessEvent? {
            if (o.bool("Autorizado", "autorizado") == false) return null // acesso recusado não é entrada nem saída
            val at = findInstant(o) ?: return null
            val kind = findKind(o) ?: return null
            val place = (o.entries.filter { (k, _) -> normalize(k).contains("local") } + o.entries).firstOrNull { (k, v) ->
                val kk = normalize(k)
                (kk.contains("porta") || kk.contains("local") || kk.contains("ponto") || kk.contains("leitor") || kk.contains("equipamento") || kk.contains("terminal")) &&
                    v is JsonPrimitive && v.isString
            }?.let { (it.value as JsonPrimitive).content.trim().takeIf { t -> t.isNotEmpty() } }
            return SchoolAccessEvent(Source.INOVAR, at, kind, place)
        }

        private val DATE_KEY = Regex("data|hora|date|time|instante|timestamp|momento")

        private fun findInstant(o: JsonObject): Instant? {
            val dateKeys = o.entries.filter { (k, v) -> v is JsonPrimitive && DATE_KEY.containsMatchIn(normalize(k)) }
            // 1) um único campo com data e hora
            for ((_, v) in dateKeys) parseDateTime((v as JsonPrimitive).content)?.let { return it }
            // 2) campos separados (data + hora)
            val d = dateKeys.firstNotNullOfOrNull { (k, v) -> if (normalize(k).contains("data") || normalize(k).contains("date")) parseDateOnly((v as JsonPrimitive).content) else null }
            val t = dateKeys.firstNotNullOfOrNull { (k, v) -> if (normalize(k).contains("hora") || normalize(k).contains("time")) parseTimeOnly((v as JsonPrimitive).content) else null }
            if (d != null && t != null) return LocalDateTime.of(d, t).atZone(SCHOOL_ZONE).toInstant()
            // 3) qualquer valor que pareça data e hora
            for (v in o.values) if (v is JsonPrimitive && v.isString) parseDateTime(v.content)?.let { return it }
            return null
        }

        private val PT_DT = DateTimeFormatter.ofPattern("d/M/uuuu H:mm[:ss]")

        internal fun parseDateTime(text: String): Instant? {
            val t = text.trim()
            if (t.isEmpty()) return null
            Regex("/Date\\((-?\\d+)").find(t)?.let { return Instant.ofEpochMilli(it.groupValues[1].toLong()) }
            runCatching { return OffsetDateTime.parse(t).toInstant() }
            runCatching { return Instant.parse(t) }
            runCatching { return LocalDateTime.parse(t.replace(' ', 'T')).atZone(SCHOOL_ZONE).toInstant() }
            runCatching { return LocalDateTime.parse(t, PT_DT).atZone(SCHOOL_ZONE).toInstant() }
            return null
        }

        private fun parseDateOnly(t: String): LocalDate? = parseDate(t.trim().substringBefore('T').substringBefore(' ').let { if (it.length < 8) t.trim() else it })
        private fun parseTimeOnly(t: String): LocalTime? {
            val m = Regex("(\\d{1,2}):(\\d{2})(?::(\\d{2}))?").find(t) ?: return null
            return runCatching { LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].ifEmpty { "0" }.toInt()) }.getOrNull()
        }

        private val KIND_KEY = Regex("entrada|saida|tipo|movimento|sentido|direc|direction|acao|evento|operacao")

        private fun findKind(o: JsonObject): AccessKind? {
            for ((k, v) in o) {
                if (v !is JsonPrimitive || !KIND_KEY.containsMatchIn(normalize(k))) continue
                val nk = normalize(k)
                if (v.content.equals("true", true) || v.content.equals("false", true)) {
                    val b = v.content.equals("true", true)
                    if (nk.contains("entrada")) return if (b) AccessKind.IN else AccessKind.OUT
                    if (nk.contains("saida")) return if (b) AccessKind.OUT else AccessKind.IN
                    continue
                }
                kindOf(v.content)?.let { return it }
            }
            for (v in o.values) if (v is JsonPrimitive && v.isString) kindOf(v.content, strict = true)?.let { return it }
            return null
        }

        private fun kindOf(raw: String, strict: Boolean = false): AccessKind? {
            val t = normalize(raw)
            if (t.isEmpty()) return null
            return when {
                t.contains("entrada") || t.contains("entrou") -> AccessKind.IN
                t.contains("saida") || t.contains("saiu") -> AccessKind.OUT
                strict -> null
                t == "e" || t == "in" || t == "1" || t == "entry" || t == "entrar" -> AccessKind.IN
                t == "s" || t == "out" || t == "0" || t == "2" || t == "exit" || t == "sair" -> AccessKind.OUT
                else -> null
            }
        }

        // ------------------------------------------------------------ saldo

        /** Nunca lança. Uma conta por item com nome e saldo; saldo em euros ("10,00", 10.0, "10,00 €"). */
        internal fun parseAccounts(json: JsonElement, validUntil: java.time.LocalDate? = null): List<CardAccount> = runCatching {
            val items = json.list(*WRAPPERS, "Contas", "contas").mapNotNull { it.obj() }
                .ifEmpty { listOfNotNull(json.obj()) }
            items.mapNotNull { o ->
                if (o.bool("MostraSaldo", "mostraSaldo") == false) return@mapNotNull null
                val cents = euroToCents(o.field("Saldo", "saldo", "SaldoAtual", "Balance", "balance", "Valor", "valor", "Montante")) ?: return@mapNotNull null
                val name = o.str("Nome", "nome", "Descricao", "descricao", "Designacao", "Conta", "Name", "TipoConta") ?: "Cartão"
                CardAccount(Source.INOVAR, name, cents, validUntil)
            }
        }.getOrDefault(emptyList())

        /**
         * `validadeCartao` -> data. Aceita "2027-07-31", "2027-07-31T00:00:00", "31/07/2027", "31-07-2027" e só mês/ano
         * ("07/2027", "2027-07", "07/27": vale até ao fim desse mês). Nunca lança; vazio/ilegível dá null.
         */
        internal fun parseValidity(raw: String?): java.time.LocalDate? {
            val t = raw?.trim().orEmpty()
            if (t.isEmpty()) return null
            Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})""").find(t)?.let { m ->
                return runCatching { java.time.LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()
            }
            Regex("""^(\d{1,2})[/.-](\d{1,2})[/.-](\d{4})""").find(t)?.let { m ->
                return runCatching { java.time.LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()) }.getOrNull()
            }
            Regex("""^(\d{4})-(\d{1,2})$""").find(t)?.let { m ->
                return runCatching { java.time.YearMonth.of(m.groupValues[1].toInt(), m.groupValues[2].toInt()).atEndOfMonth() }.getOrNull()
            }
            Regex("""^(\d{1,2})[/.-](\d{2}|\d{4})$""").find(t)?.let { m ->
                val y = m.groupValues[2].toInt().let { if (it < 100) 2000 + it else it }
                return runCatching { java.time.YearMonth.of(y, m.groupValues[1].toInt()).atEndOfMonth() }.getOrNull()
            }
            return null
        }

        private fun euroToCents(v: JsonElement?): Long? {
            val s = (v as? JsonPrimitive)?.content?.trim() ?: return null
            var t = s.replace("€", "").replace("EUR", "", ignoreCase = true).replace(" ", "").replace(" ", "")
            if (t.contains(',')) t = t.replace(".", "").replace(',', '.')
            return t.toDoubleOrNull()?.let { (it * 100).roundToLong() }
        }
    }
}

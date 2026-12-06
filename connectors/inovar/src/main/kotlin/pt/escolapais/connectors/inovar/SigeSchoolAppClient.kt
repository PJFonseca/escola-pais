package pt.escolapais.connectors.inovar

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.model.AccessKind
import pt.escolapais.core.model.CardAccount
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
import kotlin.math.roundToLong

/**
 * Cliente do backend "schoolapp" do Inovar + SIGE (entradas/saídas e saldo do cartão). Backend DIFERENTE da API
 * Consulta usada por [InovarConnector]; só precisa do email+password do Inovar (docs/inovar-api.md §8.2).
 * Chamadas bloqueantes: o conector chama-as dentro do seu `io {}`.
 *
 * As respostas de `magic/Acessos` e `GetContas` não estão confirmadas: o parsing é tolerante e nunca lança por formato
 * (formato desconhecido = lista vazia).
 */
internal class SigeSchoolAppClient(
    private val env: ConnectorEnvironment,
    private val client: OkHttpClient,
    private val identityUrl: HttpUrl = DEFAULT_IDENTITY_URL.toHttpUrl(),
    private val fallbackSchoolAppUrl: HttpUrl = DEFAULT_SCHOOLAPP_URL.toHttpUrl(),
    /** Primeiro rótulo do host Consulta do agrupamento (ex.: `aeescultorfs`), para escolher a escola em `comsige`. */
    private val schoolHint: String,
) {
    private class Reply(val code: Int, val body: String)

    /** Dados SIGE de um educando (ponte do Inovar). */
    internal data class Sige(
        val name: String, val url: String, val userId: String, val token: String, val refreshToken: String?,
    )

    private class SchoolUrls(val schoolApp: HttpUrl, val unicard: String?)

    private val lock = Any()
    @Volatile private var urls: SchoolUrls? = null
    @Volatile private var sessions: List<Sige>? = null

    // ---------------------------------------------------------------- API

    fun access(student: PlatformStudent, creds: Credentials): List<SchoolAccessEvent> = logged("acessos") { accessImpl(student, creds) }

    fun accounts(student: PlatformStudent, creds: Credentials): List<CardAccount> = logged("contas") { accountsImpl(student, creds) }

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
        val json = sigeGet(student, creds, Feature.CARD_BALANCE) { s ->
            "magic/Utilizador/GetContasByUtilizadorID".toSigeUrl(s)
        }
        return parseAccounts(json)
    }

    // ---------------------------------------------------------------- fluxo

    private fun String.toSigeUrl(s: Sige, vararg extra: Pair<String, String>): HttpUrl {
        val b = (s.url.ensureSlash().toHttpUrlOrNull() ?: throw ConnectorException(ConnectorError.Unexpected("SIGE: URL inválido")))
            .newBuilder().addEncodedPathSegments(this).addQueryParameter("utilizadorID", s.userId)
        extra.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build()
    }

    private fun sigeGet(student: PlatformStudent, creds: Credentials, feature: Feature, url: (Sige) -> HttpUrl): JsonElement {
        var s = resolve(student, creds, feature, force = false)
        var reply = send(sigeRequest(url(s), s.token), stepOf(feature))
        if (reply.code == 401) {
            s = refresh(student, creds, feature, s)
            reply = send(sigeRequest(url(s), s.token), stepOf(feature))
        }
        return when {
            reply.code in 200..299 -> parseTolerant(reply.body)
            reply.code == 401 -> throw ConnectorException(ConnectorError.SessionExpired())
            reply.code == 403 -> throw ConnectorException(ConnectorError.NotAvailableAtSchool(feature))
            reply.code == 408 || reply.code == 429 || reply.code >= 500 ->
                throw ConnectorException(ConnectorError.Network("SIGE: HTTP ${reply.code}", httpCode = reply.code))
            else -> throw ConnectorException(ConnectorError.Unexpected("SIGE: HTTP ${reply.code}"))
        }
    }

    /** Renova o JWT do SIGE (RefreshJwt); se falhar, repete os passos 2-3 (token novo vindo do Inovar). */
    private fun refresh(student: PlatformStudent, creds: Credentials, feature: Feature, old: Sige): Sige {
        val rt = old.refreshToken
        if (rt != null) {
            val fresh = runCatching {
                val u = old.url.ensureSlash().toHttpUrl().newBuilder()
                    .addEncodedPathSegments("magic/Autenticacao/RefreshJwt").addQueryParameter("refreshToken", rt).build()
                val r = send(sigeRequest(u, old.token), "refresh")
                if (r.code !in 200..299) null else extractToken(parseTolerant(r.body))
            }.getOrNull()
            if (fresh != null) {
                val updated = old.copy(token = fresh)
                synchronized(lock) { sessions = sessions?.map { if (it.name == old.name) updated else it } }
                return updated
            }
        }
        return resolve(student, creds, feature, force = true)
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

    private fun loadSessions(creds: Credentials, feature: Feature): List<Sige> {
        val u = schoolUrls()
        // Passo 2: autenticação no schoolapp (api/schoolapp/token → bearer + nº de processo).
        val auth = send(
            base(u.schoolApp.newBuilder().addEncodedPathSegments("api/schoolapp/token").build())
                .post(buildBody(creds.username, creds.password)).build(),
            "token",
        )
        // O backend do Inovar está protegido por Cloudflare, que recusa (403) clientes que não sejam a app oficial;
        // não há forma legítima de o contornar, por isso a funcionalidade aparece como indisponível nesta escola.
        if (auth.code !in 200..299) throw ConnectorException(ConnectorError.NotAvailableAtSchool(feature))
        val processos = extractProcessos(parseTolerant(auth.body))
        // Passo 3: alunos (ponte SIGE).
        val basic = "Basic " + Base64.getEncoder().encodeToString("${creds.username}:${creds.password}".toByteArray())
        val alunos = send(
            base(u.schoolApp.newBuilder().addEncodedPathSegments("api/schoolapp/alunos/V2/").build())
                .header("Authorization", basic)
                .post(JsonArray(processos.map { JsonPrimitive(it) }).toString().toRequestBody(JSON)).build(),
            "alunosV2",
        )
        if (alunos.code == 401 || alunos.code == 403) throw ConnectorException(ConnectorError.NotAvailableAtSchool(feature))
        if (alunos.code !in 200..299) throw ConnectorException(failureFor(alunos.code))
        return parseSigeStudents(parseTolerant(alunos.body), u.unicard)
    }

    private fun buildBody(login: String, password: String) =
        JsonObject(mapOf("Login" to JsonPrimitive(login), "Password" to JsonPrimitive(password))).toString().toRequestBody(JSON)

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

    private fun matchSchool(json: JsonElement, hint: String): SchoolUrls? {
        val h = hint.lowercase().takeIf { it.isNotBlank() } ?: return null
        val school = json.list("Value", "Items", "value", "items").mapNotNull { it.obj() }.firstOrNull { o ->
            listOf("uriInovarAlunos", "uriUnicard", "uriKids", "uID", "GUID").any { k -> o.str(k, k.replaceFirstChar { it.uppercase() })?.lowercase()?.contains(h) == true } ||
                (o.str("Name", "name")?.let { normalize(it).replace(" ", "").contains(h) } == true)
        } ?: return null
        val schoolApp = school.str("uriInovarAlunos", "UriInovarAlunos")?.ensureSlash()?.toHttpUrlOrNull() ?: return null
        return SchoolUrls(schoolApp, school.str("uriUnicard", "UriUnicard"))
    }

    // ---------------------------------------------------------------- HTTP

    private fun base(url: HttpUrl) = Request.Builder().url(url)
        .header("User-Agent", OKHTTP_UA).header("apikey", API_KEY).header("Token", API_KEY).header("Accept", "application/json")

    private fun stepOf(f: Feature) = if (f == Feature.CARD_BALANCE) "contas" else "acessos"

    private fun sigeRequest(url: HttpUrl, token: String) = Request.Builder().url(url)
        .header("User-Agent", env.userAgent).header("Accept", "application/json")
        .header("Authorization", "Bearer $token").header("Token", SIGE_APP_TOKEN).get().build()

    /** [step] só serve para o diagnóstico estrutural ([SigeShapeLog]); nunca regista valores. */
    private fun send(request: Request, step: String): Reply {
        val reply = try {
            client.newCall(request).execute().use { Reply(it.code, it.body?.string().orEmpty()) }
        } catch (e: Exception) {
            SigeShapeLog.log("step=$step status=- exception=${e.javaClass.simpleName}")
            throw e
        }
        SigeShapeLog.log("step=$step status=${reply.code} len=${reply.body.toByteArray().size}")
        if (step == "alunosV2" || step == "acessos" || step == "contas") {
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
        private const val OKHTTP_UA = "okhttp/4.9.3"
        private const val SIGE_APP_TOKEN = "V1VxS1Bob3cwYnY3d0UwNmUvN0Zvemd1Qy9wbzRpZTVPSyt4dHhtWUJwbz06bWFnaWM6MTcwNjI1MzQz"
        private val JSON = "application/json".toMediaType()

        private fun String.ensureSlash() = if (endsWith("/")) this else "$this/"

        /** Nunca lança: corpo vazio/inválido = [JsonNull]. Aceita também um JWT "cru" (sem aspas). */
        internal fun parseTolerant(body: String): JsonElement {
            val t = body.trim()
            if (t.isEmpty()) return JsonNull
            return try { Json.parseToJsonElement(t) } catch (e: Exception) { JsonPrimitive(t.trim('"')) }
        }

        private val TOKEN_KEYS = listOf("AcessToken", "AccessToken", "access_token", "accessToken", "Token", "token", "Jwt", "jwt")

        internal fun extractToken(json: JsonElement): String? = when (json) {
            is JsonPrimitive -> json.content.trim().takeIf { it.length > 20 && !it.contains(' ') && !it.startsWith("{") }
            is JsonObject -> json.str(*TOKEN_KEYS.toTypedArray())
                ?: json.values.firstNotNullOfOrNull { (it as? JsonObject)?.str(*TOKEN_KEYS.toTypedArray()) }
            else -> null
        }

        /** Números de processo: lista em `NumerosDeIdentificacao` (ou parecido), possivelmente aninhada. */
        internal fun extractProcessos(json: JsonElement): List<String> {
            fun fromValue(v: JsonElement?): List<String> = when (v) {
                is JsonArray -> v.flatMap { e ->
                    when (e) {
                        is JsonPrimitive -> listOf(e.content)
                        is JsonObject -> listOfNotNull(e.str("Processo", "Numero", "NumeroDeIdentificacao", "numero", "Id"))
                        else -> emptyList()
                    }
                }
                is JsonPrimitive -> v.content.split(',', ';').map { it.trim() }
                else -> emptyList()
            }
            val keys = arrayOf("NumerosDeIdentificacao", "numerosDeIdentificacao", "numerosIdentificacao", "Processos", "processos", "NumerosProcesso")
            fun search(o: JsonObject, depth: Int): List<String> {
                fromValue(o.field(*keys)).filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { return it }
                if (depth > 0) o.values.forEach { (it as? JsonObject)?.let { n -> search(n, depth - 1).takeIf { r -> r.isNotEmpty() }?.let { r -> return r } } }
                return emptyList()
            }
            return (json as? JsonObject)?.let { search(it, 2) }.orEmpty().distinct()
        }

        internal fun parseSigeStudents(json: JsonElement, fallbackUnicard: String?): List<Sige> =
            json.list("Value", "Items", "value", "items", "Alunos").mapNotNull { it.obj() }.mapNotNull { o ->
                val name = o.str("Nome", "nome") ?: return@mapNotNull null
                Sige(
                    name = name,
                    url = o.str("UrlSige", "urlSige")?.ifBlank { null } ?: fallbackUnicard.orEmpty(),
                    userId = o.str("IDAlunoSige", "IdAlunoSige", "idAlunoSige").orEmpty(),
                    token = o.str("TokenSige", "tokenSige").orEmpty(),
                    refreshToken = o.str("RefreshTokenSige", "refreshTokenSige"),
                )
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
            val at = findInstant(o) ?: return null
            val kind = findKind(o) ?: return null
            val place = o.entries.firstOrNull { (k, v) ->
                val kk = normalize(k)
                (kk.contains("porta") || kk.contains("local") || kk.contains("leitor") || kk.contains("equipamento") || kk.contains("terminal")) &&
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

        /** Nunca lança. Uma conta por item com nome e saldo; saldo em euros ("4,37", 4.37, "4,37 €"). */
        internal fun parseAccounts(json: JsonElement): List<CardAccount> = runCatching {
            val items = json.list(*WRAPPERS, "Contas", "contas").mapNotNull { it.obj() }
                .ifEmpty { listOfNotNull(json.obj()) }
            items.mapNotNull { o ->
                val cents = euroToCents(o.field("Saldo", "saldo", "SaldoAtual", "Balance", "balance", "Valor", "valor", "Montante")) ?: return@mapNotNull null
                val name = o.str("Nome", "nome", "Descricao", "descricao", "Designacao", "Conta", "Name", "TipoConta") ?: "Cartão"
                CardAccount(Source.INOVAR, name, cents)
            }
        }.getOrDefault(emptyList())

        private fun euroToCents(v: JsonElement?): Long? {
            val s = (v as? JsonPrimitive)?.content?.trim() ?: return null
            var t = s.replace("€", "").replace("EUR", "", ignoreCase = true).replace(" ", "").replace(" ", "")
            if (t.contains(',')) t = t.replace(".", "").replace(',', '.')
            return t.toDoubleOrNull()?.let { (it * 100).roundToLong() }
        }
    }
}

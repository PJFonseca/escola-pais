package pt.escolapais.app

import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import pt.escolapais.app.data.InMemorySettingsStore
import pt.escolapais.app.di.Block
import pt.escolapais.app.di.ConnectorFactory
import pt.escolapais.app.di.CredentialVault
import pt.escolapais.app.di.StoredAccount
import pt.escolapais.app.share.AccountImport
import pt.escolapais.app.share.ReceiverSession
import pt.escolapais.app.share.ShareCrypto
import pt.escolapais.app.share.ShareException
import pt.escolapais.app.share.ShareFailure
import pt.escolapais.app.share.ShareImporter
import pt.escolapais.app.share.SharePayload
import pt.escolapais.app.share.SharePayloadBuilder
import pt.escolapais.app.share.SharePayloadCodec
import pt.escolapais.app.share.ShareSummary
import pt.escolapais.app.share.SharedAccount
import pt.escolapais.app.share.SharedLink
import pt.escolapais.app.share.SharedStudent
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.LoginInfo
import pt.escolapais.core.connector.SchoolConnector
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.repository.DefaultSchoolRepository
import pt.escolapais.core.repository.InMemoryStudentStore
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShareTest {
    private var now = 1_800_000_000L
    private fun session() = ReceiverSession({ now })

    private fun payloadFor(sessionId: ByteArray, accounts: List<SharedAccount> = twoAccounts, students: List<SharedStudent> = threeStudents) =
        SharePayload(sessionId = ShareCrypto.b64(sessionId), createdAtEpochSeconds = now, accounts = accounts, students = students)

    private fun sealFor(s: ReceiverSession, payload: (ByteArray) -> SharePayload = { payloadFor(it) }): String {
        val invite = assertNotNull(ShareCrypto.decodeInvite(s.inviteText))
        return ShareCrypto.seal(invite, SharePayloadCodec.encode(payload(invite.sessionId)))
    }

    // Dados fictícios, com tamanhos realistas.
    private val twoAccounts = listOf(
        SharedAccount(Source.SIGA, null, "encarregado.exemplo@example.com", "Palavra-Passe-Ficticia-2026!"),
        SharedAccount(Source.INOVAR, "agr-exemplo-de-teste.inovarmais.com", "123456789", "OutraPalavraPasse#42"),
    )
    private val threeStudents = listOf(
        SharedStudent("Maria Exemplo", 2, listOf(SharedLink(Source.SIGA, "1234567"), SharedLink(Source.INOVAR, "98765"))),
        SharedStudent("João Teste", 5, listOf(SharedLink(Source.SIGA, "1234568"), SharedLink(Source.INOVAR, "98766"))),
        SharedStudent("Ana Fictícia", 7, listOf(SharedLink(Source.INOVAR, "98767"))),
    )

    // ---------- Codec e cripto ----------

    @Test
    fun `convite ida e volta`() {
        val s = session()
        val inv = assertNotNull(ShareCrypto.decodeInvite(s.inviteText))
        assertEquals(now + ShareCrypto.TTL_SECONDS, inv.expiresAtEpochSeconds)
        assertTrue(s.inviteText.startsWith("ep1:"))
        assertTrue(s.inviteText.length < 100, "QR1 pequeno")
        assertNull(ShareCrypto.decodeInvite("https://example.com"))
        assertNull(ShareCrypto.decodeInvite("ep1:AAAA"))
    }

    @Test
    fun `cifra e decifra o conteúdo`() {
        val s = session()
        val p = s.open(sealFor(s))
        assertEquals(twoAccounts, p.accounts)
        assertEquals(threeStudents, p.students)
        assertEquals(listOf("Maria Exemplo", "João Teste", "Ana Fictícia"), ShareSummary.of(p).studentNames)
    }

    @Test
    fun `código alterado é recusado`() {
        val s = session()
        val qr = sealFor(s)
        val raw = Base64.getUrlDecoder().decode(qr.removePrefix("ep2:"))
        raw[raw.size - 20] = (raw[raw.size - 20].toInt() xor 1).toByte()
        val tampered = "ep2:" + Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
        assertEquals(ShareFailure.DECRYPT_FAILED, assertFailsWith<ShareException> { s.open(tampered) }.failure)
        // A chave pública do emissor também está autenticada.
        val raw2 = Base64.getUrlDecoder().decode(qr.removePrefix("ep2:"))
        raw2[5] = (raw2[5].toInt() xor 1).toByte()
        assertFailsWith<ShareException> { s.open("ep2:" + Base64.getUrlEncoder().withoutPadding().encodeToString(raw2)) }
        // Depois de tentativas falhadas, o código verdadeiro continua a funcionar.
        assertEquals(2, s.open(qr).accounts.size)
    }

    @Test
    fun `código para outro telemóvel é recusado`() {
        val other = session()
        val mine = session()
        assertEquals(ShareFailure.DECRYPT_FAILED, assertFailsWith<ShareException> { mine.open(sealFor(other)) }.failure)
    }

    @Test
    fun `sessão diferente dentro do conteúdo é recusada`() {
        val s = session()
        val qr = sealFor(s) { payloadFor(ByteArray(16) { 7 }) }
        assertEquals(ShareFailure.DECRYPT_FAILED, assertFailsWith<ShareException> { s.open(qr) }.failure)
    }

    @Test
    fun `código expirado é recusado`() {
        val s = session()
        val qr = sealFor(s)
        now += ShareCrypto.TTL_SECONDS + 1
        assertTrue(s.isExpired)
        assertEquals(ShareFailure.EXPIRED, assertFailsWith<ShareException> { s.open(qr) }.failure)
    }

    @Test
    fun `o mesmo código só é aceite uma vez`() {
        val s = session()
        val qr = sealFor(s)
        s.open(qr)
        assertEquals(ShareFailure.ALREADY_USED, assertFailsWith<ShareException> { s.open(qr) }.failure)
    }

    @Test
    fun `outros QR são identificados`() {
        val s = session()
        assertEquals(ShareFailure.NOT_A_SHARE_CODE, assertFailsWith<ShareException> { s.open("https://example.com") }.failure)
        assertEquals(ShareFailure.NOT_A_SHARE_CODE, assertFailsWith<ShareException> { s.open(s.inviteText) }.failure)
    }

    @Test
    fun `código de verificação é igual nos dois telemóveis`() {
        val s = session()
        val inv = assertNotNull(ShareCrypto.decodeInvite(s.inviteText))
        val senderSide = ShareCrypto.verificationCode(inv.receiverPublic, inv.sessionId)
        assertEquals(s.verificationCode, senderSide)
        assertTrue(Regex("\\d{4}").matches(senderSide))
        val codes = (1..30).map { session().verificationCode }.toSet()
        assertTrue(codes.size > 20, "códigos variam entre sessões")
    }

    @Test
    fun `conteúdo cabe num QR legível (2 contas e 3 educandos)`() {
        val s = session()
        val qr = sealFor(s)
        assertTrue(qr.length <= 1200, "QR2 com ${qr.length} carateres")
        val version = Encoder.encode(qr, ErrorCorrectionLevel.M).version.versionNumber
        assertTrue(version <= 25, "versão QR $version")
        println("QR2: ${qr.length} carateres, versão $version")
    }

    @Test
    fun `toString nunca mostra credenciais`() {
        val p = payloadFor(ByteArray(16))
        assertTrue("Palavra-Passe" !in p.toString() && "encarregado" !in p.toString())
        assertTrue("Palavra-Passe" !in twoAccounts.toString())
    }

    // ---------- Emissor: o que vai no QR ----------

    @Test
    fun `só vão as contas escolhidas e os educandos dessas contas`() {
        val siga = StoredAccount("siga:node1", Source.SIGA, null, "u", "p")
        val students = listOf(
            Student("a", "Maria", listOf(ps(Source.SIGA, "siga:node1", "1", "Maria Exemplo"), ps(Source.INOVAR, "inovar:x", "9", "Maria Exemplo"))),
            Student("b", "Rui", listOf(ps(Source.INOVAR, "inovar:x", "8", "Rui Teste"))),
        )
        val p = SharePayloadBuilder.build(listOf(siga), students, { if (it == "a") 3 else null }, true, ByteArray(16), now)
        assertEquals(1, p.accounts.size)
        assertEquals(listOf(SharedStudent("Maria", 3, listOf(SharedLink(Source.SIGA, "1")))), p.students)
        assertTrue(SharePayloadBuilder.build(listOf(siga), students, { null }, false, ByteArray(16), now).students.isEmpty())
    }

    // ---------- Recetor: importação ----------

    private fun ps(source: Source, key: String, id: String, name: String, school: String? = null) =
        PlatformStudent(source, key, id, name, schoolName = school)

    private class FakeConnector(override val source: Source, val key: String, val kids: List<PlatformStudent>, val ok: Boolean = true) : SchoolConnector {
        var lastCredentials: Credentials? = null
        override var isLoggedIn = false
        override suspend fun login(credentials: Credentials): ConnectorResult<LoginInfo> {
            lastCredentials = credentials
            return if (ok) ConnectorResult.success(LoginInfo(key, key).also { isLoggedIn = true })
            else ConnectorResult.failure(ConnectorError.AuthFailed())
        }
        override suspend fun students(): ConnectorResult<List<PlatformStudent>> = ConnectorResult.success(kids)
        override suspend fun logout() { isLoggedIn = false }
    }

    private class MemVault(initial: List<StoredAccount> = emptyList()) : CredentialVault {
        val map = initial.associateBy { it.accountKey }.toMutableMap()
        override suspend fun save(accountKey: String, source: Source, portal: String?, credentials: Credentials) {
            map[accountKey] = StoredAccount(accountKey, source, portal, credentials.username, credentials.password)
        }
        override suspend fun delete(accountKey: String) { map.remove(accountKey) }
        override suspend fun loadAll() = map.values.toList()
        override suspend fun setBlocked(accountKey: String, block: Block?) = Unit
    }

    @Test
    fun `importa contas, junta educandos e aplica nomes e cores`() = runTest {
        // Nomes diferentes entre plataformas: a associação automática não os juntaria.
        val sigaKids = listOf(ps(Source.SIGA, "siga:node1", "1234567", "Maria E."), ps(Source.SIGA, "siga:node1", "1234568", "Joao T."))
        val inovarKids = listOf(
            ps(Source.INOVAR, "inovar:agr", "98765", "Maria Rita Exemplo Silva", "Escola X"),
            ps(Source.INOVAR, "inovar:agr", "98766", "Joao Pedro Teste Costa", "Escola X"),
            ps(Source.INOVAR, "inovar:agr", "98767", "Ana Ficticia", "Escola X"),
        )
        val siga = FakeConnector(Source.SIGA, "siga:node1", sigaKids)
        val inovar = FakeConnector(Source.INOVAR, "inovar:agr", inovarKids)
        val repo = DefaultSchoolRepository(InMemoryStudentStore())
        // Este telemóvel já tinha a conta SIGA (mesmo utilizador, palavra-passe antiga).
        val vault = MemVault(listOf(StoredAccount("siga:node1", Source.SIGA, null, "ENCARREGADO.exemplo@example.com", "antiga")))
        val settings = InMemorySettingsStore()
        val importer = ShareImporter(repo, object : ConnectorFactory {
            override fun newSiga(): SchoolConnector = siga
            override fun newInovar(agrupamento: String): SchoolConnector? = inovar
        }, vault, settings)

        val report = importer.import(payloadFor(ByteArray(16)))

        assertTrue(report.accounts[0] is AccountImport.Updated)
        assertTrue(report.accounts[1] is AccountImport.Added)
        assertEquals(2, vault.map.size, "sem contas duplicadas")
        assertEquals("Palavra-Passe-Ficticia-2026!", vault.map.getValue("siga:node1").password)
        assertEquals("agr-exemplo-de-teste.inovarmais.com", vault.map.getValue("inovar:agr").portal)
        assertEquals(3, report.studentsApplied)

        val students = repo.students.value
        assertEquals(3, students.size)
        assertTrue(repo.pendingLinks.value.isEmpty())
        val maria = students.single { it.displayName == "Maria Exemplo" }
        assertEquals(setOf("1234567", "98765"), maria.links.map { it.externalId }.toSet())
        val joao = students.single { it.displayName == "João Teste" }
        assertEquals(setOf("1234568", "98766"), joao.links.map { it.externalId }.toSet())
        val colors = settings.settings.first().studentColors
        assertEquals(2, colors[maria.id])
        assertEquals(5, colors[joao.id])
        assertEquals(7, colors[students.single { it.displayName == "Ana Fictícia" }.id])
    }

    @Test
    fun `conta que falha não impede as outras`() = runTest {
        val siga = FakeConnector(Source.SIGA, "siga:node1", emptyList(), ok = false)
        val inovar = FakeConnector(Source.INOVAR, "inovar:agr", listOf(ps(Source.INOVAR, "inovar:agr", "98767", "Ana Ficticia")))
        val repo = DefaultSchoolRepository(InMemoryStudentStore())
        val vault = MemVault()
        val importer = ShareImporter(repo, object : ConnectorFactory {
            override fun newSiga(): SchoolConnector = siga
            override fun newInovar(agrupamento: String): SchoolConnector? = inovar
        }, vault, InMemorySettingsStore())
        val report = importer.import(payloadFor(ByteArray(16)))
        assertTrue(report.accounts[0] is AccountImport.Failed)
        assertTrue(report.accounts[1] is AccountImport.Added)
        assertEquals(setOf("inovar:agr"), vault.map.keys)
        assertEquals(1, report.studentsApplied)
        assertEquals("Ana Fictícia", repo.students.value.single().displayName)
    }

    @Test
    fun `separa o que o emissor tem como educandos diferentes`() = runTest {
        val repo = DefaultSchoolRepository(InMemoryStudentStore())
        val inovar = FakeConnector(Source.INOVAR, "inovar:agr", listOf(ps(Source.INOVAR, "inovar:agr", "1", "Irmao A"), ps(Source.INOVAR, "inovar:agr", "2", "Irmao B")))
        repo.addAccount(inovar, Credentials("u", "p"))
        // Este telemóvel tinha (por engano) os dois juntos num só educando.
        repo.pendingLinks.value.forEach { repo.createStudent(it.candidate.key) }
        val (a, b) = repo.students.value
        repo.merge(a.id, b.id)
        assertEquals(1, repo.students.value.size)
        val importer = ShareImporter(repo, object : ConnectorFactory {
            override fun newSiga(): SchoolConnector = error("não usado")
            override fun newInovar(agrupamento: String): SchoolConnector? = null
        }, MemVault(), InMemorySettingsStore())
        importer.applyStudents(
            listOf(
                SharedStudent("Rui", null, listOf(SharedLink(Source.INOVAR, "1"))),
                SharedStudent("Eva", null, listOf(SharedLink(Source.INOVAR, "2"))),
            ),
        )
        assertEquals(setOf("Rui", "Eva"), repo.students.value.map { it.displayName }.toSet())
        assertTrue(repo.students.value.all { it.links.size == 1 })
    }
}

package pt.escolapais.app.share

import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Protocolo "Partilhar com outro encarregado" (v1): dois QR, sem servidor, cifrado ponta a ponta.
 *
 * 1. O telemóvel que RECEBE gera um par X25519 efémero (só em memória) e mostra QR1 =
 *    `ep1:` + base64url(versão | chavePública 32 | sessão 16 | expira em segundos epoch 8).
 * 2. O telemóvel que ENVIA lê QR1, mostra o código de verificação ([verificationCode]) e, depois de o
 *    encarregado confirmar que é igual ao do outro telemóvel, mostra QR2 =
 *    `ep2:` + base64url(versão | chavePública efémera do emissor 32 | IV 12 | AES-256-GCM(dados)).
 *    Chave = HKDF-SHA256(X25519(emissor, recetor), salt = sessão, info = [INFO]); AAD = cabeçalho + ambas as chaves + sessão.
 * 3. O recetor lê QR2 e abre-o com [ReceiverSession.open] (uma única vez, dentro do prazo).
 *
 * Nada disto toca na rede nem em disco. As chaves privadas são apagadas (zeros) assim que deixam de ser precisas.
 */
object ShareCrypto {
    const val VERSION: Byte = 1
    const val INVITE_PREFIX = "ep1:"
    const val SEALED_PREFIX = "ep2:"
    const val KEY_SIZE = 32
    const val SESSION_SIZE = 16
    const val IV_SIZE = 12
    const val TAG_BITS = 128
    const val TTL_SECONDS = 5 * 60L
    private val INFO = "escola-pais share v1".toByteArray()
    private val CODE_LABEL = "escola-pais share v1 code".toByteArray()

    private val b64e = Base64.getUrlEncoder().withoutPadding()
    private val b64d = Base64.getUrlDecoder()

    /** Convite (QR1) tal como o emissor o lê. */
    class Invite(val receiverPublic: ByteArray, val sessionId: ByteArray, val expiresAtEpochSeconds: Long) {
        override fun toString() = "Invite(expiresAt=$expiresAtEpochSeconds)"
    }

    fun encodeInvite(invite: Invite): String {
        val buf = ByteBuffer.allocate(1 + KEY_SIZE + SESSION_SIZE + 8)
        buf.put(VERSION).put(invite.receiverPublic).put(invite.sessionId).putLong(invite.expiresAtEpochSeconds)
        return INVITE_PREFIX + b64e.encodeToString(buf.array())
    }

    /** `null` se o texto não for um convite v1 válido (outro QR, versão desconhecida, tamanho errado). */
    fun decodeInvite(text: String): Invite? {
        val t = text.trim()
        if (!t.startsWith(INVITE_PREFIX)) return null
        val bytes = runCatching { b64d.decode(t.substring(INVITE_PREFIX.length)) }.getOrNull() ?: return null
        if (bytes.size != 1 + KEY_SIZE + SESSION_SIZE + 8 || bytes[0] != VERSION) return null
        val buf = ByteBuffer.wrap(bytes, 1, bytes.size - 1)
        val pub = ByteArray(KEY_SIZE).also { buf.get(it) }
        val sid = ByteArray(SESSION_SIZE).also { buf.get(it) }
        return Invite(pub, sid, buf.long)
    }

    /**
     * Código de 4 algarismos que os dois telemóveis mostram antes de o QR2 aparecer: primeiros 4 algarismos de
     * SHA-256(rótulo | chave pública do recetor | sessão). O emissor só mostra o QR2 se o encarregado confirmar que
     * o código é igual (garante que o QR1 lido é o do outro telemóvel e não outro qualquer).
     */
    fun verificationCode(receiverPublic: ByteArray, sessionId: ByteArray): String {
        val h = MessageDigest.getInstance("SHA-256").run {
            update(CODE_LABEL); update(receiverPublic); update(sessionId); digest()
        }
        val n = ((h[0].toInt() and 0xff) shl 24 or (h[1].toInt() and 0xff shl 16) or
            (h[2].toInt() and 0xff shl 8) or (h[3].toInt() and 0xff)).toLong() and 0xffffffffL
        return (n % 10_000).toString().padStart(4, '0')
    }

    /** Cifra [plaintext] para o recetor do [invite]. A chave efémera do emissor é gerada e apagada aqui. */
    fun seal(invite: Invite, plaintext: ByteArray, random: SecureRandom = SecureRandom()): String {
        val senderPrivate = X25519.generatePrivateKey()
        try {
            val senderPublic = X25519.publicFromPrivate(senderPrivate)
            val key = deriveKey(senderPrivate, invite.receiverPublic, invite.sessionId)
            try {
                val iv = ByteArray(IV_SIZE).also(random::nextBytes)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
                cipher.updateAAD(aad(invite.receiverPublic, senderPublic, invite.sessionId))
                val ct = cipher.doFinal(plaintext)
                val out = ByteBuffer.allocate(1 + KEY_SIZE + IV_SIZE + ct.size)
                out.put(VERSION).put(senderPublic).put(iv).put(ct)
                return SEALED_PREFIX + b64e.encodeToString(out.array())
            } finally {
                key.fill(0)
            }
        } finally {
            senderPrivate.fill(0)
        }
    }

    /** Abre um QR2. Lança [ShareException] se o texto não for um QR2, se tiver sido alterado ou for para outra chave/sessão. */
    internal fun open(text: String, receiverPrivate: ByteArray, receiverPublic: ByteArray, sessionId: ByteArray): ByteArray {
        val t = text.trim()
        if (!t.startsWith(SEALED_PREFIX)) throw ShareException(ShareFailure.NOT_A_SHARE_CODE)
        val bytes = runCatching { b64d.decode(t.substring(SEALED_PREFIX.length)) }.getOrNull()
            ?: throw ShareException(ShareFailure.NOT_A_SHARE_CODE)
        if (bytes.size < 1 + KEY_SIZE + IV_SIZE + TAG_BITS / 8) throw ShareException(ShareFailure.NOT_A_SHARE_CODE)
        if (bytes[0] != VERSION) throw ShareException(ShareFailure.UNSUPPORTED_VERSION)
        val senderPublic = bytes.copyOfRange(1, 1 + KEY_SIZE)
        val iv = bytes.copyOfRange(1 + KEY_SIZE, 1 + KEY_SIZE + IV_SIZE)
        val ct = bytes.copyOfRange(1 + KEY_SIZE + IV_SIZE, bytes.size)
        val key = try {
            deriveKey(receiverPrivate, senderPublic, sessionId)
        } catch (e: GeneralSecurityException) {
            throw ShareException(ShareFailure.DECRYPT_FAILED)
        } catch (e: IllegalArgumentException) {
            throw ShareException(ShareFailure.DECRYPT_FAILED)
        }
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aad(receiverPublic, senderPublic, sessionId))
            return cipher.doFinal(ct)
        } catch (e: GeneralSecurityException) {
            throw ShareException(ShareFailure.DECRYPT_FAILED)
        } finally {
            key.fill(0)
        }
    }

    private fun deriveKey(ownPrivate: ByteArray, peerPublic: ByteArray, sessionId: ByteArray): ByteArray {
        // X25519 do Tink rejeita chaves públicas de ordem baixa (segredo partilhado nulo).
        val shared = X25519.computeSharedSecret(ownPrivate, peerPublic)
        try {
            return Hkdf.computeHkdf("HMACSHA256", shared, sessionId, INFO, KEY_SIZE)
        } finally {
            shared.fill(0)
        }
    }

    private fun aad(receiverPublic: ByteArray, senderPublic: ByteArray, sessionId: ByteArray): ByteArray =
        SEALED_PREFIX.toByteArray() + byteArrayOf(VERSION) + receiverPublic + senderPublic + sessionId

    /** Comparação em tempo constante. */
    fun sameBytes(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun b64(bytes: ByteArray): String = b64e.encodeToString(bytes)
    fun unb64(text: String): ByteArray? = runCatching { b64d.decode(text) }.getOrNull()
}

enum class ShareFailure {
    /** O QR lido não é um código de partilha desta app. */
    NOT_A_SHARE_CODE,
    UNSUPPORTED_VERSION,

    /** Alterado, para outro telemóvel ou de outra sessão. */
    DECRYPT_FAILED,
    EXPIRED,

    /** Este código já foi usado. */
    ALREADY_USED,
    INVALID_CONTENT,
}

class ShareException(val failure: ShareFailure) : Exception(failure.name)

/**
 * Sessão do telemóvel que recebe: par de chaves efémero, só em memória (vive no ViewModel e morre com ele).
 * [open] aceita um QR2 uma única vez e só até [expiresAtEpochSeconds]; depois disso as chaves são apagadas.
 */
class ReceiverSession(
    private val nowEpochSeconds: () -> Long,
    random: SecureRandom = SecureRandom(),
    ttlSeconds: Long = ShareCrypto.TTL_SECONDS,
) {
    private var privateKey: ByteArray? = X25519.generatePrivateKey()
    private val publicKey: ByteArray = X25519.publicFromPrivate(privateKey!!)
    private val sessionId: ByteArray = ByteArray(ShareCrypto.SESSION_SIZE).also(random::nextBytes)
    val expiresAtEpochSeconds: Long = nowEpochSeconds() + ttlSeconds
    private var used = false

    /** Texto do QR1. */
    val inviteText: String = ShareCrypto.encodeInvite(ShareCrypto.Invite(publicKey, sessionId, expiresAtEpochSeconds))

    val verificationCode: String = ShareCrypto.verificationCode(publicKey, sessionId)

    val isExpired: Boolean get() = nowEpochSeconds() > expiresAtEpochSeconds

    /** Decifra e valida o QR2. Sucesso consome a sessão (as chaves são apagadas). */
    @Synchronized
    fun open(text: String): SharePayload {
        if (used) throw ShareException(ShareFailure.ALREADY_USED)
        val key = privateKey ?: throw ShareException(ShareFailure.EXPIRED)
        if (isExpired) {
            close()
            throw ShareException(ShareFailure.EXPIRED)
        }
        val plain = ShareCrypto.open(text, key, publicKey, sessionId)
        try {
            val payload = SharePayloadCodec.decode(plain) ?: throw ShareException(ShareFailure.INVALID_CONTENT)
            val sid = ShareCrypto.unb64(payload.sessionId) ?: throw ShareException(ShareFailure.INVALID_CONTENT)
            if (!ShareCrypto.sameBytes(sid, sessionId)) throw ShareException(ShareFailure.DECRYPT_FAILED)
            used = true
            close()
            return payload
        } finally {
            plain.fill(0)
        }
    }

    /** Apaga a chave privada. Idempotente. */
    @Synchronized
    fun close() {
        privateKey?.fill(0)
        privateKey = null
    }

    internal val sessionIdForTest: ByteArray get() = sessionId.copyOf()
}

@file:UseSerializers(InstantSerializer::class)

package pt.escolapais.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import pt.escolapais.core.serialization.InstantSerializer
import java.time.Instant

@Serializable
enum class MessageKind {
    /** Notificação (SIGA `communications/UserNotifications`). */
    NOTIFICATION,

    /** Aviso da escola (Inovar `infos/avisos`). */
    NOTICE,

    /** Mensagem pessoal (Inovar `Mensagens/`). */
    MESSAGE,
}

/**
 * Notificação, aviso ou mensagem. A caixa única da app junta as de todas as plataformas.
 * @property body texto já convertido de HTML para texto simples pelo conector (pode conter quebras de linha).
 *   `null` se só existir o título e o conteúdo tiver de ser pedido à parte.
 */
@Serializable
data class Message(
    val source: Source,
    val kind: MessageKind,
    val externalId: String,
    val title: String,
    val body: String? = null,
    val sender: String? = null,
    val sentAt: Instant? = null,
    val read: Boolean = false,
)

/** Alias semântico: um aviso é uma [Message] com `kind == NOTICE`. */
typealias Notice = Message

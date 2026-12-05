package pt.escolapais.core.serialization

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

/**
 * Serializadores ISO-8601 para java.time, usados pelo modelo comum
 * (cache local da app). Os conectores NÃO devem usá-los para ler as APIs
 * das plataformas — cada conector tem os seus próprios DTOs.
 */
abstract class IsoStringSerializer<T : Any>(
    name: String,
    private val parse: (String) -> T,
) : KSerializer<T> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(name, PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): T = parse(decoder.decodeString())
}

object LocalDateSerializer : IsoStringSerializer<LocalDate>("pt.escolapais.LocalDate", LocalDate::parse)
object LocalDateTimeSerializer : IsoStringSerializer<LocalDateTime>("pt.escolapais.LocalDateTime", LocalDateTime::parse)
object LocalTimeSerializer : IsoStringSerializer<LocalTime>("pt.escolapais.LocalTime", LocalTime::parse)
object InstantSerializer : IsoStringSerializer<Instant>("pt.escolapais.Instant", Instant::parse)
object YearMonthSerializer : IsoStringSerializer<YearMonth>("pt.escolapais.YearMonth", YearMonth::parse)

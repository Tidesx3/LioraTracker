package app.liora.server.operations

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SealedSerializationApi
import kotlinx.serialization.SerialInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.jsonPrimitive

/*
 * What operations take is written down once, as classes: their fields are the arguments, @Doc says what each is
 * for, and from that come the JSON schema agents see (InputSchema.kt), the check of what they send (InputCheck.kt)
 * and the reading of it.
 */

/** What a field is, in words for whoever fills it in. */
@OptIn(ExperimentalSerializationApi::class)
@SerialInfo
@Target(AnnotationTarget.PROPERTY)
internal annotation class Doc(
    val text: String,
)

/** A change to a field: left out, it stays as it is, and null clears it. */
@Serializable(with = PatchSerializer::class)
internal sealed interface Patch<out T> {
    data object Keep : Patch<Nothing>

    data class To<T>(
        val value: T?,
    ) : Patch<T>
}

/** What the field becomes, from what it is [now]. */
internal inline fun <T, R> Patch<T>.or(
    now: R?,
    read: (T) -> R?,
): R? =
    when (this) {
        Patch.Keep -> now
        is Patch.To -> value?.let(read)
    }

internal fun <T> Patch<T>.or(now: T?): T? = or(now) { it }

internal class PatchSerializer<T>(
    private val value: KSerializer<T>,
) : KSerializer<Patch<T>> {
    @OptIn(ExperimentalSerializationApi::class)
    override val descriptor: SerialDescriptor = PatchDescriptor(value.descriptor)

    @OptIn(ExperimentalSerializationApi::class)
    override fun deserialize(decoder: Decoder): Patch<T> =
        Patch.To(if (decoder.decodeNotNullMark()) decoder.decodeSerializableValue(value) else decoder.decodeNull())

    override fun serialize(
        encoder: Encoder,
        value: Patch<T>,
    ) = error("Only ever read")
}

/** Like the value's own, and it may be null: that's what tells the schema so. */
@OptIn(ExperimentalSerializationApi::class, SealedSerializationApi::class)
internal class PatchDescriptor(
    val value: SerialDescriptor,
) : SerialDescriptor by value {
    override val isNullable get() = true
}

/** A value the way people write it, a number or text: 80 or "80 kg", 90 or "1:30". */
@Serializable(with = WrittenSerializer::class)
@JvmInline
internal value class Written(
    val text: String,
)

internal object WrittenSerializer : KSerializer<Written> {
    override val descriptor = PrimitiveSerialDescriptor("Written", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder) =
        Written((decoder as JsonDecoder).decodeJsonElement().jsonPrimitive.content)

    override fun serialize(
        encoder: Encoder,
        value: Written,
    ) = encoder.encodeString(value.text)
}

/** For an operation that needs nothing to go on. */
@Serializable
internal class NoInput

/** Reads arguments, and writes answers: what's null or as usual is left out. */
@OptIn(ExperimentalSerializationApi::class)
internal val operationJson =
    Json {
        explicitNulls = false
        encodeDefaults = false
    }

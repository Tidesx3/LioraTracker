package app.liora.server.operations

import app.liora.core.data.importing.meters
import app.liora.core.data.importing.quantity
import app.liora.core.data.importing.repRange
import app.liora.core.data.importing.rpe
import app.liora.core.data.importing.seconds
import app.liora.core.data.importing.weightUnit
import app.liora.core.model.LengthUnit
import app.liora.core.model.Mass
import app.liora.core.model.RepRange
import app.liora.core.model.Units
import app.liora.core.model.WeightUnit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A number in an answer, without a ".0" behind whole ones. */
internal typealias Amount =
    @Serializable(with = AmountSerializer::class)
    Double

internal object AmountSerializer : KSerializer<Double> {
    override val descriptor = PrimitiveSerialDescriptor("Amount", PrimitiveKind.DOUBLE)

    override fun deserialize(decoder: Decoder): Double = decoder.decodeDouble()

    override fun serialize(
        encoder: Encoder,
        value: Double,
    ) = if (value == value.roundToLong().toDouble()) {
        encoder.encodeLong(value.roundToLong())
    } else {
        encoder.encodeDouble(value)
    }
}

internal fun Double.rounded(digits: Int): Double = 10.0.pow(digits).let { (this * it).roundToLong() / it }

/** The units an answer's numbers are in, which are also what bare numbers in arguments mean. */
@Serializable
internal class UnitsUsed(
    val weight: String,
    val bodyLength: String,
    val duration: String = "s",
)

/** Values in the units chosen in Settings, out to agents and back in from them. */
@Suppress("TooManyFunctions") // one per thing that's measured, to read and to write
internal class Measures(
    val units: Units,
) {
    val used = UnitsUsed(units.weight.symbol, units.bodyLength.symbol)

    fun weight(mass: Mass): Amount = mass.inUnit(units.weight).rounded(units.weight.fractionDigits)

    fun weight(
        mass: Mass,
        unit: WeightUnit,
    ): Amount = mass.inUnit(unit).rounded(unit.fractionDigits)

    /** Load moved, to the whole kilogram or pound. */
    fun volume(kilograms: Double): Long = Mass(kilograms).inUnit(units.weight).roundToLong()

    fun weightText(mass: Mass): String = "${plain(weight(mass))} ${units.weight.symbol}"

    /** A weight worked out rather than lifted, which isn’t known to the gram. */
    fun estimateText(mass: Mass): String = "${plain(mass.inUnit(units.weight).rounded(1))} ${units.weight.symbol}"

    /** "5.2 km" or "40 m", which reads back as the same distance. */
    fun distance(meters: Double): String {
        val long = units.distance.long
        val unit = if (meters >= long.metersPerUnit) long else units.distance.short
        return "${plain(unit.fromMeters(meters).rounded(DISTANCE_DIGITS))} ${unit.symbol}"
    }

    fun bodyLength(meters: Double): Amount = units.bodyLength.fromMeters(meters).rounded(1)

    /** A weight: a number in the user's unit, or with its own. Zero is no weight. */
    fun readWeight(
        written: Written,
        field: String,
        unit: WeightUnit = units.weight,
    ): Mass? {
        val amount = quantity(written.text)
        val writtenIn = amount?.unit?.let { weightUnit(it) ?: cantRead(field, written, WEIGHT) } ?: unit
        val mass = Mass.of(amount?.value ?: cantRead(field, written, WEIGHT), writtenIn)
        if (mass.kilograms > MAX_KILOGRAMS) cantDo("$field: ${written.text} is more than anyone lifts")
        return mass.takeIf { it.kilograms > 0 }
    }

    /** A circumference: a number in the user's unit, or with its own. */
    fun readLength(
        written: Written,
        field: String,
    ): Double {
        val amount = quantity(written.text) ?: cantRead(field, written, LENGTH)
        val unit =
            when (amount.unit) {
                null -> units.bodyLength
                "cm" -> LengthUnit.Centimeter
                "in", "inch", "inches" -> LengthUnit.Inch
                "m" -> LengthUnit.Meter
                else -> cantRead(field, written, LENGTH)
            }
        return unit.toMeters(amount.value)
    }

    fun readReps(
        written: Written,
        field: String,
    ): RepRange = repRange(written.text) ?: cantRead(field, written, "a number like 8 or a range like \"8-12\"")

    fun readSeconds(
        written: Written,
        field: String,
        most: Int = DAY_SECONDS,
    ): Int =
        seconds(written.text)?.takeIf { it in 0..most }
            ?: cantRead(field, written, "a time of at most ${most / HOUR_SECONDS} h, like 90 (seconds) or \"1:30\"")

    fun readMeters(
        written: Written,
        field: String,
    ): Double =
        meters(written.text)?.takeIf { it > 0 && it <= MAX_METERS }
            ?: cantRead(field, written, "a distance like \"5 km\" or \"40 m\"")

    fun readRpe(
        value: Double,
        field: String,
    ): Double = rpe(value.toString()) ?: cantDo("$field: an RPE is from 1 to 10 in half points, not $value")

    private fun cantRead(
        field: String,
        written: Written,
        wanted: String,
    ): Nothing = cantDo("$field: should be $wanted, not “${written.text}”")

    companion object {
        const val REST_SECONDS = 3_600
        private const val DAY_SECONDS = 86_400
        private const val HOUR_SECONDS = 3_600
        private const val MAX_KILOGRAMS = 1_000.0
        private const val MAX_METERS = 1_000_000.0
        private const val DISTANCE_DIGITS = 2
        private const val WEIGHT = "a weight like 80, \"80 kg\" or \"175 lb\""
        private const val LENGTH = "a length like 82.5, \"82.5 cm\" or \"32.5 in\""
    }
}

/** A number as people write it: 80, 82.5. */
internal fun plain(value: Double): String =
    if (value == value.roundToLong().toDouble()) value.roundToLong().toString() else value.toString()

/** Seconds as a clock shows them: 0:45, 1:30, 1:05:00. */
internal fun clockText(seconds: Long): String {
    val rest = (seconds % MINUTE).toString().padStart(2, '0')
    val minutes = seconds / MINUTE
    return if (minutes < MINUTE) {
        "$minutes:$rest"
    } else {
        "${minutes / MINUTE}:${(minutes % MINUTE).toString().padStart(2, '0')}:$rest"
    }
}

/** How far [now] is from [before], in percent; null when there's nothing to compare. */
internal fun percentChange(
    before: Double,
    now: Double,
): Int? = if (before > 0) ((now / before - 1) * PERCENT).roundToInt() else null

private const val MINUTE = 60
private const val PERCENT = 100

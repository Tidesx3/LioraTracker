package app.liora.server.operations

import app.liora.core.data.importing.quantity
import app.liora.core.domain.BodyMeasurements
import app.liora.core.model.Mass
import app.liora.core.model.MeasurementKind
import app.liora.core.model.MeasurementType
import app.liora.core.model.ProgressPhoto
import app.liora.server.store.scaledJpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.util.Base64
import kotlin.io.path.absolutePathString
import kotlin.io.path.createTempFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.writeBytes
import kotlin.time.Duration.Companion.days

@Serializable
internal class BodyInput(
    @Doc("Only these; everything that was measured unless given") val measurements: List<Measured>? = null,
    @Doc("Only from this day on; the last 90 days unless given") val from: String? = null,
    @Doc("Only until this day") val to: String? = null,
)

@Serializable
internal class BodyShown(
    val units: UnitsUsed,
    val measurements: List<MeasuredShown>,
    val photos: List<PhotoShown>,
)

@Serializable
internal class MeasuredShown(
    val what: Measured,
    val unit: String,
    val latest: DayAmount?,
    /** How far the latest is from about a month before it. */
    val change: DifferenceShown?,
    val days: List<DayAmount>,
)

@Serializable
internal class DifferenceShown(
    val since: String,
    val by: Amount,
)

@Serializable
internal class PhotoShown(
    val photo: String,
    val day: String,
    val pose: Pose?,
)

@Serializable
internal class MeasuredDay(
    @Doc("The day, such as 2026-12-21; today unless given") val day: String? = null,
    @Doc(
        "What was measured, such as {\"bodyweight\": 80.5, \"body_fat\": 15, \"waist\": \"82 cm\"}: bodyweight, " +
            "body_fat (percent), neck, shoulders, chest, biceps_left, biceps_right, forearm_left, forearm_right, " +
            "abdomen, waist, hips, thigh_left, thigh_right, calf_left, calf_right. null removes that day’s value",
    )
    val values: Map<String, Patch<Written>>,
)

@Serializable
internal class SaveBodyInput(
    @Doc("One or more days") val days: List<MeasuredDay>,
)

@Serializable
internal class PhotoId(
    @Doc("The photo’s id, from get_body") val photo: String,
)

@Serializable
internal class SavePhotoInput(
    @Doc("The photo to change, by its id from get_body. Left out, a new one is added") val photo: String? = null,
    @Doc("For a new one: the image, a JPEG or PNG, as base64") val image: String? = null,
    @Doc("The day it was taken. A new one goes by the camera’s date, or today, unless given") val day: String? = null,
    @Doc("How it was taken, so like is compared with like; null when that’s open") val pose: Patch<Pose> = Patch.Keep,
)

internal val getBody =
    reads<BodyInput, BodyShown>(
        name = "get_body",
        title = "Body measurements",
        description =
            "Bodyweight, body fat and circumferences by day, with the change over about a month, and which progress " +
                "photos there are.",
    ) { input ->
        val from = input.from?.let { day(it, "from") } ?: dayOf(now - RECENT)
        val to = input.to?.let { day(it, "to") } ?: today
        val measures = measures()
        val all = liora.body.measurements.first()
        BodyShown(
            units = measures.used,
            measurements =
                (input.measurements ?: MeasurementType.entries).distinct().mapNotNull { type ->
                    val daily = BodyMeasurements.daily(all, type, zone).ifEmpty { return@mapNotNull null }
                    MeasuredShown(
                        what = type,
                        unit = measures.unitOf(type.kind),
                        latest = daily.last().let { DayAmount(it.day.toString(), measures.shown(type.kind, it.value)) },
                        change =
                            BodyMeasurements.change(daily)?.let {
                                DifferenceShown(it.since.toString(), measures.shown(type.kind, it.amount))
                            },
                        days =
                            daily
                                .filter { it.day in from..to }
                                .map { DayAmount(it.day.toString(), measures.shown(type.kind, it.value)) },
                    )
                },
            photos =
                liora.photos.photos.first().map {
                    PhotoShown(it.id, dayOf(it.takenAt).toString(), it.pose)
                },
        )
    }

private fun Measures.unitOf(kind: MeasurementKind): String =
    when (kind) {
        MeasurementKind.Mass -> units.weight.symbol
        MeasurementKind.Percent -> "%"
        MeasurementKind.Length -> units.bodyLength.symbol
    }

private fun Measures.shown(
    kind: MeasurementKind,
    value: Double,
): Amount =
    when (kind) {
        MeasurementKind.Mass -> weight(Mass(value))
        MeasurementKind.Percent -> value.rounded(1)
        MeasurementKind.Length -> bodyLength(value)
    }

internal val saveBodyMeasurements =
    changes<SaveBodyInput, Unit>(
        name = "save_body_measurements",
        title = "Save body measurements",
        description = "Writes down what was measured on a day or several, replacing what those days had for it.",
    ) { input ->
        if (input.days.isEmpty()) cantDo("days: at least one is needed")
        val measures = measures()
        for ((index, measured) in input.days.withIndex()) {
            val at = "days[${index + 1}]"
            val day = measured.day?.let { day(it, "$at.day") } ?: today
            if (day > today) cantDo("$at.day: $day hasn’t been yet", Refusal.NotYet)
            if (measured.values.isEmpty()) cantDo("$at.values: at least one is needed")
            val values =
                measured.values.entries.associate { (key, value) ->
                    val field = "$at.values.$key"
                    val type =
                        MeasurementType.fromKey(key)
                            ?: cantDo("$field: it’s one of ${MeasurementType.entries.joinToString { it.key }}")
                    type to value.or<Written, Double>(null) { measures.read(type, it, field) }
                }
            liora.body.saveDay(day, values, zone)
        }
    }

private fun Measures.read(
    type: MeasurementType,
    written: Written,
    field: String,
): Double {
    val value =
        when (type.kind) {
            MeasurementKind.Mass -> readWeight(written, field)?.kilograms
            MeasurementKind.Percent -> quantity(written.text.removeSuffix("%"))?.takeIf { it.unit == null }?.value
            MeasurementKind.Length -> readLength(written, field)
        }
    if (value == null || !BodyMeasurements.isPlausible(type, value)) {
        cantDo("$field: “${written.text}” can’t be right for ${type.key}, in ${unitOf(type.kind)}")
    }
    return value
}

internal val getPhoto =
    readsAnswer<PhotoId>(
        name = "get_photo",
        title = "A progress photo",
        description =
            "One progress photo as an image. These are private pictures: look at one only when the user asks about it.",
    ) { input ->
        val photo = photo(input.photo)
        val image = liora.images.read(photo.path) ?: cantDo("Its image hasn’t reached the server yet")
        Answer(
            jsonOf(PhotoShown(photo.id, dayOf(photo.takenAt).toString(), photo.pose)),
            image = withContext(Dispatchers.Default) { scaledJpeg(image, SHOWN_EDGE) } ?: image,
        )
    }

internal val savePhoto =
    changes<SavePhotoInput, PhotoShown>(
        name = "save_photo",
        title = "Add or change a progress photo",
        description = "Adds a progress photo, or changes the day or the pose of one that’s there.",
    ) { input ->
        val id = input.photo?.let { photo(it).id } ?: add(input.image ?: cantDo("image: a new photo needs one"))
        if (input.photo != null && input.image != null) cantDo("image: only for a new photo; delete the old one")
        if (input.pose != Patch.Keep) liora.photos.setPose(id, input.pose.or(null))
        input.day?.let {
            val day = day(it, "day")
            if (day > today) cantDo("day: $day hasn’t been yet", Refusal.NotYet)
            liora.photos.moveTo(id, day, zone)
        }
        photo(id).let { PhotoShown(it.id, dayOf(it.takenAt).toString(), it.pose) }
    }

private suspend fun Desk.add(image: String): String {
    val bytes =
        try {
            Base64.getMimeDecoder().decode(image.substringAfter("base64,"))
        } catch (_: IllegalArgumentException) {
            cantDo("image: that isn’t base64")
        }
    val file = withContext(Dispatchers.IO) { createTempFile("liora-photo").also { it.writeBytes(bytes) } }
    try {
        return liora.photos.add(file.absolutePathString(), pose = null)?.id
            ?: cantDo("image: that can’t be read as a JPEG or PNG", Refusal.NotAPhoto)
    } finally {
        withContext(Dispatchers.IO) { file.deleteIfExists() }
    }
}

internal val deletePhoto =
    deletes<PhotoId, Unit>(
        name = "delete_photo",
        title = "Delete a progress photo",
        description = "Removes a progress photo, on the phone too.",
    ) { input -> liora.photos.delete(photo(input.photo).id) }

private suspend fun Desk.photo(id: String): ProgressPhoto =
    liora.photos.photos
        .first()
        .firstOrNull { it.id == id.trim() }
        ?: cantDo("There’s no photo with the id “$id”. get_body lists them.", Refusal.Gone)

/** Big enough to see how someone's doing, small enough to look at. */
private const val SHOWN_EDGE = 1_024
private val RECENT = 90.days

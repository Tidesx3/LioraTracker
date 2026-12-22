@file:OptIn(ExperimentalSerializationApi::class, InternalSerializationApi::class)

package app.liora.server.operations

import app.liora.core.model.Equipment
import app.liora.core.model.ExerciseCategory
import app.liora.core.model.MeasurementType
import app.liora.core.model.Muscle
import app.liora.core.model.PhotoPose
import app.liora.core.model.ProgressionRule
import app.liora.core.model.SetType
import app.liora.core.model.TrackingType
import app.liora.core.model.WeightUnit
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.buildSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** One of Liora's fixed choices, by the key it has in routine files and backups. */
internal abstract class KeySerializer<E : Enum<E>>(
    name: String,
    private val choices: List<E>,
    private val key: (E) -> String,
) : KSerializer<E> {
    override val descriptor =
        buildSerialDescriptor(name, SerialKind.ENUM) {
            for (choice in choices) element(key(choice), buildSerialDescriptor("$name.$choice", StructureKind.OBJECT))
        }

    override fun deserialize(decoder: Decoder): E = choices[decoder.decodeEnum(descriptor)]

    override fun serialize(
        encoder: Encoder,
        value: E,
    ) = encoder.encodeEnum(descriptor, choices.indexOf(value))
}

internal object SetTypeKey : KeySerializer<SetType>("SetType", SetType.entries, { it.key })

internal object TrackingKey : KeySerializer<TrackingType>("Tracking", TrackingType.entries, { it.key })

internal object EquipmentKey : KeySerializer<Equipment>("Equipment", Equipment.entries, { it.key })

internal object MuscleKey : KeySerializer<Muscle>("Muscle", Muscle.entries, { it.key })

internal object CategoryKey : KeySerializer<ExerciseCategory>("Category", ExerciseCategory.entries, { it.key })

internal object ProgressionKey : KeySerializer<ProgressionRule>("Progression", ProgressionRule.entries, { it.key })

internal object MeasurementKey : KeySerializer<MeasurementType>("Measurement", MeasurementType.entries, { it.key })

internal object PoseKey : KeySerializer<PhotoPose>("Pose", PhotoPose.entries, { it.key })

internal object WeightUnitKey : KeySerializer<WeightUnit>("WeightUnit", WeightUnit.entries, { it.symbol })

internal typealias SetKind =
    @Serializable(with = SetTypeKey::class)
    SetType
internal typealias Tracking =
    @Serializable(with = TrackingKey::class)
    TrackingType
internal typealias EquipmentKind =
    @Serializable(with = EquipmentKey::class)
    Equipment
internal typealias MuscleName =
    @Serializable(with = MuscleKey::class)
    Muscle
internal typealias Category =
    @Serializable(with = CategoryKey::class)
    ExerciseCategory
internal typealias Rule =
    @Serializable(with = ProgressionKey::class)
    ProgressionRule
internal typealias Measured =
    @Serializable(with = MeasurementKey::class)
    MeasurementType
internal typealias Pose =
    @Serializable(with = PoseKey::class)
    PhotoPose
internal typealias UnitOfWeight =
    @Serializable(with = WeightUnitKey::class)
    WeightUnit

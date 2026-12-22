@file:OptIn(ExperimentalSerializationApi::class)

package app.liora.server.operations

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** What kind of value a field takes. */
internal enum class ValueKind(
    vararg types: String,
) {
    Text("string"),
    Whole("integer"),
    Number("number"),
    Flag("boolean"),
    Written("number", "string"),
    Choice("string"),
    List("array"),
    Fields("object"),

    /** Fields under names of the caller's own. */
    Map("object"),

    /** Any JSON object: a document in a format of its own. */
    Document("object"),
    ;

    val types = types.toList()
}

internal val SerialDescriptor.valueKind: ValueKind
    get() =
        when (val kind = kind) {
            PrimitiveKind.STRING -> if (serialName.removeSuffix("?") == "Written") ValueKind.Written else ValueKind.Text
            PrimitiveKind.INT, PrimitiveKind.LONG -> ValueKind.Whole
            PrimitiveKind.DOUBLE -> ValueKind.Number
            PrimitiveKind.BOOLEAN -> ValueKind.Flag
            SerialKind.ENUM -> ValueKind.Choice
            StructureKind.LIST -> ValueKind.List
            StructureKind.CLASS -> ValueKind.Fields
            StructureKind.MAP -> if (serialName in DOCUMENTS) ValueKind.Document else ValueKind.Map
            else -> error("No arguments of kind $kind")
        }

/** The JSON schema of what [descriptor] takes, with each field's [Doc]. */
internal fun schemaOf(
    descriptor: SerialDescriptor,
    doc: String? = null,
): JsonObject =
    buildJsonObject {
        // A field that null clears takes null too; one that's merely optional is left out.
        val types = descriptor.valueKind.types + listOf("null").filter { descriptor is PatchDescriptor }
        put("type", if (types.size == 1) JsonPrimitive(types.single()) else JsonArray(types.map(::JsonPrimitive)))
        if (doc != null) put("description", doc)
        when (descriptor.valueKind) {
            ValueKind.Choice -> {
                putJsonArray("enum") {
                    descriptor.elementNames.forEach { add(it) }
                    if (descriptor is PatchDescriptor) add(null as String?)
                }
            }

            ValueKind.List -> {
                put("items", schemaOf(descriptor.elementDescriptors.first()))
            }

            ValueKind.Map -> {
                put("additionalProperties", schemaOf(descriptor.elementDescriptors.last()))
            }

            ValueKind.Fields -> {
                fields(descriptor)
            }

            else -> {}
        }
    }

private fun JsonObjectBuilder.fields(descriptor: SerialDescriptor) {
    val indices = 0..<descriptor.elementsCount
    put(
        "properties",
        buildJsonObject {
            for (index in indices) {
                val doc =
                    descriptor
                        .getElementAnnotations(index)
                        .filterIsInstance<Doc>()
                        .firstOrNull()
                        ?.text
                put(descriptor.getElementName(index), schemaOf(descriptor.getElementDescriptor(index), doc))
            }
        },
    )
    val required = indices.filterNot(descriptor::isElementOptional).map(descriptor::getElementName)
    if (required.isNotEmpty()) putJsonArray("required") { required.forEach { add(it) } }
    put("additionalProperties", false)
}

private val DOCUMENTS = setOf("kotlinx.serialization.json.JsonObject", "kotlinx.serialization.json.JsonObject?")

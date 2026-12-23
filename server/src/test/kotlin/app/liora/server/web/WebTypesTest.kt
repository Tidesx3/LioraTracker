@file:OptIn(ExperimentalSerializationApi::class)

package app.liora.server.web

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.descriptors.elementNames
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The web app writes down for itself what the server answers (types.ts). The two have to say the same. */
class WebTypesTest {
    private val source = File("../web/src/data/types.ts").readText().replace(Regex("""/\*\*.*?\*/|//[^\n]*""", DOT), "")
    private val seen = mutableMapOf<String, SerialDescriptor>()

    @Test
    fun theWebAppKnowsWhatTheServerAnswers() {
        listOf(
            Status.serializer(),
            Overview.serializer(),
            Workout.serializer(),
            Progress.serializer(),
            ExerciseInList.serializer(),
            Found.serializer(),
            ExercisePage.serializer(),
            Body.serializer(),
            Routines.serializer(),
            RoutinePage.serializer(),
            WorkoutDraft.serializer(),
            LastSets.serializer(),
            ServerPage.serializer(),
            AgentLetIn.serializer(),
            Refused.serializer(),
        ).forEach { collect(it.descriptor) }

        val written = interfaces() + choices()
        val answered = seen.mapValues { (_, descriptor) -> descriptor.lines() }
        for ((name, lines) in answered) assertEquals(lines, written[name], "$name in types.ts")
        // Api is what the pages ask, not an answer, and what a change answers depends on what was changed.
        assertEquals(answered.keys, written.keys - "Api" - "Changed")
    }

    /** The class or choice behind [descriptor], and all it's made of. */
    private fun collect(descriptor: SerialDescriptor) {
        val isNamed = descriptor.kind == StructureKind.CLASS || descriptor.kind == SerialKind.ENUM
        if (isNamed && seen.put(descriptor.shortName, descriptor) != null) return
        if (descriptor.kind != SerialKind.ENUM) descriptor.elementDescriptors.forEach(::collect)
    }

    private val SerialDescriptor.shortName get() = serialName.substringAfterLast('.').removeSuffix("?")

    private fun SerialDescriptor.lines(): List<String> =
        if (kind == SerialKind.ENUM) {
            elementNames.sorted()
        } else {
            elementNames.zip(
                elementDescriptors,
            ) { name, type -> "$name${if (type.isNullable) "?" else ""}: ${type.asTs()}" }
        }

    private fun SerialDescriptor.asTs(): String =
        when (kind) {
            PrimitiveKind.STRING -> "string"
            PrimitiveKind.BOOLEAN -> "boolean"
            PrimitiveKind.INT, PrimitiveKind.LONG, PrimitiveKind.DOUBLE -> "number"
            StructureKind.LIST -> "${getElementDescriptor(0).asTs()}[]"
            StructureKind.MAP -> "MuscleSets".also { assertEquals("Muscle", getElementDescriptor(0).shortName) }
            else -> shortName
        }

    private fun interfaces(): Map<String, List<String>> =
        Regex("""export interface (\w+) \{(.*?)\n}""", DOT).findAll(source).associate { match ->
            val (name, body) = match.destructured
            name to
                body.lines().map(String::trim).filter(String::isNotEmpty).map {
                    // Days and moments are texts.
                    it.replace(Regex(""": (Day|Moment)\b"""), ": string")
                }
        }

    private fun choices(): Map<String, List<String>> {
        val strings = Regex("""'([^']+)'""")

        fun all(text: String) =
            strings
                .findAll(text)
                .map { it.groupValues[1] }
                .sorted()
                .toList()
        val unions =
            Regex("""export type (\w+) =((?:\s*\|?\s*'[^']+')+)""").findAll(source).associate {
                it.groupValues[1] to all(it.groupValues[2])
            }
        val muscles = checkNotNull(Regex("""MUSCLES = \[(.*?)]""", DOT).find(source)).groupValues[1]
        return unions + ("Muscle" to all(muscles))
    }

    private companion object {
        val DOT = RegexOption.DOT_MATCHES_ALL
    }
}

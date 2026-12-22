@file:OptIn(ExperimentalSerializationApi::class)

package app.liora.server.operations

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** Reads [arguments] for [input]. Throws [CantDoException] with everything that's wrong with them at once. */
internal fun <I> readArguments(
    input: DeserializationStrategy<I>,
    arguments: JsonObject,
): I {
    val problems = InputCheck().apply { check(arguments, input.descriptor, at = "") }.problems
    if (problems.isNotEmpty()) throw CantDoException(problems.joinToString("\n"))
    return operationJson.decodeFromJsonElement(input, arguments)
}

/** Compares what was sent with what was asked for, as the schema says it. */
private class InputCheck {
    val problems = mutableListOf<String>()

    fun check(
        element: JsonElement,
        wanted: SerialDescriptor,
        at: String,
    ) {
        // Leaving a field null is leaving it out, for those that write every field.
        if (element is JsonNull && wanted.isNullable) return
        when (wanted.valueKind) {
            ValueKind.Fields -> {
                (element as? JsonObject)?.let { fields(it, wanted, at) } ?: isnt(at, "an object", element)
            }

            ValueKind.Map -> {
                (element as? JsonObject)?.forEach { (name, value) ->
                    check(value, wanted.elementDescriptors.last(), at.dot(name))
                } ?: isnt(at, "an object", element)
            }

            ValueKind.Document -> {
                if (element !is JsonObject) isnt(at, "an object", element)
            }

            ValueKind.List -> {
                (element as? JsonArray)?.forEachIndexed { index, item ->
                    check(item, wanted.elementDescriptors.first(), "$at[${index + 1}]")
                } ?: isnt(at, "a list", element)
            }

            else -> {
                single(element, wanted, at)
            }
        }
    }

    private fun fields(
        element: JsonObject,
        wanted: SerialDescriptor,
        at: String,
    ) {
        val names = wanted.elementNames.toList()
        for (name in element.keys - names.toSet()) {
            problems += "${at.dot(name)}: there's no such field. There's ${names.joinToString()}."
        }
        for ((index, name) in names.withIndex()) {
            val value = element[name]
            if (value != null) {
                check(value, wanted.getElementDescriptor(index), at.dot(name))
            } else if (!wanted.isElementOptional(index)) {
                problems += "${at.dot(name)}: missing"
            }
        }
    }

    private fun single(
        element: JsonElement,
        wanted: SerialDescriptor,
        at: String,
    ) {
        val value = (element as? JsonPrimitive)?.takeIf { it !is JsonNull }
        val problem =
            when (wanted.valueKind) {
                ValueKind.Text -> "text".takeIf { value?.isString != true }
                ValueKind.Whole -> "a whole number".takeIf { value?.intOrNull == null }
                ValueKind.Number -> "a number".takeIf { value?.doubleOrNull == null }
                ValueKind.Flag -> "true or false".takeIf { value?.booleanOrNull == null }
                ValueKind.Written -> "a number or text".takeIf { value == null }
                else -> choices(wanted).takeIf { value?.content !in wanted.elementNames }
            }
        if (problem != null) isnt(at, problem, element)
    }

    private fun choices(wanted: SerialDescriptor) = "one of " + wanted.elementNames.joinToString()

    private fun isnt(
        at: String,
        wanted: String,
        element: JsonElement,
    ) {
        problems += "${at.ifEmpty { "arguments" }}: should be $wanted, not ${element.toString().take(MOST_SHOWN)}"
    }

    private fun String.dot(name: String) = if (isEmpty()) name else "$this.$name"

    private companion object {
        const val MOST_SHOWN = 80
    }
}

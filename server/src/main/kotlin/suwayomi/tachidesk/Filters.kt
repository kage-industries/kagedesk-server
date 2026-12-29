package suwayomi.tachidesk

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.source.model.Filter
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Describes a filter. The type of `state` depends on `type`, and a search sends it back changed:
 *
 * | type                | state                                               |
 * | ------------------- | --------------------------------------------------- |
 * | Header, Separator   | none                                                |
 * | Select              | position in `values`                                |
 * | Text                | text                                                |
 * | CheckBox            | true or false                                       |
 * | TriState            | 0 ignore, 1 include, 2 exclude                      |
 * | Sort                | none, or `index` in `values` and `ascending`        |
 * | Group               | a list of filters; a search sends a list of states  |
 */
fun Filter<*>.toJson(): JsonObject =
    buildJsonObject {
        val filter = this@toJson
        put("name", name)
        when (filter) {
            is Filter.Header -> {
                put("type", "Header")
            }

            is Filter.Separator -> {
                put("type", "Separator")
            }

            is Filter.Select<*> -> {
                put("type", "Select")
                put("state", filter.state)
                putJsonArray("values") { filter.displayValues.forEach { add(JsonPrimitive(it)) } }
            }

            is Filter.Text -> {
                put("type", "Text")
                put("state", filter.state)
            }

            is Filter.CheckBox -> {
                put("type", "CheckBox")
                put("state", filter.state)
            }

            is Filter.TriState -> {
                put("type", "TriState")
                put("state", filter.state)
            }

            is Filter.Sort -> {
                put("type", "Sort")
                filter.state?.let {
                    put(
                        "state",
                        buildJsonObject {
                            put("index", it.index)
                            put("ascending", it.ascending)
                        },
                    )
                }
                putJsonArray("values") { filter.values.forEach { add(JsonPrimitive(it)) } }
            }

            is Filter.Group<*> -> {
                put("type", "Group")
                putJsonArray("state") { filter.state.forEach { add((it as Filter<*>).toJson()) } }
            }
        }
    }

/** Sets the filters to [states]. An empty list keeps them as they are. */
fun List<*>.setStates(states: List<JsonElement>) {
    if (states.isEmpty()) return
    if (states.size != size) throw CallException(400, "Expected $size filters, not ${states.size}")
    try {
        zip(states).forEach { (filter, state) -> (filter as Filter<*>).setState(state) }
    } catch (error: IllegalArgumentException) {
        throw CallException(400, "Can't set the filters, ${error.message}")
    }
}

@Serializable
private class Order(
    val index: Int,
    val ascending: Boolean,
)

private fun Filter<*>.setState(value: JsonElement) {
    when (this) {
        is Filter.Select<*> -> {
            state = json.decodeFromJsonElement<Int>(value)
        }

        is Filter.Text -> {
            state = json.decodeFromJsonElement<String>(value)
        }

        is Filter.CheckBox -> {
            state = json.decodeFromJsonElement<Boolean>(value)
        }

        is Filter.TriState -> {
            state = json.decodeFromJsonElement<Int>(value)
        }

        is Filter.Sort -> {
            val order = json.decodeFromJsonElement<Order?>(value)
            state = order?.let { Filter.Sort.Selection(it.index, it.ascending) }
        }

        is Filter.Group<*> -> {
            state.setStates(value.jsonArray)
        }
    }
}

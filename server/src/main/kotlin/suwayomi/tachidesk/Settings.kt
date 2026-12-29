package suwayomi.tachidesk

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import android.app.Application
import androidx.preference.DialogPreference
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.sourcePreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * A setting of a source. [value] is text for `ListPreference` and `EditTextPreference`, a list of
 * texts for `MultiSelectListPreference`, and true or false for the others. As on Android, `%s` in
 * [summary] stands for the label of the current value.
 */
@Serializable
data class SettingData(
    val type: String,
    val key: String?,
    val title: String?,
    val summary: String?,
    val dialogTitle: String?,
    val dialogMessage: String?,
    val isEnabled: Boolean,
    val isVisible: Boolean,
    val value: JsonElement,
    val choices: List<Choice>,
)

/** One of the values to choose from, and the [label] to show for it. */
@Serializable
data class Choice(
    val label: String,
    val value: String,
)

/** The settings of [source]. Empty if it has none. */
fun settings(source: Source): List<SettingData> = preferences(source).map { it.toData() }

fun changeSetting(
    source: Source,
    key: String,
    value: JsonElement,
) {
    val preference =
        preferences(source).find { it.key == key }
            ?: throw CallException(404, "\"${source.name}\" has no setting \"$key\"")
    val newValue: Any =
        try {
            when (preference) {
                is ListPreference, is EditTextPreference -> json.decodeFromJsonElement<String>(value)
                is MultiSelectListPreference -> json.decodeFromJsonElement<Set<String>>(value)
                else -> json.decodeFromJsonElement<Boolean>(value)
            }
        } catch (error: IllegalArgumentException) {
            throw CallException(400, "Can't set \"$key\", ${error.message}")
        }
    // As on Android, the source can refuse a value
    if (!preference.callChangeListener(newValue)) throw CallException(400, "\"${source.name}\" refused the value for \"$key\"")
    preference.saveNewValue(newValue)
}

private fun preferences(source: Source): List<Preference> {
    if (source !is ConfigurableSource) return emptyList()
    val screen = PreferenceScreen(Injekt.get<Application>())
    screen.sharedPreferences = source.sourcePreferences()
    source.setupPreferenceScreen(screen)
    return screen.preferences
}

private fun Preference.toData(): SettingData {
    val (labels, values) =
        when (this) {
            is ListPreference -> entries to entryValues
            is MultiSelectListPreference -> entries to entryValues
            else -> null to null
        }
    return SettingData(
        type = javaClass.simpleName,
        key = key,
        title = title?.toString(),
        summary = summary?.toString(),
        dialogTitle = (this as? DialogPreference)?.dialogTitle?.toString(),
        dialogMessage = (this as? DialogPreference)?.dialogMessage?.toString(),
        isEnabled = isEnabled,
        isVisible = visible,
        value =
            when (val value = currentValue) {
                is Boolean -> JsonPrimitive(value)
                is Set<*> -> JsonArray(value.map { JsonPrimitive("$it") })
                else -> JsonPrimitive(value?.toString())
            },
        choices = labels.orEmpty().zip(values.orEmpty()) { label, choice -> Choice("$label", "$choice") },
    )
}

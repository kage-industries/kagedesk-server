package suwayomi.tachidesk

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/*
 * What goes in and out of the server as JSON. The server remembers no manga, so its caller sends
 * back what it got here.
 */

/** [signingKey] is the SHA-256 fingerprint of the certificate that the APK must be signed with. */
@Serializable
data class InstallRequest(
    val url: String,
    val signingKey: String,
)

/** [filters] holds the state of each filter, in the order of `GET /filters`. */
@Serializable
data class SearchRequest(
    val source: String,
    val page: Int,
    val query: String = "",
    val filters: List<JsonElement> = emptyList(),
)

@Serializable
data class MangaRequest(
    val source: String,
    val manga: MangaData,
)

@Serializable
data class PagesRequest(
    val source: String,
    val chapter: ChapterData,
)

@Serializable
data class ImageRequest(
    val source: String,
    val page: PageData,
)

@Serializable
data class SettingRequest(
    val source: String,
    val key: String,
    val value: JsonElement,
)

@Serializable
data class MangaList(
    val manga: List<MangaData>,
    val hasNextPage: Boolean,
)

fun MangasPage.toData() = MangaList(mangas.map { it.toData() }, hasNextPage)

@Serializable
data class MangaDetails(
    val manga: MangaData,
    val chapters: List<ChapterData>,
)

/** [status] is one of the numbers in [SManga]. [memo] is only for the extension. */
@Serializable
data class MangaData(
    val url: String,
    val title: String,
    val coverUrl: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val status: Int = SManga.UNKNOWN,
    val memo: JsonObject = JsonObject(emptyMap()),
) {
    fun toSource() =
        SManga.create().also {
            it.url = url
            it.title = title
            it.thumbnail_url = coverUrl
            it.author = author
            it.artist = artist
            it.description = description
            it.genre = genres.joinToString(", ").ifEmpty { null }
            it.status = status
            it.memo = memo
        }
}

fun SManga.toData() =
    MangaData(
        url = url,
        title = title,
        coverUrl = thumbnail_url,
        author = author,
        artist = artist,
        description = description,
        genres = getGenres().orEmpty(),
        status = status,
        memo = memo,
    )

/** [number] is negative when unknown. [uploadedAt] is in milliseconds since 1970, or 0. */
@Serializable
data class ChapterData(
    val url: String,
    val name: String,
    val number: Float = -1f,
    val scanlator: String? = null,
    val uploadedAt: Long = 0,
    val memo: JsonObject = JsonObject(emptyMap()),
) {
    fun toSource() =
        SChapter.create().also {
            it.url = url
            it.name = name
            it.chapter_number = number
            it.scanlator = scanlator
            it.date_upload = uploadedAt
            it.memo = memo
        }
}

fun SChapter.toData() =
    ChapterData(
        url = url,
        name = name,
        number = chapter_number,
        scanlator = scanlator,
        uploadedAt = date_upload,
        memo = memo,
    )

/** Some sources find [imageUrl] only when the image is asked for. */
@Serializable
data class PageData(
    val index: Int,
    val url: String = "",
    val imageUrl: String? = null,
) {
    fun toSource() = Page(index, url, imageUrl)
}

fun Page.toData() = PageData(index, url, imageUrl)

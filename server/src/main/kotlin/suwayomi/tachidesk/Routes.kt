package suwayomi.tachidesk

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.chapter.ChapterRecognition
import eu.kanade.tachiyomi.util.chapter.ChapterSanitizer.sanitize
import suwayomi.tachidesk.manga.impl.util.storage.ImageUtil
import suwayomi.tachidesk.server.generated.BuildConfig

/** Everything the server can do. Each call is safe to send twice. */
fun routes(extensions: Extensions): Map<String, Route> {
    fun website(id: String): HttpSource =
        extensions.source(id) as? HttpSource ?: throw CallException(400, "Source \"$id\" is not a website")

    return mapOf(
        "GET /version" to { _ -> respond(mapOf("version" to BuildConfig.VERSION)) },
        "GET /extensions" to { _ -> respond(extensions.installed) },
        "POST /extensions" to { request ->
            val (url, signingKey) = request.read<InstallRequest>()
            respond(extensions.install(url, signingKey))
        },
        "DELETE /extensions" to { request ->
            extensions.remove(request["package"])
            respond(extensions.installed)
        },
        "GET /popular" to { request ->
            respond(extensions.source(request["source"]).getPopularManga(request.int("page")).toData())
        },
        "GET /latest" to { request ->
            respond(extensions.source(request["source"]).getLatestUpdates(request.int("page")).toData())
        },
        "GET /filters" to { request ->
            respond(extensions.source(request["source"]).getFilterList().map { it.toJson() })
        },
        "POST /search" to { request ->
            val search = request.read<SearchRequest>()
            val source = extensions.source(search.source)
            val filters = source.getFilterList()
            filters.setStates(search.filters)
            respond(source.getSearchManga(search.page, search.query, filters).toData())
        },
        "POST /manga" to { request ->
            val (source, manga) = request.read<MangaRequest>()
            respond(details(extensions.source(source), manga))
        },
        "POST /pages" to { request ->
            val (source, chapter) = request.read<PagesRequest>()
            respond(extensions.source(source).getPageList(chapter.toSource()).map { it.toData() })
        },
        "POST /image" to { request ->
            val (id, data) = request.read<ImageRequest>()
            val source = website(id)
            val page = data.toSource()
            if (page.imageUrl.isNullOrEmpty()) page.imageUrl = source.getImageUrl(page)
            image(source.getImage(page))
        },
        "GET /cover" to { request ->
            val source = website(request["source"])
            image(source.client.newCall(GET(request["url"], source.headers)).awaitSuccess())
        },
        "GET /settings" to { request -> respond(settings(extensions.source(request["source"]))) },
        "POST /settings" to { request ->
            val (id, key, value) = request.read<SettingRequest>()
            changeSetting(extensions.source(id), key, value)
            // Sources often read their settings only once, when they are created
            extensions.reload(id)
            respond(settings(extensions.source(id)))
        },
    )
}

/** Fetches what the source knows about [manga], and its chapters, newest first. */
private suspend fun details(
    source: Source,
    manga: MangaData,
): MangaDetails {
    val update = source.getMangaUpdate(manga.toSource(), emptyList(), fetchDetails = true, fetchChapters = true)
    // Sources leave out what they expect the app to know already
    val details = update.manga
    val url = manga.url
    val title = attempt { details.title }?.ifBlank { null } ?: manga.title
    details.url = url
    details.title = title
    if (details.thumbnail_url.isNullOrEmpty()) details.thumbnail_url = manga.coverUrl

    val chapters =
        update.chapters.distinctBy { it.url }.onEach {
            (source as? HttpSource)?.prepareNewChapter(it, details)
            it.chapter_number =
                ChapterRecognition.parseChapterNumber(title, it.name, it.chapter_number.toDouble()).toFloat()
            it.name = it.name.sanitize(title)
            it.scanlator = it.scanlator?.trim()?.ifEmpty { null }
        }
    return MangaDetails(details.toData(), chapters.map { it.toData() })
}

/** [SManga.title] throws when the source hasn't set it. */
private fun <T> attempt(read: () -> T): T? =
    try {
        read()
    } catch (_: UninitializedPropertyAccessException) {
        null
    }

private fun image(response: okhttp3.Response): Response {
    val type = response.header("Content-Type")
    val bytes = response.use { it.body.bytes() }
    // Sites sometimes give the wrong type, so the content counts first
    return Response(bytes, ImageUtil.findImageType(bytes.inputStream())?.mime ?: type ?: "application/octet-stream")
}

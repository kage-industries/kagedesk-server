package suwayomi.tachidesk

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import suwayomi.tachidesk.manga.impl.util.ChildFirstURLClassLoader
import java.net.URLClassLoader
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.moveTo
import kotlin.io.path.outputStream
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** An installed extension. [className] is the class that creates its [sources]. */
@Serializable
data class Extension(
    val packageName: String,
    val name: String,
    val versionName: String,
    val versionCode: Int,
    val className: String,
    val sources: List<SourceData>,
)

/** One site in one language. [id] is text, because it is too long for a number in JSON. */
@Serializable
data class SourceData(
    val id: String,
    val name: String,
    val language: String,
    val homeUrl: String?,
    val supportsLatest: Boolean,
    val hasSettings: Boolean,
)

/**
 * The installed extensions. Each is one jar in [folder], next to the list `installed.json`.
 * An extension is loaded when one of its sources is first used.
 */
class Extensions(
    private val folder: Path,
    private val client: OkHttpClient,
) {
    private class Loaded(
        val loader: URLClassLoader,
        var sources: Map<String, Source>,
    )

    private val list = folder.createDirectories() / "installed.json"
    private val loaded = mutableMapOf<String, Loaded>()

    @Volatile
    var installed: List<Extension> = if (list.exists()) json.decodeFromString(list.readText()) else emptyList()
        private set

    /** Returns the source with this [id], and loads its extension if needed. */
    @Synchronized
    fun source(id: String): Source {
        val extension = find(id)
        val sources =
            loaded
                .getOrPut(extension.packageName) {
                    val loader = ChildFirstURLClassLoader(arrayOf(jar(extension.packageName).toUri().toURL()))
                    Loaded(loader, createSources(loader, extension.className))
                }.sources
        return sources[id] ?: throw noSource(id)
    }

    /** Creates the sources of an extension again. */
    @Synchronized
    fun reload(id: String) {
        val extension = find(id)
        loaded[extension.packageName]?.let { it.sources = createSources(it.loader, extension.className) }
    }

    /**
     * Installs the extension at [url], or replaces the installed one. It can do everything Kage can,
     * so one that isn't signed with [signingKey] is refused.
     */
    suspend fun install(
        url: String,
        signingKey: String,
    ): Extension {
        val jar = createTempFile(folder, "install", ".jar")
        try {
            client.newCall(GET(url)).awaitSuccess().use { response ->
                jar.outputStream().use { response.body.byteStream().copyTo(it) }
            }
            val info = readExtension(jar, signingKey)

            // Loaded once here, so a broken extension never replaces a working one
            val sources =
                ChildFirstURLClassLoader(arrayOf(jar.toUri().toURL())).use { loader ->
                    createSources(loader, info.className).values.map { it.toData() }
                }
            val extension = info.copy(sources = sources)
            add(extension, jar)
            return extension
        } finally {
            jar.deleteIfExists()
        }
    }

    @Synchronized
    private fun add(
        extension: Extension,
        jar: Path,
    ) {
        unload(extension.packageName)
        jar.moveTo(jar(extension.packageName), ATOMIC_MOVE)
        save(installed.filter { it.packageName != extension.packageName } + extension)
    }

    /** Does nothing if the extension isn't installed. */
    @Synchronized
    fun remove(packageName: String) {
        if (installed.none { it.packageName == packageName }) return
        unload(packageName)
        save(installed.filter { it.packageName != packageName })
        jar(packageName).deleteIfExists()
    }

    private fun find(id: String): Extension = installed.find { extension -> extension.sources.any { it.id == id } } ?: throw noSource(id)

    private fun noSource(id: String) = CallException(404, "No installed source \"$id\"")

    private fun jar(packageName: String): Path = folder / "$packageName.jar"

    private fun unload(packageName: String) {
        loaded.remove(packageName)?.loader?.close()
    }

    /** Renamed at the end, so a crash never leaves half a list. */
    private fun save(extensions: List<Extension>) {
        val partial = folder / "installed.json.partial"
        partial.writeText(json.encodeToString(extensions))
        partial.moveTo(list, ATOMIC_MOVE)
        installed = extensions
    }

    private fun createSources(
        loader: ClassLoader,
        className: String,
    ): Map<String, Source> {
        val main = Class.forName(className, false, loader).getDeclaredConstructor().newInstance()
        val sources =
            when (main) {
                is Source -> listOf(main)
                is SourceFactory -> main.createSources()
                else -> error("\"$className\" is not a source")
            }
        return sources.associateBy { "${it.id}" }
    }
}

private fun Source.toData() =
    SourceData(
        id = "$id",
        name = name,
        language = lang,
        homeUrl = runCatching { (this as? HttpSource)?.baseUrl }.getOrNull(),
        supportsLatest = supportsLatest,
        hasSettings = this is ConfigurableSource,
    )

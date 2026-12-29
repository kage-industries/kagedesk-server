package suwayomi.tachidesk

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.util.lang.Hash
import org.w3c.dom.Element
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarFile
import javax.xml.parsers.DocumentBuilderFactory

private const val FEATURE = "tachiyomi.extension"
private const val SOURCE_CLASS = "tachiyomi.extension.class"
private const val NAME = "tachiyomix.name"

// The versions of Tachiyomi's extension library that work here
private val LIBRARY = 1.3..1.6

/**
 * Reads an extension that isn't installed yet, without running any of it. Its sources are not known
 * then. Fails unless every file in [jar] is unchanged and signed with the certificate that has the
 * SHA-256 fingerprint [signingKey].
 */
fun readExtension(
    jar: Path,
    signingKey: String,
): Extension =
    JarFile(jar.toFile()).use { file ->
        val isSigned =
            try {
                file.entries().toList().filterNot { it.isDirectory || it.isSignature() }.all { entry ->
                    // Java checks a file while reading it, and knows who signed it only afterwards
                    file.getInputStream(entry).use { it.copyTo(java.io.OutputStream.nullOutputStream()) }
                    entry.certificates.orEmpty().any { Hash.sha256(it.encoded).equals(signingKey, ignoreCase = true) }
                }
            } catch (_: SecurityException) {
                false
            }
        check(isSigned) { "The extension is not signed by its repository" }

        val manifest = checkNotNull(file.getEntry("AndroidManifest.xml")) { "This is not a Tachiyomi extension" }
        val document =
            file.getInputStream(manifest).use {
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it)
            }

        fun tags(name: String): List<Element> =
            document.getElementsByTagName(name).let { tags -> (0..<tags.length).map { tags.item(it) as Element } }

        check(tags("uses-feature").any { it.getAttribute("android:name") == FEATURE }) {
            "This is not a Tachiyomi extension"
        }
        val packageName = document.documentElement.getAttribute("package")
        val versionName = document.documentElement.getAttribute("android:versionName")
        val library = versionName.substringBeforeLast('.').toDouble()
        check(library in LIBRARY) { "The extension needs library $library, but only $LIBRARY work" }

        val metadata = tags("meta-data").associate { it.getAttribute("android:name") to it.getAttribute("android:value") }
        val className = checkNotNull(metadata[SOURCE_CLASS]) { "The extension names no source" }.trim()
        Extension(
            packageName = packageName,
            name =
                metadata[NAME]
                    ?: tags("application").single().getAttribute("android:label").substringAfter("Tachiyomi: "),
            versionName = versionName,
            versionCode = document.documentElement.getAttribute("android:versionCode").toInt(),
            className = if (className.startsWith(".")) packageName + className else className,
            sources = emptyList(),
        )
    }

/** The files that hold the signature can't be signed themselves. */
private fun JarEntry.isSignature() = Regex("META-INF/([^/]+\\.(SF|RSA|DSA|EC)|MANIFEST\\.MF)").matches(name)

package suwayomi.tachidesk

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.util.lang.Hash
import jdk.security.jarsigner.JarSigner
import org.junit.jupiter.api.io.TempDir
import java.nio.file.FileSystems
import java.nio.file.Path
import java.security.KeyStore
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.Path
import kotlin.io.path.div
import kotlin.io.path.inputStream
import kotlin.io.path.outputStream
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ExtensionFileTest {
    @TempDir
    lateinit var folder: Path

    private val manifest =
        """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android"
            package="com.example" android:versionCode="7" android:versionName="1.6.7">
            <uses-feature android:name="tachiyomi.extension" />
            <application android:label="Tachiyomi: Example">
                <meta-data android:name="tachiyomi.extension.class" android:value=".Main" />
            </application>
        </manifest>
        """.trimIndent()

    @Test
    fun `reads an extension that is signed by its repository`() {
        val (jar, key) = sign(jar(manifest))
        assertEquals(Extension("com.example", "Example", "1.6.7", 7, "com.example.Main", emptyList()), readExtension(jar, key))
    }

    @Test
    fun `refuses an extension with another signature`() {
        val (jar, key) = sign(jar(manifest))
        assertRefused(jar, "0".repeat(64))
        assertRefused(jar(manifest), key)
    }

    @Test
    fun `refuses an extension that was changed after signing`() {
        val (jar, key) = sign(jar(manifest))
        FileSystems.newFileSystem(jar).use { it.getPath("Main.class").writeText("changed") }
        assertRefused(jar, key)
    }

    @Test
    fun `refuses an extension with a file added after signing`() {
        for (name in listOf("Added.class", "META-INF/added.txt")) {
            val (jar, key) = sign(jar(manifest))
            FileSystems.newFileSystem(jar).use { it.getPath(name).writeText("added") }
            assertRefused(jar, key)
        }
    }

    @Test
    fun `refuses an extension for a newer library`() {
        val (jar, key) = sign(jar(manifest.replace("1.6.7", "1.7.1")))
        assertFailsWith<IllegalStateException> { readExtension(jar, key) }
    }

    private fun assertRefused(
        jar: Path,
        key: String,
    ) {
        val error = assertFailsWith<IllegalStateException> { readExtension(jar, key) }
        assertEquals("The extension is not signed by its repository", error.message)
    }

    private fun jar(manifest: String): Path {
        val jar = folder / "unsigned.jar"
        ZipOutputStream(jar.outputStream()).use { zip ->
            for ((name, text) in mapOf("AndroidManifest.xml" to manifest, "Main.class" to "code")) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
        return jar
    }

    /** Returns the signed copy of [jar] and the fingerprint of the certificate. */
    private fun sign(jar: Path): Pair<Path, String> {
        val signed = folder / "signed.jar"
        ZipFile(jar.toFile()).use { input ->
            signed.outputStream().use { JarSigner.Builder(entry).build().sign(input, it) }
        }
        return signed to Hash.sha256(entry.certificate.encoded)
    }

    companion object {
        private val entry: KeyStore.PrivateKeyEntry by lazy {
            val store = Path(System.getProperty("java.io.tmpdir"), "suwayomi-test-${System.nanoTime()}.p12")
            val keytool = Path(System.getProperty("java.home"), "bin", "keytool").toString()
            val arguments = "-genkeypair -alias test -keyalg RSA -dname CN=test -storepass secret -storetype PKCS12 -keystore"
            check(ProcessBuilder(listOf(keytool) + arguments.split(" ") + store.toString()).start().waitFor() == 0)
            val password = "secret".toCharArray()
            val keys = KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, password) } }
            store.toFile().delete()
            keys.getEntry("test", KeyStore.PasswordProtection(password)) as KeyStore.PrivateKeyEntry
        }
    }
}

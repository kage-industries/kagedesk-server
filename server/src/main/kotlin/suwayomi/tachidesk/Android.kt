package suwayomi.tachidesk

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import android.os.Looper
import eu.kanade.tachiyomi.App
import eu.kanade.tachiyomi.createAppModule
import eu.kanade.tachiyomi.network.NetworkHelper
import io.github.oshai.kotlinlogging.KotlinLogging
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.koin.core.context.startKoin
import org.koin.dsl.module
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import xyz.nulldev.androidcompat.AndroidCompat
import xyz.nulldev.androidcompat.AndroidCompatInitializer
import xyz.nulldev.androidcompat.androidCompatModule
import xyz.nulldev.androidcompat.webkit.CefHelper
import xyz.nulldev.androidcompat.webkit.KcefWebViewProvider
import xyz.nulldev.ts.config.configManagerModule
import java.security.Security
import java.util.Locale
import kotlin.concurrent.thread

/** Sets up the imitation of Android and Tachiyomi that extensions run in. */
fun startAndroid() {
    // An extension can fail on a thread of its own
    Thread.setDefaultUncaughtExceptionHandler { _, error ->
        KotlinLogging.logger {}.error(error) { "unhandled exception" }
    }

    // The ids of sources depend on String.lowercase(), which differs between languages
    Locale.setDefault(Locale.ENGLISH)

    // AES/CBC/PKCS7Padding Cypher provider for zh.copymanga
    Security.addProvider(BouncyCastleProvider())

    thread(name = "main-loop", isDaemon = true) {
        @Suppress("DEPRECATION")
        Looper.prepareMainLooper()
        Looper.loop()
    }

    val app = App()
    startKoin {
        modules(
            createAppModule(app),
            androidCompatModule(),
            configManagerModule(),
            module {
                single<KcefWebViewProvider.InitBrowserHandler> {
                    object : KcefWebViewProvider.InitBrowserHandler {
                        override fun init(provider: KcefWebViewProvider) = Unit
                    }
                }
            },
        )
    }
    AndroidCompatInitializer().init()
    AndroidCompat().startApp(app)

    // There is no built-in browser. Without this, an extension that opens a WebView would wait forever
    CefHelper.cefApp.value = Result.failure(CefHelper.CefException("There is no built-in browser"))

    System.setProperty("http.agent", Injekt.get<NetworkHelper>().defaultUserAgentProvider())
}

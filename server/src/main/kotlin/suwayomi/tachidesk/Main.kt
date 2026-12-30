package suwayomi.tachidesk

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.network.NetworkHelper
import io.github.oshai.kotlinlogging.KotlinLogging
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import xyz.nulldev.ts.config.ApplicationRootDir
import kotlin.io.path.Path

/** Starts the server and returns when it is ready. It keeps running on its own threads. */
fun main() {
    val port = setting("port").toInt()
    startAndroid()
    System.getProperty("suwayomi.sentryDsn")?.let { startReports(it, System.getProperty("suwayomi.environment")) }
    val extensions = Extensions(Path(ApplicationRootDir, "extensions"), Injekt.get<NetworkHelper>().client)
    startHttp(port, setting("password"), routes(extensions))
    KotlinLogging.logger {}.info { "Ready on port $port" }
}

/** A setting, given to Java as `-Dsuwayomi.<name>=<value>`. */
private fun setting(name: String): String = requireNotNull(System.getProperty("suwayomi.$name")) { "Missing setting \"suwayomi.$name\"" }

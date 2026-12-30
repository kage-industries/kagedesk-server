package suwayomi.tachidesk

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.network.HttpException
import io.sentry.Sentry
import io.sentry.SentryOptions
import suwayomi.tachidesk.server.generated.BuildConfig
import java.io.IOException

/**
 * Reports bugs to the Sentry project at [dsn], also those that nobody catches. Without this, nothing
 * is sent.
 */
fun startReports(
    dsn: String,
    environment: String?,
) = Sentry.init { options ->
    options.dsn = dsn
    options.environment = environment
    options.release = "kagedesk-server@${BuildConfig.VERSION}"
    // This would be the name of the device
    options.isAttachServerName = false
    options.beforeSend =
        SentryOptions.BeforeSendCallback { event, _ ->
            event.takeUnless { event.throwable?.isSiteFailure() == true }
        }
}

/** Reports what went wrong in the call [name], as part of what the user did in Kage. */
fun report(
    error: Throwable,
    name: String,
    trace: String?,
) {
    Sentry.pushIsolationScope().use {
        Sentry.continueTrace(trace, null)
        Sentry.configureScope { it.setTransaction(name) }
        Sentry.captureException(error)
    }
}

/** Whether a site can't be reached or refuses a request, or there is no internet. That is no bug. */
fun Throwable.isSiteFailure(): Boolean {
    val cause = cause
    return when {
        this is HttpException -> true

        // OkHttp only lets an IOException through, so other errors are wrapped in one
        javaClass == IOException::class.java && cause != null -> cause.isSiteFailure()

        else -> this is IOException
    }
}

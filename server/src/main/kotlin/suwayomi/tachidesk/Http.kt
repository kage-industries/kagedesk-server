package suwayomi.tachidesk

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.Executors

private val logger = KotlinLogging.logger {}

val json =
    Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

/** An error that the caller can do something about, unlike one of the server or of a site. */
class CallException(
    val status: Int,
    message: String,
) : Exception(message)

/** What a route gets to see of a request. */
class Request(
    private val query: Map<String, String>,
    val body: String,
) {
    operator fun get(name: String): String = query[name] ?: throw CallException(400, "Missing \"$name\"")

    fun int(name: String): Int = get(name).toIntOrNull() ?: throw CallException(400, "\"$name\" is not a number")

    inline fun <reified T> read(): T =
        try {
            json.decodeFromString<T>(body)
        } catch (error: IllegalArgumentException) {
            throw CallException(400, "Can't read the request, ${error.message}")
        }
}

class Response(
    val bytes: ByteArray,
    val type: String,
)

inline fun <reified T> respond(value: T) = Response(json.encodeToString(value).toByteArray(), "application/json")

typealias Route = suspend (Request) -> Response

/**
 * Serves [routes], whose keys look like `GET /version`. Only this device can connect. Other apps
 * can too, so every request needs the header `Authorization: Bearer <password>`.
 *
 * The status is 4xx when the request is wrong, 502 when a site fails, and 500 for a bug, which is reported.
 */
fun startHttp(
    port: Int,
    password: String,
    routes: Map<String, Route>,
): HttpServer {
    // Java would otherwise hold back the end of each answer for up to 40 ms
    System.setProperty("sun.net.httpserver.nodelay", "true")
    val login = "Bearer $password".toByteArray()
    val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0)
    server.executor = Executors.newCachedThreadPool()
    server.createContext("/") { exchange ->
        exchange.use {
            val header =
                exchange.requestHeaders
                    .getFirst("Authorization")
                    .orEmpty()
                    .toByteArray()
            if (MessageDigest.isEqual(header, login)) {
                answer(exchange, routes)
            } else {
                exchange.sendResponseHeaders(401, -1)
            }
        }
    }
    server.start()
    return server
}

private fun answer(
    exchange: HttpExchange,
    routes: Map<String, Route>,
) {
    val name = "${exchange.requestMethod} ${exchange.requestURI.path}"
    var status = 200
    val response =
        try {
            val route = routes[name] ?: throw CallException(404, "There is no \"$name\"")
            val request = Request(parseQuery(exchange.requestURI.rawQuery), exchange.requestBody.reader().readText())
            runBlocking { route(request) }
        } catch (error: CallException) {
            status = error.status
            respond(mapOf("error" to error.message))
        } catch (error: Throwable) {
            // Also errors such as NoClassDefFoundError, which a broken extension can cause
            logger.error(error) { "\"$name\" failed" }
            if (error.isSiteFailure()) {
                status = 502
            } else {
                status = 500
                report(error, name, exchange.requestHeaders.getFirst("sentry-trace"))
            }
            respond(mapOf("error" to (error.message ?: error.toString())))
        }
    exchange.responseHeaders.set("Content-Type", response.type)
    exchange.sendResponseHeaders(
        status,
        response.bytes.size
            .toLong()
            .takeIf { it > 0 } ?: -1,
    )
    exchange.responseBody.write(response.bytes)
}

private fun parseQuery(query: String?): Map<String, String> =
    query.orEmpty().split("&").filter { it.isNotEmpty() }.associate {
        URLDecoder.decode(it.substringBefore("="), Charsets.UTF_8) to
            URLDecoder.decode(it.substringAfter("=", ""), Charsets.UTF_8)
    }

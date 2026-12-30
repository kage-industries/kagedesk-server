package suwayomi.tachidesk

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import io.sentry.Sentry
import io.sentry.SentryEvent
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import org.junit.jupiter.api.AfterAll
import java.io.IOException
import java.net.URI
import java.net.UnknownHostException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerTest {
    @Test
    fun `refuses a request without the right password`() {
        assertEquals(401, send("GET", "/hello?name=a", login = null).statusCode())
        assertEquals(401, send("GET", "/hello?name=a", login = "Bearer other").statusCode())
        assertEquals(401, send("GET", "/unknown", login = null).statusCode())
    }

    @Test
    fun `answers a request`() {
        val response = send("GET", "/hello?name=a%26b+c")
        assertEquals(200, response.statusCode())
        assertEquals("application/json", response.headers().firstValue("Content-Type").get())
        assertEquals("""{"hello":"a&b c"}""", response.body())
    }

    @Test
    fun `explains what is wrong`() {
        assertEquals("""{"error":"Missing \"name\""}""", send("GET", "/hello").body())
        assertEquals(400, send("GET", "/hello").statusCode())
        assertEquals(400, send("POST", "/read", body = "{}").statusCode())
        assertEquals(404, send("POST", "/hello?name=a").statusCode())
        // A broken extension can lack a class
        assertEquals("""{"error":"Some/Class"}""", send("GET", "/broken").body())
        assertEquals(500, send("GET", "/broken").statusCode())
    }

    @Test
    fun `tells a failing site from a bug`() {
        assertEquals(502, send("GET", "/offline").statusCode())
        assertTrue(HttpException(403).isSiteFailure())
        assertTrue(IOException(UnknownHostException("example.com")).isSiteFailure())
        assertTrue(IOException(HttpException(503)).isSiteFailure())
        assertFalse(IOException(NullPointerException()).isSiteFailure())
        assertFalse(IllegalStateException().isSiteFailure())
    }

    @Test
    fun `reports a bug with the trace of Kage, but not a failing site`() {
        val events = CopyOnWriteArrayList<SentryEvent>()
        Sentry.init { options ->
            options.dsn = "https://key@example.com/1"
            options.setBeforeSend { event, _ ->
                events.add(event)
                null
            }
        }
        try {
            send("GET", "/offline")
            send("GET", "/hello")
            send("GET", "/broken", trace = "0123456789abcdef0123456789abcdef-0123456789abcdef")
            // An extension can also fail on a thread of its own
            thread { throw IllegalStateException("Alone") }.join()
        } finally {
            Sentry.close()
        }
        val (event, alone) = events
        assertEquals(2, events.size)
        assertEquals("Alone", alone.throwable?.message)
        assertEquals("GET /broken", event.transaction)
        assertTrue(event.throwable is NoClassDefFoundError)
        assertEquals(
            "0123456789abcdef0123456789abcdef",
            event.contexts.trace
                ?.traceId
                .toString(),
        )
    }

    private class Box(
        name: String,
    ) : Filter.CheckBox(name)

    private val filters =
        FilterList(
            Filter.Header("Notes"),
            object : Filter.Select<String>("Type", arrayOf("Any", "Manga")) {},
            object : Filter.Text("Author") {},
            object : Filter.TriState("Finished") {},
            object : Filter.Sort("Order", arrayOf("Name", "Date")) {},
            object : Filter.Group<Box>("Genres", listOf(Box("Action"), Box("Drama"))) {},
        )

    @Test
    fun `changes filters`() {
        filters.setStates(states("""[null, 1, "Someone", 2, {"index": 1, "ascending": true}, [false, true]]"""))
        assertEquals(
            json.parseToJsonElement(
                """
                [
                    {"name": "Notes", "type": "Header"},
                    {"name": "Type", "type": "Select", "state": 1, "values": ["Any", "Manga"]},
                    {"name": "Author", "type": "Text", "state": "Someone"},
                    {"name": "Finished", "type": "TriState", "state": 2},
                    {"name": "Order", "type": "Sort", "state": {"index": 1, "ascending": true}, "values": ["Name", "Date"]},
                    {
                        "name": "Genres", "type": "Group", "state": [
                            {"name": "Action", "type": "CheckBox", "state": false},
                            {"name": "Drama", "type": "CheckBox", "state": true}
                        ]
                    }
                ]
                """,
            ),
            JsonArray(filters.map { it.toJson() }),
        )
    }

    @Test
    fun `refuses filters that don't fit`() {
        assertFailsWith<CallException> { filters.setStates(states("[1]")) }
        assertFailsWith<CallException> { filters.setStates(states("""[null, "x", "", 0, null, [false, true]]""")) }
        assertFailsWith<CallException> { filters.setStates(states("""[null, 0, "", 0, {"index": 1}, [false, true]]""")) }
        assertFailsWith<CallException> { filters.setStates(states("""[null, 0, "", 0, null, 3]""")) }
        assertFailsWith<CallException> { filters.setStates(states("""[null, 0, "", 0, null, ["x", true]]""")) }
    }

    private fun states(text: String) = json.parseToJsonElement(text).jsonArray

    companion object {
        private val server =
            startHttp(
                0,
                "secret",
                mapOf(
                    "GET /hello" to { request -> respond(mapOf("hello" to request["name"])) },
                    "GET /offline" to { _ -> throw UnknownHostException("example.com") },
                    "GET /broken" to { _ -> throw NoClassDefFoundError("Some/Class") },
                    "POST /read" to { request -> respond(request.read<InstallRequest>()) },
                ),
            )

        @AfterAll
        @JvmStatic
        fun stop() = server.stop(0)

        private fun send(
            method: String,
            path: String,
            login: String? = "Bearer secret",
            body: String = "",
            trace: String? = null,
        ): HttpResponse<String> {
            val request =
                HttpRequest
                    .newBuilder(URI("http://127.0.0.1:${server.address.port}$path"))
                    .method(method, HttpRequest.BodyPublishers.ofString(body))
            login?.let { request.header("Authorization", it) }
            trace?.let { request.header("sentry-trace", it) }
            return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString())
        }
    }
}

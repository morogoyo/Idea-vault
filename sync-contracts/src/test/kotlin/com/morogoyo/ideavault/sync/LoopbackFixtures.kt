package com.morogoyo.ideavault.sync

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap

class LoopbackS3Server(
    private val bucket: String,
) : AutoCloseable {
    private val objects = ConcurrentHashMap<String, ByteArray>()
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    val endpoint: String

    init {
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
        endpoint = "http://127.0.0.1:${server.address.port}"
    }

    fun stored(path: String): ByteArray? = objects[path]

    fun paths(): Set<String> = objects.keys.toSet()

    private fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path.trimStart('/')
        val query = exchange.requestURI.query.orEmpty()
        val method = exchange.requestMethod.uppercase()
        try {
            when {
                method == "GET" && query.contains("list-type=2") -> {
                    val prefix = query.split('&')
                        .firstOrNull { it.startsWith("prefix=") }
                        ?.substringAfter("=")
                        ?.let { java.net.URLDecoder.decode(it, Charsets.UTF_8) }
                        .orEmpty()
                    val keys = objects.keys.filter { it.startsWith(prefix) }.sorted()
                    val token = query.split('&')
                        .firstOrNull { it.startsWith("continuation-token=") }
                        ?.substringAfter("=")
                        ?.let { java.net.URLDecoder.decode(it, Charsets.UTF_8) }
                    val start = token?.toIntOrNull() ?: 0
                    val pageSize = 1000
                    val page = keys.drop(start).take(pageSize)
                    val next = start + page.size
                    val truncated = next < keys.size
                    val xml = buildString {
                        append("<ListBucketResult>")
                        append("<IsTruncated>$truncated</IsTruncated>")
                        if (truncated) append("<NextContinuationToken>$next</NextContinuationToken>")
                        page.forEach { append("<Contents><Key>$it</Key></Contents>") }
                        append("</ListBucketResult>")
                    }
                    respond(exchange, 200, xml.toByteArray())
                }
                path.startsWith("$bucket/") -> {
                    val key = path.removePrefix("$bucket/")
                    when (method) {
                        "PUT" -> {
                            objects[key] = exchange.requestBody.readBytes()
                            respond(exchange, 200, ByteArray(0))
                        }
                        "GET" -> {
                            val body = objects[key]
                            if (body == null) respond(exchange, 404, ByteArray(0)) else respond(exchange, 200, body)
                        }
                        "HEAD" -> {
                            if (objects.containsKey(key)) respond(exchange, 200, ByteArray(0), writeBody = false)
                            else respond(exchange, 404, ByteArray(0), writeBody = false)
                        }
                        "DELETE" -> {
                            objects.remove(key)
                            respond(exchange, 204, ByteArray(0))
                        }
                        else -> respond(exchange, 405, ByteArray(0))
                    }
                }
                else -> respond(exchange, 404, ByteArray(0))
            }
        } catch (_: Exception) {
            respond(exchange, 500, ByteArray(0))
        }
    }

    override fun close() {
        server.stop(0)
    }
}

class LoopbackWebDavServer(
    private val basePath: String = "",
) : AutoCloseable {
    private val objects = ConcurrentHashMap<String, ByteArray>()
    private val collections = ConcurrentHashMap.newKeySet<String>().apply { add("") }
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val endpoint: String
    private val normalizedBase = basePath.trim('/').let { if (it.isEmpty()) "" else "/$it" }

    init {
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
        endpoint = "http://127.0.0.1:${server.address.port}$normalizedBase"
    }

    fun stored(path: String): ByteArray? = objects[path.trimStart('/')]

    private fun handle(exchange: HttpExchange) {
        val raw = exchange.requestURI.path
        val path = raw.removePrefix(normalizedBase).trimStart('/')
        val method = exchange.requestMethod.uppercase()
        try {
            when (method) {
                "MKCOL" -> {
                    collections += path.trimEnd('/')
                    respond(exchange, 201, ByteArray(0))
                }
                "PUT" -> {
                    objects[path] = exchange.requestBody.readBytes()
                    respond(exchange, 201, ByteArray(0))
                }
                "GET" -> {
                    val body = objects[path]
                    if (body == null) respond(exchange, 404, ByteArray(0)) else respond(exchange, 200, body)
                }
                "HEAD" -> {
                    if (objects.containsKey(path)) respond(exchange, 200, ByteArray(0), writeBody = false)
                    else respond(exchange, 404, ByteArray(0), writeBody = false)
                }
                "DELETE" -> {
                    objects.remove(path)
                    respond(exchange, 204, ByteArray(0))
                }
                "PROPFIND" -> {
                    val prefix = path.trimEnd('/')
                    val hrefs = mutableListOf<String>()
                    hrefs += "$normalizedBase/$prefix/"
                    collections.filter { it.startsWith(prefix) && it != prefix }.forEach { hrefs += "$normalizedBase/$it/" }
                    objects.keys.filter { key ->
                        prefix.isEmpty() || key.startsWith(prefix)
                    }.forEach { hrefs += "$normalizedBase/$it" }
                    val xml = buildString {
                        append("""<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">""")
                        hrefs.distinct().forEach { href ->
                            append("<d:response><d:href>$href</d:href></d:response>")
                        }
                        append("</d:multistatus>")
                    }
                    respond(exchange, 207, xml.toByteArray())
                }
                else -> respond(exchange, 405, ByteArray(0))
            }
        } catch (_: Exception) {
            respond(exchange, 500, ByteArray(0))
        }
    }

    override fun close() {
        server.stop(0)
    }
}

private fun respond(exchange: HttpExchange, status: Int, body: ByteArray, writeBody: Boolean = true) {
    if (writeBody) {
        exchange.sendResponseHeaders(status, body.size.toLong())
        exchange.responseBody.use { it.write(body) }
    } else {
        exchange.sendResponseHeaders(status, -1)
        exchange.close()
    }
}

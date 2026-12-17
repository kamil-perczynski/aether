package io.aether.infra.oidc

import com.auth0.jwt.JWT
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// Stands in for the identity provider's userinfo endpoint; tests register a profile per (unique) subject
class FakeIdp {

    private val server: HttpServer = HttpServer.create(InetSocketAddress("localhost", 0), 0)
    private val profiles = ConcurrentHashMap<String, String>()
    private val userinfoCalls = ConcurrentHashMap<String, AtomicInteger>()

    val url: String
        get() = "http://localhost:${server.address.port}"

    fun start() {
        server.createContext("/oauth2/userInfo", ::handleUserinfo)
        server.start()
    }

    fun registerProfile(subject: String, userinfoJson: String) {
        profiles[subject] = userinfoJson
    }

    fun userinfoCalls(subject: String): Int {
        return userinfoCalls[subject]?.get() ?: 0
    }

    private fun handleUserinfo(exchange: HttpExchange) {
        val subject = exchange.requestHeaders.getFirst("Authorization")?.removePrefix("Bearer ")?.let { JWT.decode(it).subject }
        subject?.let { userinfoCalls.computeIfAbsent(it) { AtomicInteger() }.incrementAndGet() }
        val profile = subject?.let { profiles[it] }
        val (status, body) = if (profile == null) 401 to """{"error":"invalid_token"}""" else 200 to profile
        val bytes = body.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
}

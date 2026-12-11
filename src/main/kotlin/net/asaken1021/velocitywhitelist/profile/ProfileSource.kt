package net.asaken1021.velocitywhitelist.profile

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.asaken1021.velocitywhitelist.whitelist.parseUuid
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture

/** 名前から UUID を引く問い合わせ先 1 つ分。 */
interface ProfileSource {
    val id: String
    fun lookup(username: String): CompletableFuture<LookupResult>
}

/**
 * `GET <baseUrl><name>` で `{"id": "...", "name": "..."}` を返す Mojang 系エンドポイント。
 * 429 を受けたら Retry-After（無ければ既定値）の間は問い合わせずに即 Unavailable を返す。
 */
class HttpProfileSource(
    override val id: String,
    private val baseUrl: String,
    private val client: HttpClient,
    private val userAgent: String,
    private val requestTimeout: Duration = Duration.ofSeconds(5),
    private val defaultCooldown: Duration = Duration.ofSeconds(60),
    private val maxCooldown: Duration = Duration.ofMinutes(10),
    private val clock: Clock = Clock.systemUTC(),
) : ProfileSource {

    @Serializable
    private data class ProfileResponse(val id: String, val name: String)

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cooldownUntil: Instant = Instant.MIN

    override fun lookup(username: String): CompletableFuture<LookupResult> {
        val now = clock.instant()
        if (now.isBefore(cooldownUntil)) {
            return CompletableFuture.completedFuture(
                LookupResult.Unavailable("rate limited (retry after ${Duration.between(now, cooldownUntil).toSeconds()}s)")
            )
        }

        val request = try {
            HttpRequest.newBuilder(URI.create(baseUrl + URLEncoder.encode(username, StandardCharsets.UTF_8)))
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header("User-Agent", userAgent)
                .GET()
                .build()
        } catch (e: IllegalArgumentException) {
            return CompletableFuture.completedFuture(LookupResult.Unavailable("bad request: ${e.message}"))
        }

        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
            .thenApply<LookupResult> { handle(it) }
            .exceptionally { e -> LookupResult.Unavailable(describe(e)) }
    }

    private fun handle(response: HttpResponse<String>): LookupResult = when (val code = response.statusCode()) {
        200 -> try {
            val body = json.decodeFromString(ProfileResponse.serializer(), response.body())
            LookupResult.Found(PlayerProfile(body.name, parseUuid(body.id)))
        } catch (e: Exception) {
            LookupResult.Unavailable("unexpected response body: ${e.message}")
        }
        // 204 は旧 API の「存在しない」。400 は名前として不正。
        204, 400, 404 -> LookupResult.NotFound
        429 -> {
            val wait = response.headers().firstValue("Retry-After")
                .map { it.trim().toLongOrNull() }.orElse(null)
                ?.let { Duration.ofSeconds(it) }
                ?.coerceIn(Duration.ofSeconds(1), maxCooldown)
                ?: defaultCooldown
            cooldownUntil = clock.instant().plus(wait)
            LookupResult.Unavailable("rate limited (HTTP 429)")
        }
        else -> LookupResult.Unavailable("HTTP $code")
    }

    private fun describe(e: Throwable): String {
        val cause = if (e is java.util.concurrent.CompletionException && e.cause != null) e.cause!! else e
        return "${cause.javaClass.simpleName}: ${cause.message ?: "no message"}"
    }

    companion object {
        fun defaults(client: HttpClient, userAgent: String): List<ProfileSource> = listOf(
            HttpProfileSource("api.mojang.com", "https://api.mojang.com/users/profiles/minecraft/", client, userAgent),
            HttpProfileSource(
                "api.minecraftservices.com",
                "https://api.minecraftservices.com/minecraft/profile/lookup/name/",
                client,
                userAgent,
            ),
        )
    }
}

package net.asaken1021.velocitywhitelist.profile

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * 複数の [ProfileSource] を順に試し、レート制限や障害時は次の問い合わせ先へフォールバックする。
 * 成功結果は一定時間キャッシュして API 呼び出し回数を抑える。
 * すべて失敗した場合は [LookupResult.Unavailable] を返し、呼び出し側で更にフォールバックする。
 */
class ProfileResolver(
    private val sources: List<ProfileSource>,
    private val cacheTtl: Duration = Duration.ofHours(1),
    private val clock: Clock = Clock.systemUTC(),
) {
    private data class Cached(val profile: PlayerProfile, val expiresAt: Instant)

    private val cache = ConcurrentHashMap<String, Cached>()

    fun resolve(username: String): CompletableFuture<LookupResult> {
        val key = username.lowercase()
        cache[key]?.let { cached ->
            if (clock.instant().isBefore(cached.expiresAt)) {
                return CompletableFuture.completedFuture(LookupResult.Found(cached.profile))
            }
            cache.remove(key, cached)
        }
        return tryFrom(0, username, emptyList()).thenApply { result ->
            if (result is LookupResult.Found) {
                cache[key] = Cached(result.profile, clock.instant().plus(cacheTtl))
            }
            result
        }
    }

    private fun tryFrom(index: Int, username: String, failures: List<String>): CompletableFuture<LookupResult> {
        if (index >= sources.size) {
            return CompletableFuture.completedFuture(
                LookupResult.Unavailable(failures.joinToString("; ").ifEmpty { "no lookup source configured" })
            )
        }
        val source = sources[index]
        val attempt: CompletableFuture<LookupResult> = try {
            source.lookup(username)
        } catch (e: Exception) {
            CompletableFuture.completedFuture<LookupResult>(LookupResult.Unavailable(e.toString()))
        }
        return attempt
            .exceptionally { e -> LookupResult.Unavailable(e.toString()) as LookupResult }
            .thenCompose { result ->
                when (result) {
                    is LookupResult.Found, LookupResult.NotFound -> CompletableFuture.completedFuture(result)
                    is LookupResult.Unavailable ->
                        tryFrom(index + 1, username, failures + "${source.id}: ${result.reason}")
                }
            }
    }
}

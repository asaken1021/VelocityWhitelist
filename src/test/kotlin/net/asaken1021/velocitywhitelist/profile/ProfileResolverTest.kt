package net.asaken1021.velocitywhitelist.profile

import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ProfileResolverTest {
    private class FakeSource(override val id: String, private val result: () -> LookupResult) : ProfileSource {
        var calls = 0
        override fun lookup(username: String): CompletableFuture<LookupResult> {
            calls++
            return CompletableFuture.supplyAsync(result)
        }
    }

    private val profile = PlayerProfile("Notch", UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"))

    @Test
    fun `falls back to the next source when the first is rate limited`() {
        val first = FakeSource("a") { LookupResult.Unavailable("HTTP 429") }
        val second = FakeSource("b") { LookupResult.Found(profile) }
        val result = ProfileResolver(listOf(first, second)).resolve("notch").get()
        assertEquals(LookupResult.Found(profile), result)
        assertEquals(1, second.calls)
    }

    @Test
    fun `falls back when a source throws`() {
        val first = FakeSource("a") { throw RuntimeException("boom") }
        val second = FakeSource("b") { LookupResult.Found(profile) }
        assertEquals(LookupResult.Found(profile), ProfileResolver(listOf(first, second)).resolve("notch").get())
    }

    @Test
    fun `not found is definitive and does not hit other sources`() {
        val first = FakeSource("a") { LookupResult.NotFound }
        val second = FakeSource("b") { LookupResult.Found(profile) }
        assertEquals(LookupResult.NotFound, ProfileResolver(listOf(first, second)).resolve("x").get())
        assertEquals(0, second.calls)
    }

    @Test
    fun `reports unavailable with all reasons when every source fails`() {
        val result = ProfileResolver(
            listOf(FakeSource("a") { LookupResult.Unavailable("HTTP 429") }, FakeSource("b") { LookupResult.Unavailable("timeout") })
        ).resolve("notch").get()
        assertIs<LookupResult.Unavailable>(result)
        assertEquals("a: HTTP 429; b: timeout", result.reason)
    }

    @Test
    fun `caches successful lookups`() {
        val source = FakeSource("a") { LookupResult.Found(profile) }
        val resolver = ProfileResolver(listOf(source))
        resolver.resolve("Notch").get()
        resolver.resolve("notch").get()
        assertEquals(1, source.calls)
    }
}

package net.asaken1021.velocitywhitelist.whitelist

import org.slf4j.helpers.NOPLogger
import java.nio.file.Files
import java.util.UUID
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WhitelistStoreTest {
    private val uuid = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5")
    private fun newStore() = Files.createTempDirectory("vwl").resolve("whitelist.json")
        .let { WhitelistStore(it, NOPLogger.NOP_LOGGER).apply { loadOnStartup() } to it }

    @Test
    fun `login is allowed only for whitelisted uuid`() {
        val (store, _) = newStore()
        store.add(WhitelistEntry("Notch", uuid))
        assertTrue(store.checkLogin(uuid, "Notch"))
        assertFalse(store.checkLogin(UUID.randomUUID(), "Notch"))
    }

    @Test
    fun `pending entry is bound to uuid on first login and persisted`() {
        val (store, file) = newStore()
        assertIs<WhitelistStore.AddResult.Added>(store.add(WhitelistEntry("notch")))
        assertTrue(store.checkLogin(uuid, "Notch"))
        assertEquals(WhitelistEntry("Notch", uuid), store.entries.single())
        assertTrue(file.readText().contains(uuid.toString()))
        // 名前で束縛された後は、同名の別アカウントは入れない
        assertFalse(store.checkLogin(UUID.randomUUID(), "Notch"))
    }

    @Test
    fun `resolving a pending entry replaces it`() {
        val (store, _) = newStore()
        store.add(WhitelistEntry("notch"))
        assertIs<WhitelistStore.AddResult.Resolved>(store.add(WhitelistEntry("Notch", uuid)))
        assertEquals(1, store.entries.size)
    }

    @Test
    fun `remove by name is case insensitive`() {
        val (store, _) = newStore()
        store.add(WhitelistEntry("Notch", uuid))
        assertEquals(1, store.remove("NOTCH").size)
        assertTrue(store.entries.isEmpty())
    }

    @Test
    fun `reads legacy file format`() {
        val file = Files.createTempDirectory("vwl").resolve("whitelist.json")
        file.writeText("""{"enabled":true,"players":[{"name":"Notch","uuid":"$uuid"}]}""")
        val store = WhitelistStore(file, NOPLogger.NOP_LOGGER).apply { loadOnStartup() }
        assertTrue(store.isEnabled)
        assertTrue(store.checkLogin(uuid, "Notch"))
    }

    @Test
    fun `broken file fails closed`() {
        val file = Files.createTempDirectory("vwl").resolve("whitelist.json")
        file.writeText("{ not json")
        val store = WhitelistStore(file, NOPLogger.NOP_LOGGER).apply { loadOnStartup() }
        assertTrue(store.isEnabled)
        assertFalse(store.checkLogin(uuid, "Notch"))
        assertTrue(Files.list(file.parent).anyMatch { it.fileName.toString().startsWith("whitelist.json.broken-") })
    }
}

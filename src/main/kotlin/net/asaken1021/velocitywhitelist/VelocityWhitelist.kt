package net.asaken1021.velocitywhitelist

import com.google.inject.Inject
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent
import com.velocitypowered.api.plugin.annotation.DataDirectory
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.scheduler.ScheduledTask
import net.asaken1021.velocitywhitelist.command.WhitelistCommand
import net.asaken1021.velocitywhitelist.listener.LoginListener
import net.asaken1021.velocitywhitelist.profile.HttpProfileSource
import net.asaken1021.velocitywhitelist.profile.LookupResult
import net.asaken1021.velocitywhitelist.profile.PlayerLookup
import net.asaken1021.velocitywhitelist.profile.ProfileResolver
import net.asaken1021.velocitywhitelist.whitelist.WhitelistEntry
import net.asaken1021.velocitywhitelist.whitelist.WhitelistStore
import org.slf4j.Logger
import java.net.http.HttpClient
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit

class VelocityWhitelist @Inject constructor(
    private val server: ProxyServer,
    private val logger: Logger,
    @param:DataDirectory private val dataDirectory: Path,
) {
    private lateinit var store: WhitelistStore
    private lateinit var resolver: ProfileResolver
    private var resolveTask: ScheduledTask? = null

    @Subscribe
    fun onProxyInitialize(event: ProxyInitializeEvent) {
        store = WhitelistStore(dataDirectory.resolve("whitelist.json"), logger)
        store.loadOnStartup()

        val version = server.pluginManager.ensurePluginContainer(this).description.version.orElse("unknown")
        val httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
        resolver = ProfileResolver(HttpProfileSource.defaults(httpClient, "VelocityWhitelist/$version"))
        val lookup = PlayerLookup(server, resolver)

        server.eventManager.register(this, LoginListener(store, logger))

        val command = WhitelistCommand(server, store, lookup, logger)
        val meta = server.commandManager.metaBuilder(WhitelistCommand.NAME)
            .aliases(*WhitelistCommand.ALIASES)
            .plugin(this)
            .build()
        server.commandManager.register(meta, command.create())

        if (server.configuration.isOnlineMode) {
            resolveTask = server.scheduler.buildTask(this, Runnable { resolvePendingEntries() })
                .delay(30, TimeUnit.SECONDS)
                .repeat(15, TimeUnit.MINUTES)
                .schedule()
        }

        logger.info(
            "VelocityWhitelist enabled: whitelist is {} with {} player(s).",
            if (store.isEnabled) "ON" else "OFF", store.entries.size,
        )
    }

    @Subscribe
    fun onProxyShutdown(event: ProxyShutdownEvent) {
        resolveTask?.cancel()
    }

    /** Mojang API が使えなかったときに名前だけで登録したエントリを、API 回復後に UUID へ解決する。 */
    private fun resolvePendingEntries() {
        val pending = store.entries.filter { it.isPending }
        if (pending.isEmpty()) return
        for (entry in pending) {
            val result = try {
                resolver.resolve(entry.name).get(30, TimeUnit.SECONDS)
            } catch (e: Exception) {
                LookupResult.Unavailable(e.toString())
            }
            when (result) {
                is LookupResult.Found -> {
                    store.add(WhitelistEntry(result.profile.name, result.profile.uuid))
                    logger.info("Resolved pending whitelist entry {} -> {}", entry.name, result.profile.uuid)
                }
                LookupResult.NotFound ->
                    logger.warn("Pending whitelist entry {} does not exist according to Mojang API.", entry.name)
                is LookupResult.Unavailable -> {
                    logger.debug("Mojang API still unavailable ({}); will retry later.", result.reason)
                    return
                }
            }
        }
    }
}

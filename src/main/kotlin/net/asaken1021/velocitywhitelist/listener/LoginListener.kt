package net.asaken1021.velocitywhitelist.listener

import com.velocitypowered.api.event.ResultedEvent
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.LoginEvent
import net.asaken1021.velocitywhitelist.whitelist.WhitelistStore
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.minimessage.MiniMessage
import org.slf4j.Logger

class LoginListener(
    private val store: WhitelistStore,
    private val logger: Logger,
) {
    @Subscribe
    fun onLogin(event: LoginEvent) {
        if (!event.result.isAllowed || !store.isEnabled) return

        val player = event.player
        if (player.hasPermission(BYPASS_PERMISSION)) return
        if (store.checkLogin(player.uniqueId, player.username)) return

        logger.info("Denied {} ({}): not whitelisted", player.username, player.uniqueId)
        event.result = ResultedEvent.ComponentResult.denied(kickMessage())
    }

    private fun kickMessage(): Component = try {
        MiniMessage.miniMessage().deserialize(store.kickMessage)
    } catch (e: Exception) {
        logger.warn("Invalid kickMessage in whitelist.json: {}", e.message)
        Component.text("You are not whitelisted on this server.", NamedTextColor.RED)
    }

    companion object {
        const val BYPASS_PERMISSION = "velocitywhitelist.bypass"
    }
}

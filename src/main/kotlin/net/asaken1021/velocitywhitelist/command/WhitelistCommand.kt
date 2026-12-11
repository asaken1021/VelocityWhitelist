package net.asaken1021.velocitywhitelist.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.builder.RequiredArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.velocitypowered.api.command.BrigadierCommand
import com.velocitypowered.api.command.CommandSource
import com.velocitypowered.api.proxy.ProxyServer
import net.asaken1021.velocitywhitelist.profile.LookupResult
import net.asaken1021.velocitywhitelist.profile.PlayerLookup
import net.asaken1021.velocitywhitelist.whitelist.WhitelistEntry
import net.asaken1021.velocitywhitelist.whitelist.WhitelistStore
import net.asaken1021.velocitywhitelist.whitelist.WhitelistStore.AddResult
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.slf4j.Logger

class WhitelistCommand(
    private val server: ProxyServer,
    private val store: WhitelistStore,
    private val lookup: PlayerLookup,
    private val logger: Logger,
) {
    fun create(): BrigadierCommand {
        val root = BrigadierCommand.literalArgumentBuilder(NAME)
            .requires { it.hasPermission(PERMISSION) }
            .executes { usage(it.source); Command.SINGLE_SUCCESS }
            .then(
                literal("add").then(
                    playerArgument()
                        .suggests { _, builder ->
                            server.allPlayers
                                .filter { p -> store.entries.none { it.uuid == p.uniqueId } }
                                .map { it.username }
                                .filter { it.startsWith(builder.remainingLowerCase, ignoreCase = true) }
                                .forEach(builder::suggest)
                            builder.buildFuture()
                        }
                        .executes { add(it.source, it.player()); Command.SINGLE_SUCCESS }
                )
            )
            .then(
                literal("remove").then(
                    playerArgument()
                        .suggests { _, builder ->
                            store.entries.map { it.name }
                                .filter { it.startsWith(builder.remainingLowerCase, ignoreCase = true) }
                                .forEach(builder::suggest)
                            builder.buildFuture()
                        }
                        .executes { remove(it.source, it.player()); Command.SINGLE_SUCCESS }
                )
            )
            .then(literal("list").executes { list(it.source); Command.SINGLE_SUCCESS })
            .then(literal("on").executes { setEnabled(it.source, true); Command.SINGLE_SUCCESS })
            .then(literal("off").executes { setEnabled(it.source, false); Command.SINGLE_SUCCESS })
            .then(literal("status").executes { status(it.source); Command.SINGLE_SUCCESS })
            .then(literal("reload").executes { reload(it.source); Command.SINGLE_SUCCESS })
        return BrigadierCommand(root)
    }

    private fun add(source: CommandSource, name: String) {
        if (!VALID_NAME.matches(name)) {
            source.error("\"$name\" is not a valid Minecraft username.")
            return
        }
        if (!lookup.isOnlineMode) {
            // オフラインモードでは Mojang の UUID は使われないので、名前で登録し初回ログイン時に UUID を確定する
            report(source, store.add(WhitelistEntry(name)), pending = true)
            return
        }

        source.info("Looking up $name...")
        lookup.lookup(name).whenComplete { result, error ->
            when {
                error != null -> addPending(source, name, error.toString())
                result is LookupResult.Found -> report(source, store.add(WhitelistEntry(result.profile.name, result.profile.uuid)))
                result is LookupResult.NotFound -> source.error("Player $name does not exist.")
                result is LookupResult.Unavailable -> addPending(source, name, result.reason)
            }
        }
    }

    /** Mojang API が使えない場合のフォールバック: 名前だけで登録し、UUID は後で確定させる。 */
    private fun addPending(source: CommandSource, name: String, reason: String) {
        logger.warn("Could not look up {} via Mojang API ({}). Adding by name only.", name, reason)
        source.warn("Mojang API is unavailable right now, so $name was added by name only.")
        source.warn("The UUID will be fixed automatically on first login or when the API recovers.")
        report(source, store.add(WhitelistEntry(name)), pending = true)
    }

    private fun report(source: CommandSource, result: AddResult, pending: Boolean = false) {
        when (result) {
            is AddResult.Added -> {
                source.success("Added ${result.entry.name} to the whitelist" + if (pending) " (UUID pending)." else ".")
                logger.info("{} added {} ({}) to the whitelist", source.label(), result.entry.name, result.entry.uuid ?: "pending")
            }
            is AddResult.Resolved -> source.success("${result.entry.name} was already whitelisted; UUID is now confirmed.")
            is AddResult.AlreadyPresent -> source.error("${result.entry.name} is already whitelisted.")
        }
    }

    private fun remove(source: CommandSource, nameOrUuid: String) {
        val removed = store.remove(nameOrUuid)
        if (removed.isEmpty()) {
            source.error("$nameOrUuid is not whitelisted.")
        } else {
            removed.forEach {
                source.success("Removed ${it.name} from the whitelist.")
                logger.info("{} removed {} ({}) from the whitelist", source.label(), it.name, it.uuid ?: "pending")
            }
        }
    }

    private fun list(source: CommandSource) {
        val entries = store.entries.sortedBy { it.name.lowercase() }
        if (entries.isEmpty()) {
            source.info("There are no whitelisted players.")
            return
        }
        var message = Component.text("There are ${entries.size} whitelisted player(s): ", NamedTextColor.YELLOW)
        entries.forEachIndexed { i, entry ->
            if (i > 0) message = message.append(Component.text(", ", NamedTextColor.GRAY))
            val color = if (entry.isPending) NamedTextColor.GOLD else NamedTextColor.AQUA
            message = message.append(
                Component.text(entry.name + if (entry.isPending) "*" else "", color)
                    .hoverEvent(Component.text(entry.uuid?.toString() ?: "UUID pending (resolved on first login)"))
            )
        }
        source.sendMessage(message)
        if (entries.any { it.isPending }) source.info("* = UUID pending")
    }

    private fun setEnabled(source: CommandSource, enabled: Boolean) {
        store.setEnabled(enabled)
        source.success("Whitelist ${if (enabled) "enabled" else "disabled"}.")
        logger.info("{} {} the whitelist", source.label(), if (enabled) "enabled" else "disabled")
    }

    private fun status(source: CommandSource) {
        source.sendMessage(
            Component.text("Whitelist is ", NamedTextColor.YELLOW)
                .append(
                    if (store.isEnabled) Component.text("enabled", NamedTextColor.GREEN)
                    else Component.text("disabled", NamedTextColor.RED)
                )
                .append(Component.text(" (${store.entries.size} player(s)).", NamedTextColor.YELLOW))
        )
    }

    private fun reload(source: CommandSource) {
        try {
            store.reload()
            source.success("Reloaded whitelist.json.")
        } catch (e: Exception) {
            source.error("Failed to reload whitelist.json: ${e.message}")
            source.error("The previous whitelist is still in effect.")
        }
    }

    private fun usage(source: CommandSource) {
        source.sendMessage(Component.text("VelocityWhitelist commands:", NamedTextColor.GOLD))
        listOf(
            "add <player>" to "Allow a player to join",
            "remove <player|uuid>" to "Remove a player",
            "list" to "Show whitelisted players",
            "on / off" to "Enable or disable the whitelist",
            "status" to "Show whether the whitelist is enabled",
            "reload" to "Reload whitelist.json from disk",
        ).forEach { (cmd, desc) ->
            source.sendMessage(
                Component.text("/$NAME $cmd", NamedTextColor.AQUA)
                    .append(Component.text(" - $desc", NamedTextColor.GRAY))
            )
        }
    }

    private fun literal(name: String) = LiteralArgumentBuilder.literal<CommandSource>(name)
    private fun playerArgument() = RequiredArgumentBuilder.argument<CommandSource, String>("player", StringArgumentType.word())
    private fun CommandContext<CommandSource>.player(): String = StringArgumentType.getString(this, "player")

    private fun CommandSource.label(): String =
        (this as? com.velocitypowered.api.proxy.Player)?.username ?: "CONSOLE"
    private fun CommandSource.info(msg: String) = sendMessage(Component.text(msg, NamedTextColor.YELLOW))
    private fun CommandSource.success(msg: String) = sendMessage(Component.text(msg, NamedTextColor.GREEN))
    private fun CommandSource.warn(msg: String) = sendMessage(Component.text(msg, NamedTextColor.GOLD))
    private fun CommandSource.error(msg: String) = sendMessage(Component.text(msg, NamedTextColor.RED))

    companion object {
        const val NAME = "vwl"
        val ALIASES = arrayOf("vwhitelist")
        const val PERMISSION = "velocitywhitelist.command"
        private val VALID_NAME = Regex("^[A-Za-z0-9_]{1,16}$")
    }
}

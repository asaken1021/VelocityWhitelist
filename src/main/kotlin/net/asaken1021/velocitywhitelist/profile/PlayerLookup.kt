package net.asaken1021.velocitywhitelist.profile

import com.velocitypowered.api.proxy.ProxyServer
import java.util.concurrent.CompletableFuture

/**
 * コマンドで指定されたプレイヤー名を UUID に解決する。
 * プロキシに接続中のプレイヤーならその UUID を使い、API は呼ばない。
 * それ以外は [ProfileResolver]（Mojang API + フォールバック）に任せる。
 */
class PlayerLookup(
    private val server: ProxyServer,
    private val resolver: ProfileResolver,
) {
    val isOnlineMode: Boolean get() = server.configuration.isOnlineMode

    fun lookup(name: String): CompletableFuture<LookupResult> {
        server.getPlayer(name).orElse(null)?.let { player ->
            return CompletableFuture.completedFuture(LookupResult.Found(PlayerProfile(player.username, player.uniqueId)))
        }
        return resolver.resolve(name)
    }
}

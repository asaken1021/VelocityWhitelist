package net.asaken1021.velocitywhitelist.whitelist

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.util.UUID

/**
 * ホワイトリストの 1 エントリ。
 *
 * [uuid] が null のエントリは「保留中」で、Mojang API が使えなかったため名前だけで登録されたもの。
 * 該当プレイヤーの初回ログイン時（または定期再解決時）に UUID が確定する。
 */
@Serializable
data class WhitelistEntry(
    val name: String,
    @Serializable(with = UUIDSerializer::class)
    val uuid: UUID? = null,
) {
    val isPending: Boolean get() = uuid == null
}

@Serializable
data class WhitelistData(
    val enabled: Boolean = false,
    val kickMessage: String = DEFAULT_KICK_MESSAGE,
    val players: List<WhitelistEntry> = emptyList(),
) {
    companion object {
        const val DEFAULT_KICK_MESSAGE = "<red>You are not whitelisted on this server.</red>"
    }
}

object UUIDSerializer : KSerializer<UUID> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("UUID", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: UUID) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): UUID = parseUuid(decoder.decodeString())
}

/** ハイフン付き・ハイフン無し（Mojang API 形式）の両方を受け付ける。 */
fun parseUuid(value: String): UUID {
    val s = value.trim()
    if (s.length == 32 && !s.contains('-')) {
        return UUID.fromString(
            "${s.substring(0, 8)}-${s.substring(8, 12)}-${s.substring(12, 16)}-${s.substring(16, 20)}-${s.substring(20)}"
        )
    }
    return UUID.fromString(s)
}

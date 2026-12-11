package net.asaken1021.velocitywhitelist.profile

import java.util.UUID

data class PlayerProfile(val name: String, val uuid: UUID)

sealed interface LookupResult {
    data class Found(val profile: PlayerProfile) : LookupResult
    /** API が「そのプレイヤーは存在しない」と明確に応答した */
    data object NotFound : LookupResult
    /** レート制限・タイムアウト・障害などで判定できなかった */
    data class Unavailable(val reason: String) : LookupResult
}

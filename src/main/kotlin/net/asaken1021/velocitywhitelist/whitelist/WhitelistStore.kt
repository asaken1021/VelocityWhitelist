package net.asaken1021.velocitywhitelist.whitelist

import kotlinx.serialization.json.Json
import org.slf4j.Logger
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * ホワイトリストの永続化とスレッドセーフな操作を担当する。
 * 変更のたびにファイルへ書き出す（一時ファイル経由で置き換えるため途中で壊れない）。
 */
class WhitelistStore(
    private val file: Path,
    private val logger: Logger,
) {
    sealed interface AddResult {
        data class Added(val entry: WhitelistEntry) : AddResult
        /** 保留中だったエントリに UUID が確定した */
        data class Resolved(val entry: WhitelistEntry) : AddResult
        data class AlreadyPresent(val entry: WhitelistEntry) : AddResult
    }

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = ReentrantLock()

    @Volatile
    private var data: WhitelistData = WhitelistData()

    val isEnabled: Boolean get() = data.enabled
    val kickMessage: String get() = data.kickMessage
    val entries: List<WhitelistEntry> get() = data.players

    /**
     * 起動時の読み込み。ファイルが壊れている場合は退避したうえで
     * 「有効・登録者なし」で起動する（誰でも入れてしまう状態を避けるため）。
     */
    fun loadOnStartup() = lock.withLock {
        if (Files.notExists(file)) {
            data = WhitelistData()
            save()
            logger.info("Created {}", file.fileName)
            return@withLock
        }
        try {
            data = read()
        } catch (e: Exception) {
            val backup = file.resolveSibling(
                "${file.fileName}.broken-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))}"
            )
            Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING)
            data = WhitelistData(enabled = true)
            logger.error(
                "Failed to read {} ({}). Backed it up to {} and started with an EMPTY, ENABLED whitelist. " +
                    "Fix the file and run /vwl reload.",
                file.fileName, e.message, backup.fileName,
            )
        }
    }

    /** /vwl reload 用。失敗した場合は例外を投げ、メモリ上のデータはそのまま残す。 */
    fun reload() = lock.withLock {
        data = read()
    }

    fun setEnabled(enabled: Boolean) = lock.withLock {
        data = data.copy(enabled = enabled)
        save()
    }

    fun add(entry: WhitelistEntry): AddResult = lock.withLock {
        val players = data.players
        if (entry.uuid != null) {
            players.firstOrNull { it.uuid == entry.uuid }?.let { existing ->
                if (existing.name != entry.name) replace(existing, entry)
                return AddResult.AlreadyPresent(entry)
            }
            players.firstOrNull { it.isPending && it.name.equals(entry.name, ignoreCase = true) }?.let { pending ->
                replace(pending, entry)
                return AddResult.Resolved(entry)
            }
        } else {
            players.firstOrNull { it.name.equals(entry.name, ignoreCase = true) }?.let {
                return AddResult.AlreadyPresent(it)
            }
        }
        data = data.copy(players = players + entry)
        save()
        AddResult.Added(entry)
    }

    /** 名前（大文字小文字を区別しない）または UUID で削除する。削除したエントリを返す。 */
    fun remove(nameOrUuid: String): List<WhitelistEntry> = lock.withLock {
        val uuid = runCatching { parseUuid(nameOrUuid) }.getOrNull()
        val (removed, kept) = data.players.partition {
            it.name.equals(nameOrUuid, ignoreCase = true) || (uuid != null && it.uuid == uuid)
        }
        if (removed.isNotEmpty()) {
            data = data.copy(players = kept)
            save()
        }
        removed
    }

    /**
     * ログイン可否の判定。Velocity が認証済みの UUID と名前を使うので API 呼び出しは不要。
     * - UUID が一致 → 許可（名前が変わっていれば更新）
     * - 名前が一致する保留中エントリ → UUID を確定して許可
     */
    fun checkLogin(uuid: UUID, name: String): Boolean = lock.withLock {
        data.players.firstOrNull { it.uuid == uuid }?.let { existing ->
            if (existing.name != name) {
                logger.info("Updating whitelisted name {} -> {} ({})", existing.name, name, uuid)
                replace(existing, WhitelistEntry(name, uuid))
            }
            return true
        }
        data.players.firstOrNull { it.isPending && it.name.equals(name, ignoreCase = true) }?.let { pending ->
            logger.info("Bound pending whitelist entry {} to UUID {}", name, uuid)
            replace(pending, WhitelistEntry(name, uuid))
            return true
        }
        false
    }

    private fun replace(old: WhitelistEntry, new: WhitelistEntry) {
        data = data.copy(players = data.players.map { if (it === old) new else it })
        save()
    }

    private fun read(): WhitelistData = json.decodeFromString(WhitelistData.serializer(), Files.readString(file))

    private fun save() {
        try {
            Files.createDirectories(file.parent)
            val tmp = file.resolveSibling("${file.fileName}.tmp")
            Files.writeString(tmp, json.encodeToString(WhitelistData.serializer(), data))
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            logger.error("Failed to save {}: {}", file.fileName, e.message)
        }
    }
}

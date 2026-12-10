package dev.codyncspot.storage

import android.content.Context
import dev.codyncspot.data.CachedRoster
import dev.codyncspot.data.RosterCache
import dev.codyncspot.model.HostId
import java.io.File
import java.io.IOException

/**
 * The saved rosters (#82) in the app's private files, next to (not inside) the credentials: display data only
 * ([RosterCacheJson]). Unreadable or unknown data is deleted and treated as none; nothing is ever logged from it.
 * The app has `allowBackup="false"`, so it never leaves the device.
 */
class AndroidRosterCache internal constructor(
    directory: File,
) : RosterCache {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "roster-cache"))

    private val file = AtomicStorageFile(directory, "rosters.json")
    private val lock = Any()

    override fun load(): Map<HostId, CachedRoster> =
        synchronized(lock) {
            if (!file.committed.exists()) return emptyMap()
            val bytes = try {
                file.committed.readBytes()
            } catch (_: IOException) {
                return emptyMap()
            }
            RosterCacheJson.decode(bytes) ?: emptyMap<HostId, CachedRoster>().also { file.delete() }
        }

    @Suppress("TooGenericExceptionCaught") // Best effort: a failed write must never stop later ones.
    override fun save(rosters: Map<HostId, CachedRoster>) {
        synchronized(lock) {
            try {
                if (rosters.isEmpty()) file.delete() else file.write(RosterCacheJson.encode(rosters))
            } catch (_: Exception) {
                // Best effort: the next launch just waits for the live roster.
            }
        }
    }
}

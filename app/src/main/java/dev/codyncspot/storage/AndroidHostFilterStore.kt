package dev.codyncspot.storage

import android.content.Context
import dev.codyncspot.model.HostId
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files

// Temporary local copies of #48's agreed signatures. Replace with shared imports after #48 merges.
// https://github.com/LiaoAnn/codync-spot/issues/48#issuecomment-7551574405
internal sealed interface HostFilter {
    data object All : HostFilter
    data class Single(val hostId: HostId) : HostFilter
}

internal interface HostFilterStore {
    fun load(): Result<HostFilter>
    fun save(filter: HostFilter): Result<Unit>
}

/**
 * Installation-local UI scope, separate from credentials and device identity.
 *
 * Uses a dedicated preference file so read errors remain observable (SharedPreferences may hide
 * backend errors). Only a version and All/stable computer ID are stored, with no process cache.
 * Callers normalize missing IDs after host initialization and retain offline selections.
 * Failure never deletes saved data or rolls back the caller's current in-memory UI choice.
 */
internal class AndroidHostFilterStore internal constructor(
    directory: File,
    private val readFile: (File) -> ByteArray = { it.readBytes() },
) : HostFilterStore {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "ui-preferences"))

    private val file = AtomicStorageFile(directory, "host-filter")
    private val lock = synchronized(locks) { locks.getOrPut(directory.absolutePath) { Any() } }

    override fun load(): Result<HostFilter> =
        operation {
            if (Files.notExists(file.committed.toPath())) {
                HostFilter.All
            } else {
                val encoded = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(readFile(file.committed))).toString()
                when {
                    encoded == ALL -> HostFilter.All
                    encoded.startsWith(SINGLE) -> {
                        val id = encoded.removePrefix(SINGLE)
                        require(id.isNotBlank()) { "Invalid host filter preference" }
                        HostFilter.Single(HostId(id))
                    }
                    else -> throw IllegalArgumentException("Invalid host filter preference")
                }
            }
        }

    override fun save(filter: HostFilter): Result<Unit> =
        operation {
            val encoded = when (filter) {
                HostFilter.All -> ALL
                is HostFilter.Single -> {
                    require(filter.hostId.computerId.isNotBlank()) { "Invalid host filter preference" }
                    SINGLE + filter.hostId.computerId
                }
            }
            file.write(encoded.toByteArray(Charsets.UTF_8))
        }

    private fun <T> operation(block: () -> T): Result<T> =
        synchronized(lock) {
            try {
                Result.success(block())
            } catch (error: IOException) {
                Result.failure(error)
            } catch (error: IllegalArgumentException) {
                Result.failure(error)
            } catch (error: SecurityException) {
                Result.failure(error)
            }
        }

    private companion object {
        const val ALL = "1:all"
        const val SINGLE = "1:single:"
        val locks = mutableMapOf<String, Any>()
    }
}

package dev.codyncspot.storage

import android.content.Context
import dev.codyncspot.data.CredentialStore
import dev.codyncspot.data.PairedHost
import dev.codyncspot.model.HostId
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom

/**
 * One installation's credentials, private to the application.
 * #18 injects this store; no activity or network wiring belongs here.
 */
class AndroidCredentialStore internal constructor(
    directory: File,
    private val wrapper: SeedWrapper,
    private val random: SecureRandom = SecureRandom(),
    private val readFile: (File) -> ByteArray = { it.readBytes() },
) : CredentialStore {
    constructor(context: Context) : this(
        File(context.applicationContext.filesDir, "credentials"),
        AndroidKeystoreSeedWrapper(),
    )

    private val hostFile = AtomicStorageFile(directory, "hosts.json")
    private val seedFile = AtomicStorageFile(directory, "device-seed.bin")
    private val lock = synchronized(locks) { locks.getOrPut(directory.canonicalPath) { Any() } }

    override fun deviceSeed(): ByteArray =
        synchronized(lock) {
            seedOperation {
                if (seedFile.committed.exists()) {
                    wrapper.unwrap(seedFile.committed.readBytes()).also {
                        if (it.size != SEED_SIZE) throw IOException("Invalid device seed")
                    }
                } else {
                    val seed = ByteArray(SEED_SIZE)
                    random.nextBytes(seed)
                    try {
                        seedFile.write(wrapper.wrap(seed))
                        seed.copyOf()
                    } finally {
                        seed.fill(0)
                    }
                }
            }
        }

    override fun hosts(): List<PairedHost> =
        synchronized(lock) {
            if (!hostFile.committed.exists()) {
                emptyList()
            } else {
                try {
                    HostJson.decode(readFile(hostFile.committed))
                } catch (_: JSONException) {
                    // Malformed data must not crash startup. Never log file contents or parser errors.
                    hostFile.delete()
                    emptyList()
                } catch (_: IOException) {
                    throw IOException("Cannot read paired hosts")
                }
            }
        }

    override fun saveHost(host: PairedHost) {
        synchronized(lock) {
            val hosts = hosts().toMutableList()
            val index = hosts.indexOfFirst { it.id == host.id }
            if (index == -1) hosts.add(host) else hosts[index] = host
            hostFile.write(HostJson.encode(hosts))
        }
    }

    override fun removeHost(id: HostId) {
        synchronized(lock) {
            hostFile.write(HostJson.encode(hosts().filterNot { it.id == id }))
        }
    }

    override fun clearAll() {
        synchronized(lock) {
            val hostsDeleted = hostFile.delete()
            val seedDeleted = seedFile.delete()
            seedOperation { wrapper.deleteKey() }
            if (!hostsDeleted || !seedDeleted) throw IOException("Cannot clear credentials")
        }
    }

    private fun <T> seedOperation(block: () -> T): T =
        try {
            block()
        } catch (_: IOException) {
            throw IOException("Cannot read device seed")
        } catch (_: GeneralSecurityException) {
            throw IOException("Cannot read device seed")
        } catch (_: IllegalArgumentException) {
            throw IOException("Cannot read device seed")
        }

    companion object {
        private const val SEED_SIZE = 32

        // Serialize read/modify/write even across store instances for this path, within the app process.
        private val locks = mutableMapOf<String, Any>()
    }
}

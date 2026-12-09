package dev.codyncspot.storage

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Private, same-directory staging: only a fully synced write replaces the committed file. */
internal class AtomicStorageFile(directory: File, name: String) {
    val committed = File(directory, name)
    val temporary = File(directory, "$name.tmp")

    fun write(bytes: ByteArray) {
        val directory = committed.parentFile!!
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create credential directory")
        try {
            FileOutputStream(temporary).use {
                it.write(bytes)
                it.flush()
                it.fd.sync()
            }
            // Android's same-filesystem rename replaces the old file atomically, without deleting it first.
            if (!temporary.renameTo(committed)) throw IOException("Cannot commit credential file")
        } finally {
            temporary.delete()
        }
    }

    fun delete(): Boolean {
        val mainDeleted = !committed.exists() || committed.delete()
        val temporaryDeleted = !temporary.exists() || temporary.delete()
        return mainDeleted && temporaryDeleted
    }
}

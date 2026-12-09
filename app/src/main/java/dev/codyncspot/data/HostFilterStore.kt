package dev.codyncspot.data

import dev.codyncspot.model.HostFilter

/** UI preference, separate from credentials. Stores no page index, name, address or pairing material. */
interface HostFilterStore {
    /**
     * Missing preference succeeds with All. Corrupt/unknown data (including blank Single IDs) and read errors
     * fail with an observable cause. The caller uses All for this session on failure without erasing saved data.
     * Existence is normalized only after host initialization, outside this store; offline IDs remain valid.
     */
    fun load(): Result<HostFilter>

    /** Success means persisted. Failure is observable and must not undo the caller's current UI selection. */
    fun save(filter: HostFilter): Result<Unit>
}

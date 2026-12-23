package com.mdmoney.data

/**
 * Platform-agnostic access to the Obsidian vault folder that backs the app.
 *
 * An "account" is a direct subfolder of the chosen vault root; a note is a `.md` file inside it.
 * Implementations own folder picking and persisting the chosen location (SAF tree URI on Android,
 * a security-scoped bookmark on iOS, a plain path on desktop).
 */
interface VaultStorage {
    /** Human-readable label of the chosen vault (a path or folder name), or null if none chosen. */
    fun vaultLabel(): String?

    fun hasVault(): Boolean

    /**
     * Opens the platform folder picker. Nothing changes until [PickedFolder.adopt] is called, so the
     * folder can be inspected (and the old one moved into it) first. Null when cancelled.
     */
    suspend fun pickFolder(): PickedFolder?

    suspend fun listAccounts(): List<String>

    suspend fun createAccount(name: String)

    /** File names (with `.md`) of the notes directly inside [account]. */
    suspend fun listNotes(account: String): List<String>

    suspend fun read(account: String, fileName: String): String

    suspend fun write(account: String, fileName: String, content: String)

    /** Removes the note [fileName] from [account]; a note that isn't there is not an error. */
    suspend fun delete(account: String, fileName: String)

    /** Reads a file directly at the vault root (e.g. an account metadata file), or null if absent. */
    suspend fun readRootFile(fileName: String): String?

    suspend fun writeRootFile(fileName: String, content: String)

    /** Deletes a file at the vault root; a file that isn't there is not an error. */
    suspend fun deleteRootFile(fileName: String)
}

/** A folder the user picked that is not (yet) the vault. */
class PickedFolder(
    /** Reads and writes inside the picked folder. */
    val storage: VaultStorage,
    /** True when it is the very folder already in use. */
    val isCurrent: Boolean,
    /** Makes it the vault of the storage that picked it, and remembers it across restarts. */
    val adopt: () -> Unit,
)

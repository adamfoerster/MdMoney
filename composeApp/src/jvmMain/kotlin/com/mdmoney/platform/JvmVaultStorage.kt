package com.mdmoney.platform

import com.mdmoney.data.PickedFolder
import com.mdmoney.data.VaultStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

/** Desktop storage: a plain folder on disk, chosen via a Swing directory picker. */
class JvmVaultStorage(
    private val prefs: JvmPrefs,
    initialRoot: File? = null,
) : VaultStorage {

    private var root: File? = initialRoot?.takeIf { it.isDirectory }
        ?: prefs.get(KEY_VAULT)?.let { File(it) }?.takeIf { it.isDirectory }

    override fun vaultLabel(): String? = root?.absolutePath

    override fun hasVault(): Boolean = root != null

    override suspend fun pickFolder(): PickedFolder? = withContext(Dispatchers.Swing) {
        NativeFileDialog.openDirectory("Selecione a pasta do vault", root)?.let { picked(it) }
    }

    /** What picking [folder] yields; separate from the Swing dialog so tests can drive it. */
    fun picked(folder: File): PickedFolder {
        val current = root
        return PickedFolder(
            storage = JvmVaultStorage(prefs, folder),
            isCurrent = current != null && current.exists() && Files.isSameFile(current.toPath(), folder.toPath()),
            adopt = {
                root = folder
                prefs.set(KEY_VAULT, folder.absolutePath)
            },
        )
    }

    override suspend fun listAccounts(): List<String> = withContext(Dispatchers.IO) {
        requireRoot().listFiles { f -> f.isDirectory && !f.name.startsWith(".") }
            ?.map { it.name }?.sorted().orEmpty()
    }

    override suspend fun createAccount(name: String) = withContext(Dispatchers.IO) {
        File(requireRoot(), name).mkdirs()
        Unit
    }

    override suspend fun listNotes(account: String): List<String> = withContext(Dispatchers.IO) {
        File(requireRoot(), account).listFiles { f -> f.isFile && f.name.endsWith(".md") }
            ?.map { it.name }?.sorted().orEmpty()
    }

    override suspend fun read(account: String, fileName: String): String = withContext(Dispatchers.IO) {
        File(File(requireRoot(), account), fileName).readText()
    }

    override suspend fun write(account: String, fileName: String, content: String) = withContext(Dispatchers.IO) {
        val dir = File(requireRoot(), account).apply { mkdirs() }
        File(dir, fileName).writeText(content)
    }

    override suspend fun delete(account: String, fileName: String) = withContext(Dispatchers.IO) {
        delete(File(File(requireRoot(), account), fileName))
    }

    override suspend fun deleteRootFile(fileName: String) = withContext(Dispatchers.IO) {
        delete(File(requireRoot(), fileName))
    }

    override suspend fun readRootFile(fileName: String): String? = withContext(Dispatchers.IO) {
        File(requireRoot(), fileName).takeIf { it.isFile }?.readText()
    }

    override suspend fun writeRootFile(fileName: String, content: String) = withContext(Dispatchers.IO) {
        File(requireRoot(), fileName).writeText(content)
    }

    private fun delete(file: File) {
        check(file.delete() || !file.exists()) { "Cannot delete ${file.name}" }
    }

    private fun requireRoot(): File = root ?: error("No vault selected")

    private companion object {
        const val KEY_VAULT = "vault.path"
    }
}

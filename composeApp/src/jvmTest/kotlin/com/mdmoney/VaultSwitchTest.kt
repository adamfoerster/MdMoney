package com.mdmoney

import com.mdmoney.data.AppSettings
import com.mdmoney.data.PickedFolder
import com.mdmoney.data.VaultStorage
import com.mdmoney.data.hasVaultData
import com.mdmoney.platform.JvmPrefs
import com.mdmoney.platform.JvmVaultStorage
import com.mdmoney.ui.AppModel
import com.mdmoney.ui.Screen
import com.mdmoney.ui.VaultNotice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Changing the vault folder and reloading, driven through [AppModel] over real folders. */
class VaultSwitchTest {

    private val tmp = Files.createTempDirectory("mdmoney-switch").toFile()
    private val old = File(tmp, "old")
    private val new = File(tmp, "new")
    private var realHome: String? = null

    @BeforeTest
    fun setUp() {
        // JvmPrefs writes under user.home: keep the real vault path out of reach.
        realHome = System.getProperty("user.home")
        System.setProperty("user.home", File(tmp, "home").apply { mkdirs() }.absolutePath)
        old.mkdirs()
        new.mkdirs()
    }

    @AfterTest
    fun tearDown() {
        realHome?.let { System.setProperty("user.home", it) }
        tmp.deleteRecursively()
    }

    private fun File.put(path: String, content: String) =
        File(this, path).apply { parentFile.mkdirs(); writeText(content) }

    private fun expense(amount: Int) =
        "---\ntitle: Rent\naccount: \"[[bank|Bank]]\"\nyear: 2026\ntype: recurring-fixed\njan: $amount\ncustom: kept\n---\nprose\n"

    private fun seedOld() {
        old.put("bank/Rent.md", expense(10))
        old.put("bank.md", "---\ntype: account\ninitial-2026: 100\n---\n")
        old.put("categories/home.md", "---\ntype: category\ntitle: Home\n---\n")
        old.put("journal/day.md", "# unrelated note\n")
        old.put("bank/receipt.pdf", "binary")
    }

    private var next: File = new

    private fun model(): AppModel {
        val jvm = JvmVaultStorage(JvmPrefs(), old)
        val storage = object : VaultStorage by jvm {
            override suspend fun pickFolder(): PickedFolder = jvm.picked(next)
        }
        val settings = object : AppSettings by com.mdmoney.platform.JvmAppSettings(JvmPrefs()) {}
        return AppModel(storage, settings, CoroutineScope(Dispatchers.Default), File(tmp, "cache.db").path)
    }

    private suspend fun AppModel.await(check: (com.mdmoney.ui.UiState) -> Boolean) =
        withTimeout(5_000) { state.first(check) }

    private suspend fun AppModel.opened(): AppModel {
        await { "bank" in it.accounts }
        openAccount("bank").join()
        return this
    }

    @Test
    fun loading_the_new_folder_drops_everything_from_the_old_one() = runBlocking<Unit> {
        seedOld()
        // Same account and note name: the case where cached rows of the two vaults would mix.
        new.put("bank/Water.md", expense(7).replace("Rent", "Water"))
        val model = model().opened()

        model.pickVault().join()
        val change = assertNotNull(model.state.value.vaultChange)
        assertTrue(change.canLoad)
        model.loadNewVault().join()
        model.openAccount("bank").join()

        assertEquals(listOf("Water"), model.state.value.expenses.map { it.title })
        assertEquals(null, model.state.value.initialBalance)
        assertEquals(expense(10), File(old, "bank/Rent.md").readText())
    }

    @Test
    fun moving_takes_the_app_files_and_leaves_the_rest() = runBlocking<Unit> {
        seedOld()
        val model = model().opened()

        model.pickVault().join()
        assertFalse(assertNotNull(model.state.value.vaultChange).canLoad)
        model.moveToNewVault().join()

        assertEquals(expense(10), File(new, "bank/Rent.md").readText())
        assertTrue(File(new, "bank.md").isFile)
        assertTrue(File(new, "categories/home.md").isFile)
        assertFalse(File(old, "bank/Rent.md").exists())
        assertFalse(File(old, "bank.md").exists())
        assertTrue(File(old, "journal/day.md").isFile)
        assertFalse(File(new, "journal").exists())
        assertTrue(File(old, "bank/receipt.pdf").isFile)
        assertEquals(new.absolutePath, model.state.value.vaultLabel)
        assertEquals(listOf("bank"), model.state.value.accounts)
    }

    @Test
    fun a_conflicting_file_stops_the_move_before_anything_changes() = runBlocking<Unit> {
        seedOld()
        new.put("bank/Rent.md", expense(99))
        val model = model().opened()

        model.pickVault().join()
        model.moveToNewVault().join()

        assertEquals(VaultNotice.Conflicts(listOf("bank/Rent.md")), model.state.value.vaultNotice)
        assertEquals(old.absolutePath, model.state.value.vaultLabel)
        assertEquals(expense(10), File(old, "bank/Rent.md").readText())
        assertEquals(expense(99), File(new, "bank/Rent.md").readText())
        assertFalse(File(new, "bank.md").exists())
    }

    @Test
    fun cancelling_or_picking_the_same_folder_changes_nothing() = runBlocking<Unit> {
        seedOld()
        val model = model().opened()

        model.pickVault().join()
        model.cancelVaultChange()
        assertEquals(old.absolutePath, model.state.value.vaultLabel)

        next = old
        model.pickVault().join()
        assertEquals(null, model.state.value.vaultChange)
        assertTrue(File(old, "bank/Rent.md").isFile)
    }

    @Test
    fun reload_reads_the_files_again() = runBlocking<Unit> {
        seedOld()
        val model = model().opened()

        old.put("bank/Rent.md", expense(25))
        old.put("bank.md", "---\ntype: account\ninitial-2026: 500\n---\n")
        model.setYear(2026).join()
        model.reload().join()

        assertEquals(25.0, model.state.value.expenses.single().amount(com.mdmoney.domain.Month.JAN))
        assertEquals(500.0, model.state.value.initialBalance)
        assertEquals(Screen.AccountShell, model.state.value.screen)
        assertEquals(VaultNotice.Reloaded, model.state.value.vaultNotice)
    }

    @Test
    fun only_notes_in_the_app_format_count_as_vault_data() = runBlocking<Unit> {
        new.put("journal/day.md", "---\ntype: journal\n---\n")
        val storage = JvmVaultStorage(JvmPrefs(), new)
        assertFalse(storage.hasVaultData())
        new.put("bank/Rent.md", "---\njan: 1\n---\n")
        assertTrue(storage.hasVaultData())
    }
}

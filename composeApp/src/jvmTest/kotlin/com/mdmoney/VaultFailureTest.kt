package com.mdmoney

import com.mdmoney.data.AppSettings
import com.mdmoney.data.VaultRepository
import com.mdmoney.data.VaultStorage
import com.mdmoney.domain.LedgerEntry
import com.mdmoney.domain.Month
import com.mdmoney.platform.JvmAppSettings
import com.mdmoney.platform.JvmPrefs
import com.mdmoney.platform.JvmVaultStorage
import com.mdmoney.ui.AppModel
import com.mdmoney.ui.Notice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A vault that refuses a read or a write must never cost the user what the note already holds. */
class VaultFailureTest {

    private val account = "nubank"
    private val tmp = Files.createTempDirectory("mdmoney-failure").toFile()
    private val vault = File(tmp, "vault").also { File(it, account).mkdirs() }

    /** File names whose reads or writes throw. */
    private val unreadable = mutableSetOf<String>()
    private val unwritable = mutableSetOf<String>()

    private val storage = JvmVaultStorage(JvmPrefs(), vault).let { jvm ->
        object : VaultStorage by jvm {
            override suspend fun read(account: String, fileName: String): String {
                if (fileName in unreadable) throw IOException("unreadable")
                return jvm.read(account, fileName)
            }

            override suspend fun write(account: String, fileName: String, content: String) {
                if (fileName in unwritable) throw IOException("unwritable")
                jvm.write(account, fileName, content)
            }

            override suspend fun readRootFile(fileName: String): String? {
                if (fileName in unreadable) throw IOException("unreadable")
                return jvm.readRootFile(fileName)
            }
        }
    }
    private val repo = VaultRepository(storage)

    @AfterTest
    fun tearDown() {
        tmp.deleteRecursively()
    }

    private val food = "2026 Jul - Food.md"
    private fun file(name: String) = File(File(vault, account), name)

    private suspend fun buy(title: String, note: String, amount: Double) =
        repo.addOneOff(account, 2026, Month.JUL, title, null, LedgerEntry("20260705", note, amount))

    @Test
    fun a_group_that_cannot_be_read_is_not_overwritten() = runBlocking<Unit> {
        buy("Food", "Coffee", 10.0)
        val before = file(food).readText()
        unreadable += food

        assertFailsWith<IOException> { buy("Food", "Lunch", 20.0) }

        assertEquals(before, file(food).readText())
    }

    @Test
    fun an_account_note_that_cannot_be_read_is_not_overwritten() = runBlocking<Unit> {
        val root = File(vault, "$account.md")
        root.writeText("---\ntype: account\ntitle: Mine\n---\nMy prose.\n")
        val before = root.readText()
        unreadable += root.name

        assertFailsWith<IOException> { repo.setInitialBalance(account, 2026, 50.0) }

        assertEquals(before, root.readText())
    }

    @Test
    fun a_move_whose_destination_cannot_be_written_keeps_the_entry() = runBlocking<Unit> {
        val from = buy("Food", "Coffee", 10.0)
        unwritable += "2026 Jul - Bars.md"

        assertFailsWith<IOException> { repo.moveEntry(from, from.entries.first(), "Bars") }

        assertTrue("Coffee" in file(food).readText())
    }

    @Test
    fun an_entry_that_cannot_get_its_own_note_stays_in_the_group() = runBlocking<Unit> {
        val from = buy("Food", "Coffee", 10.0)
        unwritable += "Coffee.md"

        assertFailsWith<IOException> { repo.ungroupEntry(from, from.entries.first()) }

        assertTrue("Coffee" in file(food).readText())
    }

    @Test
    fun a_case_only_rename_that_fails_puts_the_note_back() = runBlocking<Unit> {
        val ledger = buy("Food", "Coffee", 10.0)
        val before = file(food).readText()
        unwritable += "2026 Jul - FOOD.md"

        assertFailsWith<IOException> { repo.renameLedger(ledger, "FOOD") }

        assertEquals(before, file(food).readText())
    }

    @Test
    fun a_delete_that_fails_is_reported() = runBlocking<Unit> {
        File(file("stuck.md"), "child").mkdirs()

        assertFailsWith<IllegalStateException> { storage.delete(account, "stuck.md") }
    }

    @Test
    fun an_edit_that_cannot_be_saved_is_reported_and_undone_on_screen() = runBlocking<Unit> {
        file("Rent.md").writeText(
            "---\ntype: expense\nexpense-type: recurring-fixed\nyear: 2026\njan: 10\njan_paid: false\n---\n",
        )
        val settings: AppSettings = object : AppSettings by JvmAppSettings(JvmPrefs()) {}
        val model = AppModel(storage, settings, CoroutineScope(Dispatchers.Default), File(tmp, "cache.db").path)
        withTimeout(5_000) { model.state.first { account in it.accounts } }
        model.openAccount(account).join()
        val rent = assertNotNull(model.state.value.expenses.singleOrNull())
        unwritable += "Rent.md"

        model.togglePaid(rent, Month.JAN).join()

        withTimeout(5_000) {
            model.state.first { it.notice == Notice.SAVE_FAILED && !it.expenses.single().isPaid(Month.JAN) }
        }
    }
}

package com.mdmoney.data

import com.mdmoney.domain.ExpenseType
import com.mdmoney.domain.Month

/** What [moveVault] did. */
sealed interface MoveResult {
    /**
     * Every file is in the new folder. [notDeleted] lists originals that could not be removed from
     * the old one (they were copied, so nothing is missing).
     */
    data class Moved(val notDeleted: List<String> = emptyList()) : MoveResult

    /** The new folder already holds different files under these paths; nothing was touched. */
    data class Conflicts(val paths: List<String>) : MoveResult
}

/**
 * The folders of this vault that belong to the app: those with at least one note or a root metadata
 * note it recognises, plus empty ones (a just-created account). An Obsidian vault may hold plenty of
 * unrelated folders, and moving the app's data must not drag them along.
 */
private suspend fun VaultStorage.appAccounts(): List<String> =
    listAccounts()
        .filterNot { it.startsWith(".") || it.equals(CategoryMeta.FOLDER, ignoreCase = true) }
        .filter { account ->
            val notes = listNotes(account)
            notes.isEmpty() || isAccountNote(readRootFile("$account.md")) ||
                notes.any { isExpenseOrLedger(read(account, it)) }
        }

/** True when the folder holds data in the app's format, i.e. there is something to load or move. */
suspend fun VaultStorage.hasVaultData(): Boolean =
    appAccounts().any { account ->
        isAccountNote(readRootFile("$account.md")) ||
            listNotes(account).any { isExpenseOrLedger(read(account, it)) }
    }

private fun isAccountNote(content: String?): Boolean =
    content != null && FrontmatterParser.parse(content).scalar("type") == "account"

private fun isExpenseOrLedger(content: String): Boolean {
    val note = FrontmatterParser.parse(content)
    return note.hasKey("account") || note.hasKey("conta") ||
        ExpenseType.fromId(note.scalar("type")) != null ||
        Month.ALL.any { month -> month.aliases.any { note.hasKey(it) || note.hasKey("$it-paid") } } ||
        (LedgerMapper.isLedger(note) && note.hasKey("total"))
}

/** One file to carry over; [account] is null for a file at the vault root. */
private class Item(val account: String?, val name: String) {
    val path: String get() = if (account == null) name else "$account/$name"
}

/**
 * Moves the app's files (account notes, account metadata and category notes) from [from] to [to].
 *
 * Nothing is ever overwritten, and nothing is deleted until every file has been copied and read back.
 * A category the destination already defines differently keeps the destination's note, and the
 * original stays where it was.
 */
suspend fun moveVault(from: VaultStorage, to: VaultStorage): MoveResult {
    val accounts = from.appAccounts()
    val items = mutableListOf<Item>()
    for (account in accounts) {
        from.listNotes(account).forEach { items += Item(account, it) }
        if (from.readRootFile("$account.md") != null) items += Item(null, "$account.md")
    }
    val categoryFolder = from.listAccounts().firstOrNull { it.equals(CategoryMeta.FOLDER, ignoreCase = true) }
    categoryFolder?.let { folder -> from.listNotes(folder).forEach { items += Item(folder, it) } }

    val existingFolders = to.listAccounts()
    suspend fun VaultStorage.content(item: Item): String? = when {
        item.account == null -> readRootFile(item.name)
        item.name in listNotes(item.account) -> read(item.account, item.name)
        else -> null
    }

    val toCopy = mutableListOf<Pair<Item, String>>()
    val toDelete = mutableListOf<Item>()
    val conflicts = mutableListOf<String>()
    for (item in items) {
        val content = checkNotNull(from.content(item)) { "${item.path} disappeared" }
        val there = if (item.account == null || item.account in existingFolders) to.content(item) else null
        when (there) {
            null -> { toCopy += item to content; toDelete += item }
            content -> toDelete += item
            else -> if (item.account != categoryFolder || item.account == null) conflicts += item.path
        }
    }
    if (conflicts.isNotEmpty()) return MoveResult.Conflicts(conflicts)

    accounts.filterNot { it in existingFolders }.forEach { to.createAccount(it) }
    for ((item, content) in toCopy) {
        if (item.account == null) to.writeRootFile(item.name, content) else to.write(item.account, item.name, content)
        check(to.content(item) == content) { "${item.path} was not copied intact" }
    }

    // A delete that reports success is still checked by looking for the file.
    val notDeleted = toDelete.filter { item ->
        runCatching {
            if (item.account == null) from.deleteRootFile(item.name) else from.delete(item.account, item.name)
            from.content(item) != null
        }.getOrDefault(true)
    }
    return MoveResult.Moved(notDeleted.map { it.path })
}

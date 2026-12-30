package com.mdmoney.data

import com.mdmoney.domain.Category
import com.mdmoney.domain.Currency
import com.mdmoney.domain.Expense
import com.mdmoney.domain.ExpenseType
import com.mdmoney.domain.Ledger
import com.mdmoney.domain.LedgerEntry
import com.mdmoney.domain.MergeMode
import com.mdmoney.domain.Month
import com.mdmoney.domain.mergedAmount
import com.mdmoney.importer.EntryKey
import com.mdmoney.importer.ImportDedup
import com.mdmoney.importer.ImportEntry
import com.mdmoney.importer.ImportResult
import com.mdmoney.importer.TransferEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.round

/**
 * Reads and writes [Expense] items through a [VaultStorage], with a [CacheDb] in front for fast
 * reads and aggregation. Markdown files stay the source of truth: the UI reads from the cache and
 * edits are written to the cache immediately and flushed to the files afterwards (see [AppModel]).
 * All logic here is common code; the only platform-specific piece is the storage itself.
 */
class VaultRepository(
    internal val storage: VaultStorage,
    private val cache: CacheDb = CacheDb(":memory:"),
) {
    // Serializes file writes so rapid edits flush in order and each preserves the prior result.
    private val fileLock = Mutex()

    /** Display titles for the links written into notes; refreshed by [syncAccount]. */
    private var links: VaultLinks = VaultLinks.Empty

    /** The category notes as of the last [refreshLinks]; see [cachedCategories]. */
    private var catalog: List<Category> = emptyList()

    /**
     * The vault's accounts: every root folder except the one holding category notes, which is a
     * sibling of the accounts on disk but is not one — an account is a place money moves through.
     */
    suspend fun accounts(): List<String> =
        storage.listAccounts().filterNot { it.equals(CategoryMeta.FOLDER, ignoreCase = true) }

    suspend fun createAccount(name: String) = storage.createAccount(name.trim())

    /** Drops everything remembered from disk, so the next reads come from the files alone. */
    suspend fun forget() = fileLock.withLock { forgetUnlocked() }

    private suspend fun forgetUnlocked() {
        cache.clear()
        links = VaultLinks.Empty
        catalog = emptyList()
    }

    /**
     * Makes [picked] the vault, first moving the app's files into it when [move] is set. On
     * [MoveResult.Conflicts] (or if this throws) the current vault stays in use. Nothing of the old
     * vault survives in memory, so the two can't show up mixed together.
     */
    suspend fun switchVault(picked: PickedFolder, move: Boolean): MoveResult = fileLock.withLock {
        val result = if (move) moveVault(storage, picked.storage) else MoveResult.Moved()
        if (result is MoveResult.Moved) {
            picked.adopt()
            forgetUnlocked()
        }
        result
    }


    /**
     * Direct file read of every note in [account] (the slow path; used by [syncAccount] and tests).
     *
     * Ledger notes (one-off spending grouped per month) are projected onto the same [Expense] shape
     * as everything else, so listing, aggregation and the balance need no special case.
     */
    suspend fun loadExpenses(account: String, fallbackYear: Int): List<Expense> =
        storage.listNotes(account).map { fileName ->
            val id = fileName.removeSuffix(".md")
            val content = storage.read(account, fileName)
            LedgerMapper.read(id, account, content, fallbackYear)?.toExpense()
                ?: ExpenseMapper.read(id, account, content, fallbackYear)
        }

    /** Reads a single ledger note (the one-off detail view), or null when [id] isn't one. */
    suspend fun loadLedger(account: String, id: String, fallbackYear: Int): Ledger? {
        val content = runCatching { storage.read(account, "$id.md") }.getOrNull() ?: return null
        return LedgerMapper.read(id, account, content, fallbackYear)
    }

    /**
     * Records one-off spending: finds or creates `<year> <Mon> - <title>.md` for the account and
     * appends [entry] to its table, recomputing the total. Returns the saved ledger.
     */
    suspend fun addOneOff(
        account: String,
        year: Int,
        month: Month,
        title: String,
        category: String?,
        entry: LedgerEntry,
    ): Ledger {
        // A category the user just typed may not have a note yet; give it one before linking to it.
        category?.let { ensureCategories(listOf(it)) }
        return fileLock.withLock { writeOneOff(account, year, month, title, category, entry) }
    }

    /**
     * Moves money between two accounts: [amount] (its absolute value — the sign typed doesn't matter)
     * leaves [from] as a row of the group [fromTitle] and arrives in [to] as a row of the income
     * group [toTitle]. Both are ordinary ledger notes, so the balances, Home and Annual need nothing
     * new, and Obsidian sees two plain tables. Returns the (source, destination) ledgers, or null —
     * writing nothing — when the accounts are the same or [amount] is zero.
     */
    suspend fun addTransfer(
        from: String,
        to: String,
        year: Int,
        month: Month,
        fromTitle: String,
        toTitle: String,
        date: String,
        note: String,
        amount: Double,
    ): Pair<Ledger, Ledger>? {
        val value = kotlin.math.abs(amount)
        if (from == to || value == 0.0) return null
        return fileLock.withLock {
            val out = writeOneOff(from, year, month, fromTitle, null, LedgerEntry(date, note, value), transfer = to)
            val incoming = writeOneOff(to, year, month, toTitle, null, LedgerEntry(date, note, value), income = true, transfer = from)
            out to incoming
        }
    }

    private suspend fun writeOneOff(
        account: String,
        year: Int,
        month: Month,
        title: String,
        category: String?,
        entry: LedgerEntry,
        income: Boolean = false,
        transfer: String? = null,
    ): Ledger {
        val id = Ledger.idFor(year, month, title)
        val existingContent = readExisting(account, "$id.md")
        val existing = existingContent?.let { LedgerMapper.read(id, account, it, year) }
        val ledger = (
            existing ?: Ledger(
                id = id,
                account = account,
                title = Ledger.sanitizeTitle(title),
                category = category,
                year = year,
                month = month,
                entries = emptyList(),
                income = income,
                transfer = transfer,
            )
            ).let { it.copy(entries = it.entries + entry, category = category ?: it.category, transfer = it.transfer ?: transfer) }

        storage.write(account, "$id.md", LedgerMapper.write(existingContent, ledger, links))
        cache.upsertAll(listOf(ledger.toExpense()))
        return ledger
    }

    /**
     * Writes reviewed statement lines into their ledger notes — one read-modify-write per note, not
     * per line — skipping every line the vault already holds (see [ImportDedup]), so importing the
     * same statement twice adds nothing the second time. Each note also gains the patterns its new
     * lines teach ([ImportEntry.learn]) in its `match:` list, in the same write.
     */
    suspend fun importEntries(account: String, entries: List<ImportEntry>): ImportResult {
        ensureCategories(entries.mapNotNull { it.category })
        return fileLock.withLock {
            val months = entries.map { it.year to it.month }.toSet()
            val present = ImportDedup.alreadyPresent(
                entries.map { EntryKey.of(it.entry) },
                ImportDedup.count(entriesIn(account, months)),
            )
            val fresh = resolveNewRecurring(account, entries.filterIndexed { i, _ -> !present[i] })

            // Lines filed under a plain note (recurring or income) grow that note's month instead.
            var plainNotes = 0
            val ledgerLines = mutableListOf<ImportEntry>()
            for ((noteId, group) in fresh.filter { it.noteId != null }.groupBy { it.noteId }) {
                val content = readExisting(account, "$noteId.md")
                if (content == null || LedgerMapper.isLedger(content)) {
                    ledgerLines += group // the note is gone or not a plain one: fall back to a ledger
                    continue
                }
                val expense = ExpenseMapper.read(noteId!!, account, content, group.first().year)
                val updated = expense.withAddedLines(group, LedgerMapper.tableEntries(content))
                val text = MatchPatterns.withAdded(
                    LedgerMapper.withAppendedRows(ExpenseMapper.write(content, expense, updated, links), group.map { it.entry }),
                    group.mapNotNull { it.learn },
                )
                storage.write(account, "$noteId.md", text)
                cache.upsertAll(listOf(updated))
                plainNotes++
            }
            // Lines filed under no group each become a note of their own.
            val alone = fresh.filter { it.standalone }
            for (line in alone) {
                writeStandalone(account, line.year, line.month, line.income, line.entry.note, line.category, line.entry)
            }
            ledgerLines += fresh.filter { it.noteId == null && !it.standalone }
            val groups = ledgerLines.groupBy { Ledger.idFor(it.year, it.month, it.title) }
            for ((id, group) in groups) {
                val first = group.first()
                val existingContent = readExisting(account, "$id.md")
                val existing = existingContent?.let { LedgerMapper.read(id, account, it, first.year) }
                val ledger = (
                    existing ?: Ledger(
                        id = id,
                        account = account,
                        title = Ledger.sanitizeTitle(first.title),
                        category = first.category,
                        year = first.year,
                        month = first.month,
                        entries = emptyList(),
                        income = first.income,
                        transfer = first.counterAccount,
                    )
                    ).let { it.copy(entries = it.entries + group.map { e -> e.entry }, transfer = it.transfer ?: first.counterAccount) }
                // The group learns the lines it took, so the next statement files them here on its own.
                val text = MatchPatterns.withAdded(LedgerMapper.write(existingContent, ledger, links), group.mapNotNull { it.learn })
                storage.write(account, "$id.md", text)
                cache.upsertAll(listOf(ledger.toExpense()))
            }
            // A transfer line also arrives on the other side — unless that side already holds it.
            val known = accounts()
            for ((counter, lines) in fresh.filter { it.counterAccount != null }.groupBy { it.counterAccount!! }) {
                if (counter != account && counter in known) mirrorTransfers(counter, account, lines)
            }
            ImportResult(added = fresh.size, skipped = entries.size - fresh.size, notes = groups.size + plainNotes + alone.size)
        }
    }

    /**
     * Writes the other side of the transfer [lines] (made in [from]) into [to]: each line as the
     * opposite direction, in a group marked as a transfer with [from]. A line [to] already holds —
     * a row of the opposite direction on the same day for the same amount, written by an earlier
     * import of its own statement — is not written again.
     */
    private suspend fun mirrorTransfers(to: String, from: String, lines: List<ImportEntry>) {
        val months = lines.map { it.year to it.month }.toSet()
        val held = ledgersIn(to, months).flatMap { l -> l.entries.map { TransferEntry(EntryKey.of(it), l.income) } }.toMutableList()
        for (line in lines) {
            val mirrorIncome = !line.income
            val key = EntryKey.of(line.entry)
            val i = held.indexOfFirst { it.sameMoney(key, mirrorIncome) }
            if (i >= 0) {
                held.removeAt(i)
                continue
            }
            writeOneOff(
                to, line.year, line.month, line.counterTitle ?: line.title, null, line.entry,
                income = mirrorIncome, transfer = from,
            )
        }
    }

    /** Every ledger of [months] in [account]. */
    private suspend fun ledgersIn(account: String, months: Set<Pair<Int, Month>>): List<Ledger> {
        if (months.isEmpty()) return emptyList()
        return storage.listNotes(account).mapNotNull { file ->
            val content = storage.read(account, file)
            LedgerMapper.read(file.removeSuffix(".md"), account, content, months.first().first)
                ?.takeIf { (it.year to it.month) in months }
        }
    }

    /**
     * The rows [account] holds in groups marked as one side of a transfer, for [months]: what the
     * review matches a statement line against to see that the other account already wrote it.
     */
    suspend fun existingTransfers(account: String, months: Set<Pair<Int, Month>>): List<TransferEntry> =
        ledgersIn(account, months).filter { it.transfer != null }
            .flatMap { l -> l.entries.map { TransferEntry(EntryKey.of(it), l.income) } }

    /**
     * Makes the recurring notes the user asked for while reviewing ([ImportEntry.newType]) and points
     * their lines at them, so the plain-note path below does the rest. A note of that name already
     * there (an earlier line of the same import, or one made meanwhile) is reused, not duplicated.
     */
    private suspend fun resolveNewRecurring(account: String, lines: List<ImportEntry>): List<ImportEntry> {
        if (lines.none { it.newType != null && it.noteId == null }) return lines
        val ids = mutableMapOf<Triple<Int, String, ExpenseType>, String>()
        return lines.map { line ->
            val type = line.newType
            if (type == null || line.noteId != null || line.standalone) return@map line
            val id = ids.getOrPut(Triple(line.year, line.title.lowercase(), type)) {
                val base = sanitize(line.title).ifBlank { "Despesa" }
                var candidate = base
                var n = 2
                while (true) {
                    val content = readExisting(account, "$candidate.md")
                    if (content == null) {
                        // The lines being filed supply their own months' amounts (see withAddedLines), so
                        // those months start empty rather than at the bill's amount, or they'd count twice.
                        val own = lines.filter { it.newType == type && it.noteId == null && it.year == line.year && it.title.equals(line.title, ignoreCase = true) }
                            .map { it.month }.toSet()
                        val repeats = if (type == ExpenseType.RECURRING_FIXED) {
                            Month.ALL.associateWith { m -> if (m in line.newMonths && m !in own) line.newAmount else null }
                        } else {
                            Month.ALL.associateWith { null }
                        }
                        val note = Expense.empty(account, line.year, type).copy(
                            id = candidate,
                            title = line.title.trim().ifBlank { base },
                            category = line.category,
                            amounts = repeats,
                        )
                        storage.write(account, "$candidate.md", ExpenseMapper.write(null, null, note, links))
                        break
                    }
                    // Reuse a plain note of the same kind; a ledger or another kind keeps its name.
                    val same = !LedgerMapper.isLedger(content) &&
                        ExpenseMapper.read(candidate, account, content, line.year).type == type
                    if (same) break
                    candidate = "$base ${n++}"
                }
                candidate
            }
            line.copy(noteId = id, newType = null)
        }
    }

    // --- moving a purchase into or out of a group ---

    /**
     * Moves [entry] from the group [from] into the group titled [toTitle] of the same month, which
     * is created when the month has none by that name. Returns the two ledgers as saved, or null
     * when the destination is [from] itself.
     */
    suspend fun moveEntry(from: Ledger, entry: LedgerEntry, toTitle: String): Pair<Ledger, Ledger>? = fileLock.withLock {
        val id = Ledger.idFor(from.year, from.month, toTitle)
        if (id == from.id || toTitle.isBlank()) return@withLock null
        val source = from.copy(entries = from.entries.minusFirst(entry))
        val existingContent = readExisting(from.account, "$id.md")
        val existing = existingContent?.let { LedgerMapper.read(id, from.account, it, from.year) }
        val target = (
            existing ?: from.copy(id = id, title = Ledger.sanitizeTitle(toTitle), entries = emptyList())
            ).let { it.copy(entries = it.entries + entry) }
        // The destination first: a failure between the writes leaves the purchase twice, not nowhere.
        writeLedger(target, existingContent)
        writeLedger(source)
        source to target
    }

    /**
     * Moves [entry] from the group [from] into the recurring expense [target], in the group's month:
     * that month's value becomes the purchase or grows by it ([mode]), and is marked paid. The
     * purchase is also kept as a row in the note's body, so importing the same statement again
     * doesn't bring it back. Returns the group and the note as saved, or null — touching nothing —
     * when [target] is not a recurring note of the group's year.
     */
    suspend fun moveEntryToRecurring(
        from: Ledger,
        entry: LedgerEntry,
        target: Expense,
        mode: MergeMode,
    ): Pair<Ledger, Expense>? = fileLock.withLock {
        if (from.income || target.ledger || target.year != from.year) return@withLock null
        val content = runCatching { storage.read(from.account, "${target.id}.md") }.getOrNull() ?: return@withLock null
        if (LedgerMapper.isLedger(content)) return@withLock null
        val current = ExpenseMapper.read(target.id, from.account, content, from.year)
        if (current.type != ExpenseType.RECURRING_FIXED && current.type != ExpenseType.RECURRING_VARIABLE) return@withLock null

        val updated = current.copy(
            amounts = current.amounts + (from.month to mergedAmount(current.amounts[from.month], entry.amount, mode)),
            paid = current.paid + (from.month to true),
        )
        // The note first: a failure between the two writes leaves the purchase in both places, not in neither.
        val text = LedgerMapper.withAppendedRows(ExpenseMapper.write(content, current, updated, links), listOf(entry))
        storage.write(from.account, "${target.id}.md", text)
        cache.upsertAll(listOf(updated))
        val source = writeLedger(from.copy(entries = from.entries.minusFirst(entry)))
        source to updated
    }

    /**
     * Takes [entry] out of the group [from] and files it as a note of its own — an eventual expense
     * (or income) in that month, already paid. The date stays in a table in the note's body, so the
     * line is still recognised as imported. Returns the group as saved and the new note.
     */
    suspend fun ungroupEntry(from: Ledger, entry: LedgerEntry): Pair<Ledger, Expense> = fileLock.withLock {
        val source = from.copy(entries = from.entries.minusFirst(entry))
        val note = writeStandalone(from.account, from.year, from.month, from.income, entry.note.ifBlank { from.title }, from.category, entry)
        writeLedger(source)
        source to note
    }

    /**
     * Folds the plain one-off [expense] into the group titled [toTitle] of its month and removes its
     * note. Returns the group, or null — leaving the note exactly as it was — when the note isn't a
     * single-month one-off or holds anything (prose, keys of its own) that the move would lose.
     */
    suspend fun groupExpense(expense: Expense, toTitle: String): Ledger? = fileLock.withLock {
        val month = expense.groupableMonth ?: return@withLock null
        val content = runCatching { storage.read(expense.account, "${expense.id}.md") }.getOrNull() ?: return@withLock null
        if (!ExpenseMapper.holdsNothingToLose(content) || toTitle.isBlank()) return@withLock null

        val amount = expense.amounts.getValue(month) ?: return@withLock null
        val kept = LedgerMapper.tableEntries(content)
        val entries = if (kept.isNotEmpty() && round(kept.sumOf { it.amount } * 100) == round(amount * 100)) {
            kept
        } else {
            listOf(LedgerEntry(LedgerEntry.dateOf(expense.year, month.number, 1), expense.title, amount))
        }
        val id = Ledger.idFor(expense.year, month, toTitle)
        val existingContent = readExisting(expense.account, "$id.md")
        val existing = existingContent?.let { LedgerMapper.read(id, expense.account, it, expense.year) }
        val target = (
            existing ?: Ledger(
                id = id,
                account = expense.account,
                title = Ledger.sanitizeTitle(toTitle),
                category = expense.category,
                year = expense.year,
                month = month,
                entries = emptyList(),
                income = expense.isIncome,
            )
            ).let { it.copy(entries = it.entries + entries) }
        writeLedger(target, existingContent)
        storage.delete(expense.account, "${expense.id}.md")
        cache.deleteMissing(expense.account, cache.ids(expense.account).toSet() - expense.id)
        target
    }

    private suspend fun writeLedger(ledger: Ledger, existingContent: String? = null): Ledger {
        val current = existingContent ?: readExisting(ledger.account, "${ledger.id}.md")
        storage.write(ledger.account, "${ledger.id}.md", LedgerMapper.write(current, ledger, links))
        cache.upsertAll(listOf(ledger.toExpense()))
        return ledger
    }

    /** Writes one purchase as a note of its own; its name never collides with a note already there. */
    private suspend fun writeStandalone(
        account: String,
        year: Int,
        month: Month,
        income: Boolean,
        title: String,
        category: String?,
        entry: LedgerEntry,
    ): Expense {
        val taken = storage.listNotes(account).map { it.removeSuffix(".md") }.toSet()
        val base = sanitize(title).ifBlank { "Despesa" }
        var id = base
        var n = 2
        while (id in taken) id = "$base ${n++}"
        val note = Expense.empty(account, year, if (income) ExpenseType.INCOME else ExpenseType.EVENTUAL).copy(
            id = id,
            title = title.trim().ifBlank { base },
            category = category,
            amounts = Month.ALL.associateWith { if (it == month) entry.amount else null },
            paid = Month.ALL.associateWith { it == month },
        )
        val text = LedgerMapper.withAppendedRows(ExpenseMapper.write(null, null, note, links), listOf(entry))
        storage.write(account, "$id.md", text)
        cache.upsertAll(listOf(note))
        return note
    }

    private fun <T> List<T>.minusFirst(item: T): List<T> {
        val i = indexOf(item)
        return if (i < 0) this else toMutableList().apply { removeAt(i) }
    }

    /**
     * [this] with each line's amount in its month, and those months marked paid/received. A month
     * neither paid nor holding a row in [kept] only has a forecast, which the real charge replaces —
     * adding to it would count the same bill twice. Any other month grows by the line.
     */
    private fun Expense.withAddedLines(lines: List<ImportEntry>, kept: List<LedgerEntry>): Expense {
        val sums = lines.groupBy { it.month }.mapValues { (_, l) -> l.sumOf { it.entry.amount } }
        return copy(
            amounts = amounts + sums.mapValues { (m, s) ->
                val prefix = LedgerEntry.dateOf(year, m.number, 1).dropLast(2)
                val settled = isPaid(m) || kept.any { it.date.startsWith(prefix) }
                val before = if (settled) amounts[m] ?: 0.0 else 0.0
                round((before + s) * 100) / 100
            },
            // Statement lines are money that has already moved.
            paid = paid + sums.mapValues { true },
        )
    }

    /** How many times each row already sits in any of the account's notes for [months]. */
    suspend fun existingEntryCounts(account: String, months: Set<Pair<Int, Month>>): Map<EntryKey, Int> =
        ImportDedup.count(entriesIn(account, months))

    /**
     * The rows the account already holds: every ledger of [months], plus the rows kept in the body
     * of plain notes (see [LedgerMapper.withAppendedRows]) — a key includes the date, so those need
     * no month filter.
     */
    private suspend fun entriesIn(account: String, months: Set<Pair<Int, Month>>): List<LedgerEntry> {
        if (months.isEmpty()) return emptyList()
        return storage.listNotes(account).flatMap { file ->
            val content = storage.read(account, file)
            val ledger = LedgerMapper.read(file.removeSuffix(".md"), account, content, months.first().first)
            when {
                ledger != null -> if ((ledger.year to ledger.month) in months) ledger.entries else emptyList()
                else -> LedgerMapper.tableEntries(content)
            }
        }
    }

    /** Rewrites a ledger's rows (used when removing an entry); the total follows automatically. */
    suspend fun saveLedger(ledger: Ledger): Ledger = fileLock.withLock {
        val existingContent = readExisting(ledger.account, "${ledger.id}.md")
        storage.write(ledger.account, "${ledger.id}.md", LedgerMapper.write(existingContent, ledger, links))
        cache.upsertAll(listOf(ledger.toExpense()))
        ledger
    }

    /**
     * Renames the group [ledger] to [newTitle]: the note moves to `<year> <Mon> - <newTitle>.md`
     * with everything in it kept. Returns the renamed group, or null — touching nothing — when the
     * title is blank or another group of that month already has it.
     */
    suspend fun renameLedger(ledger: Ledger, newTitle: String): Ledger? = fileLock.withLock {
        val title = Ledger.sanitizeTitle(newTitle)
        val id = Ledger.idFor(ledger.year, ledger.month, title)
        if (title.isBlank()) return@withLock null
        if (id == ledger.id) return@withLock ledger
        val taken = storage.listNotes(ledger.account).map { it.removeSuffix(".md") }
        // Only the case differs: on a case-insensitive disk that is the same file, so it can't be "taken".
        val sameFile = id.equals(ledger.id, ignoreCase = true)
        if (!sameFile && taken.any { it.equals(id, ignoreCase = true) }) return@withLock null

        val content = readExisting(ledger.account, "${ledger.id}.md")
        val renamed = ledger.copy(id = id, title = title)
        val text = LedgerMapper.write(content, renamed, links)
        if (sameFile) storage.delete(ledger.account, "${ledger.id}.md")
        try {
            storage.write(ledger.account, "$id.md", text)
        } catch (e: Exception) {
            // The old name is already gone when only the case changed: put the note back.
            if (sameFile && content != null) storage.write(ledger.account, "${ledger.id}.md", content)
            throw e
        }
        if (!sameFile) storage.delete(ledger.account, "${ledger.id}.md")
        cache.upsertAll(listOf(renamed.toExpense()))
        cache.deleteMissing(ledger.account, cache.ids(ledger.account).toSet() - ledger.id)
        renamed
    }

    /** Files [ledger] under [category] (null for none); a category with no note yet gets one. */
    suspend fun setLedgerCategory(ledger: Ledger, category: String?): Ledger {
        category?.let { ensureCategories(listOf(it)) }
        return saveLedger(ledger.copy(category = category))
    }

    /** Instant read straight from the cache (may be empty until [syncAccount] runs). */
    suspend fun cachedExpenses(account: String): List<Expense> = cache.expenses(account)

    /** Re-reads every note from disk into the cache and prunes deleted ones; returns the fresh list. */
    suspend fun syncAccount(account: String, fallbackYear: Int): List<Expense> {
        refreshLinks(account)
        val fresh = loadExpenses(account, fallbackYear)
        cache.upsertAll(fresh)
        cache.deleteMissing(account, fresh.map { it.id }.toSet())
        return fresh
    }

    suspend fun paidTotal(account: String, year: Int): Double = cache.paidTotal(account, year)

    suspend fun receivedTotal(account: String, year: Int): Double = cache.receivedTotal(account, year)

    /** Writes [updated] to the cache immediately (fast), assigning an id when it is new. */
    suspend fun cacheSave(updated: Expense): Expense {
        val id = updated.id.ifBlank { uniqueId(updated) }
        val resolved = updated.copy(id = id)
        cache.upsertAll(listOf(resolved))
        return resolved
    }

    /**
     * Flushes [resolved] to its markdown file, preserving unknown frontmatter/body from [original].
     *
     * Ledger-backed rows are skipped: their amount is the sum of a table this writer knows nothing
     * about, so rewriting them as a plain note would silently drop every purchase. They are edited
     * through [addOneOff]/[saveLedger] instead.
     */
    suspend fun persist(original: Expense?, resolved: Expense) {
        if (resolved.ledger) return
        resolved.category?.let { ensureCategories(listOf(it)) }
        fileLock.withLock {
            val originalContent = original?.takeIf { it.id.isNotBlank() }
                ?.let { readExisting(it.account, "${it.id}.md") }
            val content = ExpenseMapper.write(originalContent, original, resolved, links)
            storage.write(resolved.account, "${resolved.id}.md", content)
        }
    }

    /** Convenience: cache + file in one call (used by tests and non-UI paths). */
    suspend fun save(original: Expense?, updated: Expense): Expense {
        val resolved = cacheSave(updated)
        persist(original, resolved)
        return resolved
    }

    // --- account metadata (vault-root file) ---

    suspend fun accountMeta(account: String): AccountMeta =
        AccountMeta.read(account, runCatching { storage.readRootFile("$account.md") }.getOrNull())

    /** [accountMeta] for rewriting: a root note that cannot be read throws instead of passing for empty. */
    private suspend fun storedMeta(account: String): AccountMeta =
        AccountMeta.read(account, storage.readRootFile("$account.md"))

    suspend fun setInitialBalance(account: String, year: Int, value: Double?): AccountMeta {
        val updated = storedMeta(account).withInitialBalance(year, value)
        storage.writeRootFile("$account.md", updated.serialize())
        return updated
    }

    /** Notes [record] in the account's root note, so the statement shows as already imported. */
    suspend fun recordImport(account: String, record: ImportRecord): AccountMeta {
        val updated = storedMeta(account).withImport(record)
        storage.writeRootFile("$account.md", updated.serialize())
        return updated
    }

    suspend fun setAccountTitle(account: String, title: String): AccountMeta {
        val updated = storedMeta(account).withTitle(title)
        storage.writeRootFile("$account.md", updated.serialize())
        return updated
    }

    suspend fun setCurrency(account: String, currency: Currency): AccountMeta {
        val updated = storedMeta(account).withCurrency(currency)
        storage.writeRootFile("$account.md", updated.serialize())
        return updated
    }

    /** Edits the account's display title and currency together, in one read-modify-write. */
    suspend fun updateAccount(account: String, title: String, currency: Currency): AccountMeta {
        val updated = storedMeta(account).withTitle(title).withCurrency(currency)
        storage.writeRootFile("$account.md", updated.serialize())
        return updated
    }

    // --- categories (notes in the `categories/` folder) ---

    /** Every category note in the vault, ordered as they should read. */
    suspend fun categories(): List<Category> {
        val files = runCatching { storage.listNotes(CategoryMeta.FOLDER) }.getOrDefault(emptyList())
        return files.mapNotNull { fileName ->
            val slug = fileName.removeSuffix(".md")
            val content = runCatching { storage.read(CategoryMeta.FOLDER, fileName) }.getOrNull()
            content?.let { CategoryMeta.read(slug, it).toCategory() }
        }.sortedBy { it.title.lowercase() }
    }

    suspend fun categoryMeta(slug: String): CategoryMeta =
        CategoryMeta.read(slug, runCatching { storage.read(CategoryMeta.FOLDER, "$slug.md") }.getOrNull())

    /**
     * Gives every one of [slugs] a note if it doesn't have one, so no link the app writes dangles.
     *
     * An existing note is never touched: its title and description are the user's, and re-running
     * this must not stamp a derived title over one they wrote.
     */
    suspend fun ensureCategories(slugs: Collection<String>): List<Category> {
        val existing = storage.listNotes(CategoryMeta.FOLDER)
            .map { it.removeSuffix(".md") }
            .toSet()
        val created = mutableListOf<Category>()
        for (slug in slugs.distinct().filter { it.isNotBlank() && it !in existing }) {
            val meta = CategoryMeta.create(slug)
            runCatching { storage.write(CategoryMeta.FOLDER, "$slug.md", meta.serialize()) }
                .onSuccess { created.add(meta.toCategory()) }
        }
        if (created.isNotEmpty()) catalog = (catalog + created).sortedBy { it.title.lowercase() }
        return created
    }

    /**
     * The category notes as of the last [refreshLinks] — enough to put a title on screen without
     * re-reading the folder after every keystroke. The notes remain the source of truth; this is the
     * same stale-while-revalidate bargain the expense cache makes.
     */
    fun cachedCategories(): List<Category> = catalog

    /** The titles the app stamps onto the links it writes, read from the metadata notes. */
    suspend fun refreshLinks(account: String): VaultLinks {
        catalog = runCatching { categories() }.getOrDefault(emptyList())
        val title = runCatching { accountMeta(account).title }.getOrNull() ?: account
        return VaultLinks.of(catalog, mapOf(account to title)).also { links = it }
    }

    /** The note's text, or null when there is none. One that is there but cannot be read throws. */
    private suspend fun readExisting(account: String, fileName: String): String? =
        try {
            storage.read(account, fileName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (storage.listNotes(account).any { it.equals(fileName, ignoreCase = true) }) throw e
            null
        }

    private suspend fun uniqueId(expense: Expense): String {
        val base = sanitize(expense.title).ifBlank { "Despesa" }
        val existing = cache.ids(expense.account).toSet()
        if (base !in existing) return base
        var n = 2
        while ("$base $n" in existing) n++
        return "$base $n"
    }

    private fun sanitize(name: String): String =
        name.trim().replace(Regex("""[\\/:*?"<>|]"""), "-").trim()
}

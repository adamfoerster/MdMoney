package com.mdmoney.ui

import com.mdmoney.data.AccountMeta
import com.mdmoney.data.AppSettings
import com.mdmoney.data.CacheDb
import com.mdmoney.data.DecimalSeparator
import com.mdmoney.data.MoveResult
import com.mdmoney.data.PickedFolder
import com.mdmoney.data.hasVaultData
import com.mdmoney.data.VaultRepository
import com.mdmoney.data.VaultStorage
import com.mdmoney.domain.Category
import com.mdmoney.domain.Currency
import com.mdmoney.domain.Expense
import com.mdmoney.domain.ExpenseType
import com.mdmoney.domain.Ledger
import com.mdmoney.domain.LedgerEntry
import com.mdmoney.domain.MergeMode
import com.mdmoney.domain.Month
import com.mdmoney.importer.ImportPlatform
import com.mdmoney.platform.currentDay
import com.mdmoney.platform.currentMonth
import com.mdmoney.platform.currentYear
import com.mdmoney.platform.ioDispatcher
import com.mdmoney.platform.systemLanguage
import com.mdmoney.ui.i18n.Language
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Setup : Screen
    data object Settings : Screen
    data object Accounts : Screen

    /** The tabbed shell shown once an account is open (Home / Annual / Reports / Settings). */
    data object AccountShell : Screen

    /** Reading a bank statement or card bill PDF into the open account. */
    data object Import : Screen
}

/** Bottom-navigation destinations inside an open account. */
enum class HomeTab { HOME, ANNUAL, REPORTS, SETTINGS }

/** A newly picked folder waiting for the user to say what happens to the current vault's files. */
data class VaultChange(
    val folder: String,
    /** True when the new folder already holds data in the app's format, so it can simply be loaded. */
    val canLoad: Boolean,
)

/** Outcome of a vault change or reload, shown on the settings screen. */
sealed interface VaultNotice {
    data object Reloaded : VaultNotice
    data object Failed : VaultNotice
    data class Conflicts(val paths: List<String>) : VaultNotice
    data class NotDeleted(val paths: List<String>) : VaultNotice
}

/** The starting point + context for the add/edit expense sheet. */
data class EditorState(
    val isNew: Boolean,
    val original: Expense?,
    val initial: Expense,
    val defaultMonth: Month? = null,
)

/**
 * The add-one-off sheet: a single purchase to append to a month's ledger.
 *
 * [knownGroups] and [knownCategories] are what the account already uses, so recording another coffee
 * is a tap rather than retyping "Alimentação".
 */
data class OneOffState(
    val month: Month,
    val date: String,
    val group: String = "",
    val knownGroups: List<String> = emptyList(),
    val knownCategories: List<Category> = emptyList(),
    /**
     * True when the sheet was opened from a group's ledger (rather than the month's quick-add), so
     * saving returns to that ledger with the new purchase in it rather than dropping back to the list.
     */
    val reopenLedger: Boolean = false,
    /** The other accounts of the vault, which a transfer can go to. */
    val otherAccounts: List<String> = emptyList(),
    /** The real today (`YYYYMMDD`), behind the "Today" / "Yesterday" chips. */
    val today: String = date,
    val year: Int = 0,
    val accountTitle: String = "",
    /** Category slugs the account uses most, for the category picker. */
    val mostUsed: List<String> = emptyList(),
)

data class UiState(
    val language: Language,
    val decimalSeparator: DecimalSeparator,
    val followSystem: Boolean,
    val hasVault: Boolean,
    val vaultLabel: String?,
    val screen: Screen,
    val tab: HomeTab = HomeTab.HOME,
    val accounts: List<String> = emptyList(),
    val selectedAccount: String? = null,
    val year: Int,
    /** The open account's display title (from its root note); folder name when it has none. */
    val accountTitle: String? = null,
    val availableYears: List<Int> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val homeMonth: Month,
    /** Home's picked months or day range; null is the usual single [homeMonth]. */
    val period: Period? = null,
    /** The ledgers whose purchases a day range splits, by note id — read when the range is set. */
    val periodLedgers: Map<String, Ledger> = emptyMap(),
    /** Opening balance of the year the [period] starts in; null when that year has none. */
    val periodInitial: Double? = null,
    val initialBalance: Double? = null,
    val balance: Double? = null,
    val loading: Boolean = false,
    val editor: EditorState? = null,
    val oneOff: OneOffState? = null,
    val ledger: Ledger? = null,
    /** The vault's category notes, which put a title on every `[[casa|Casa]]` the notes carry. */
    val categories: List<Category> = emptyList(),
    /** The open account's currency; drives the symbol shown on every figure. [Currency.NONE] shows none. */
    val currency: Currency = Currency.NONE,
    /** The category being read on the Reports tab; null is the list of all of them. */
    val openCategory: String? = null,
    /** False when the platform offers no statement import. */
    val canImport: Boolean = false,
    /** Something the user asked for that could not be done, to be told once. */
    val notice: Notice? = null,
    /** The accounts list's per-account balance and unpaid recurring bills, by account folder name. */
    val summaries: Map<String, AccountSummary> = emptyMap(),
    /** Masks balances and recurring amounts on the accounts list. */
    val hideAmounts: Boolean = false,
    val vaultChange: VaultChange? = null,
    /** A vault change or reload is running. */
    val vaultBusy: Boolean = false,
    val vaultNotice: VaultNotice? = null,
)

enum class Notice { CANNOT_GROUP, CANNOT_MOVE, CANNOT_RENAME, SAVE_FAILED }

/**
 * Single app-wide state holder. Plain class exposing a [StateFlow] and intent methods (no AndroidX
 * ViewModel, no DI framework) so it compiles unchanged for Android, iOS, desktop, and later wasmJs.
 *
 * Reads are served from a SQLite cache for instant paint; edits update the cache synchronously and
 * flush to the markdown files asynchronously (files remain the source of truth).
 */
class AppModel(
    private val storage: VaultStorage,
    private val settings: AppSettings,
    private val scope: CoroutineScope,
    dbPath: String,
    private val initialAccount: String? = null,
    importPlatform: ImportPlatform? = null,
) {
    private val repo = VaultRepository(storage, CacheDb(dbPath))

    private val thisYear: Int = currentYear()
    private val thisMonth: Month = Month.ALL.first { it.number == currentMonth() }

    /** Parsed metadata for the open account (opening balances); null when none/unopened. */
    private var meta: AccountMeta? = null

    private val _state = MutableStateFlow(
        UiState(
            language = resolveLanguage(),
            decimalSeparator = DecimalSeparator.fromCode(settings.decimalSeparator()),
            followSystem = settings.language() == null,
            hasVault = storage.hasVault(),
            vaultLabel = storage.vaultLabel(),
            screen = if (storage.hasVault()) Screen.Accounts else Screen.Setup,
            year = thisYear,
            homeMonth = thisMonth,
            canImport = importPlatform != null,
            hideAmounts = settings.hideAmounts(),
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Statement import, where the platform provides one. */
    val statementImport: StatementImportModel? = importPlatform?.let { platform ->
        StatementImportModel(
            platform = platform,
            settings = settings,
            repo = repo,
            scope = scope,
            fallbackYear = { thisYear },
            onImported = { account -> if (account == _state.value.selectedAccount) refreshFromCache(account) },
        )
    }

    init {
        if (storage.hasVault()) scope.launch {
            _state.update { it.copy(loading = true) }
            val accounts = runCatching { repo.accounts() }.getOrDefault(emptyList())
            _state.update { it.copy(accounts = accounts, loading = false) }
            loadSummaries(accounts)
            // Optional deep link: open a specific account straight away.
            initialAccount?.takeIf { it in accounts }?.let { openAccount(it) }
        }
    }

    private fun resolveLanguage(): Language =
        Language.fromCode(settings.language())
            ?: Language.fromCode(systemLanguage())
            ?: Language.EN

    // --- Navigation ---

    fun openSettings() = _state.update { it.copy(screen = Screen.Settings, vaultNotice = null) }

    fun selectTab(tab: HomeTab) = _state.update { it.copy(tab = tab, vaultNotice = null) }

    fun switchAccount() {
        val leaving = _state.value.selectedAccount
        _state.update {
            it.copy(
                screen = Screen.Accounts, selectedAccount = null, editor = null, openCategory = null,
                period = null, periodLedgers = emptyMap(), periodInitial = null,
            )
        }
        // Whatever was edited inside the account has to show on the list it returns to.
        leaving?.let { scope.launch { refreshSummary(it) } }
    }

    /** Opens statement import for the open account. */
    fun openImport() {
        val account = _state.value.selectedAccount ?: return
        val importer = statementImport ?: return
        importer.start(account)
        _state.update { it.copy(screen = Screen.Import) }
    }

    /** Leaves statement import, stopping any reading still under way. */
    fun closeImport() {
        statementImport?.cancel()
        _state.update { it.copy(screen = Screen.AccountShell) }
    }

    // --- Reports ---

    /** Opens one category's year: everything filed under it, and what it cost month by month. */
    fun openCategory(slug: String) = _state.update { it.copy(openCategory = slug) }

    fun closeCategory() = _state.update { it.copy(openCategory = null) }

    fun back() = _state.update {
        val target = when (it.screen) {
            Screen.Settings -> if (it.hasVault) Screen.Accounts else Screen.Setup
            Screen.AccountShell -> Screen.Accounts
            Screen.Import -> Screen.AccountShell
            else -> it.screen
        }
        it.copy(screen = target, editor = null)
    }

    // --- Vault ---

    /** The folder behind [UiState.vaultChange]. */
    private var picked: PickedFolder? = null

    fun pickVault() = scope.launch {
        _state.update { it.copy(vaultNotice = null) }
        val folder = runCatching { storage.pickFolder() }.getOrNull() ?: return@launch
        if (folder.isCurrent) return@launch
        picked = folder
        // With nothing in the current vault there is nothing to ask about.
        val hasData = storage.hasVault() && runCatching { storage.hasVaultData() }.getOrDefault(false)
        if (!hasData) {
            switchVault(move = false)
            return@launch
        }
        val canLoad = runCatching { folder.storage.hasVaultData() }.getOrDefault(false)
        val label = folder.storage.vaultLabel().orEmpty()
        _state.update { it.copy(vaultChange = VaultChange(label, canLoad)) }
    }

    /** Takes the current vault's files along to the new folder. */
    fun moveToNewVault() = scope.launch { switchVault(move = true) }

    /** Leaves the current files where they are and shows only what the new folder holds. */
    fun loadNewVault() = scope.launch { switchVault(move = false) }

    fun cancelVaultChange() {
        if (_state.value.vaultBusy) return
        picked = null
        _state.update { it.copy(vaultChange = null) }
    }

    private suspend fun switchVault(move: Boolean) {
        val folder = picked ?: return
        if (_state.value.vaultBusy) return
        _state.update { it.copy(vaultBusy = true) }
        val result = runCatching { repo.switchVault(folder, move) }.getOrNull()
        picked = null
        if (result !is MoveResult.Moved) {
            val notice = if (result is MoveResult.Conflicts) VaultNotice.Conflicts(result.paths) else VaultNotice.Failed
            _state.update { it.copy(vaultChange = null, vaultBusy = false, vaultNotice = notice) }
            return
        }
        meta = null
        statementImport?.cancel()
        // A fresh state, keeping only what belongs to the app rather than to the vault.
        _state.update {
            UiState(
                language = it.language,
                decimalSeparator = it.decimalSeparator,
                followSystem = it.followSystem,
                hasVault = true,
                vaultLabel = storage.vaultLabel(),
                screen = Screen.Accounts,
                year = thisYear,
                homeMonth = thisMonth,
                canImport = it.canImport,
                hideAmounts = it.hideAmounts,
            )
        }
        refreshAccounts().join()
        // Stay on Settings' behalf only when there is something to report.
        if (result.notDeleted.isNotEmpty()) {
            _state.update { it.copy(screen = Screen.Settings, vaultNotice = VaultNotice.NotDeleted(result.notDeleted)) }
        }
    }

    /** Forgets everything read so far and loads it again from the files. */
    fun reload() = scope.launch {
        if (_state.value.vaultBusy) return@launch
        _state.update { it.copy(vaultBusy = true, vaultNotice = null) }
        val result = runCatching {
            repo.forget()
            val accounts = repo.accounts()
            val account = _state.value.selectedAccount?.takeIf { it in accounts }
            meta = account?.let { repo.accountMeta(it) }
            _state.update {
                it.copy(
                    accounts = accounts,
                    summaries = emptyMap(),
                    selectedAccount = account,
                    screen = if (account == null && it.screen == Screen.AccountShell) Screen.Accounts else it.screen,
                    currency = meta?.currency ?: Currency.NONE,
                    accountTitle = account?.let { name -> meta?.title ?: name },
                    expenses = emptyList(),
                    categories = emptyList(),
                    period = null,
                    periodLedgers = emptyMap(),
                    periodInitial = null,
                    ledger = null,
                    editor = null,
                    oneOff = null,
                    openCategory = null,
                )
            }
            account?.let {
                repo.syncAccount(it, thisYear)
                refreshFromCache(it)
            }
            loadSummaries(accounts)
        }
        val notice = if (result.isSuccess) VaultNotice.Reloaded else VaultNotice.Failed
        _state.update { it.copy(vaultBusy = false, vaultNotice = notice) }
    }

    private fun refreshAccounts() = scope.launch {
        _state.update { it.copy(loading = true) }
        val accounts = runCatching { repo.accounts() }.getOrDefault(emptyList())
        _state.update { it.copy(accounts = accounts, loading = false) }
        loadSummaries(accounts)
    }

    fun createAccount(name: String, currency: Currency = Currency.NONE, initialBalance: Double? = null) = scope.launch {
        if (name.isBlank()) return@launch
        saving {
            repo.createAccount(name)
            // Persist the chosen currency before opening, so the first paint already shows its symbol.
            if (currency.hasSymbol) repo.setCurrency(name.trim(), currency)
            initialBalance?.let { repo.setInitialBalance(name.trim(), thisYear, it) }
        }
        refreshAccounts().join()
        openAccount(name.trim())
    }

    // --- Account shell ---

    /** Opens [account] into the tabbed shell: instant cache paint, then a background disk sync. */
    fun openAccount(account: String) = scope.launch {
        meta = runCatching { repo.accountMeta(account) }.getOrNull()
        _state.update {
            it.copy(
                selectedAccount = account,
                screen = Screen.AccountShell,
                tab = HomeTab.HOME,
                loading = true,
                openCategory = null,
                currency = meta?.currency ?: Currency.NONE,
                accountTitle = meta?.title ?: account,
            )
        }
        refreshFromCache(account)
        runCatching { repo.syncAccount(account, thisYear) }
        refreshFromCache(account)
        _state.update { it.copy(loading = false) }
    }

    fun setYear(year: Int) = scope.launch {
        _state.update { it.copy(year = year) }
        _state.value.selectedAccount?.let { recomputeBalance(it) }
    }

    // --- Accounts list summary ---

    /** Paints every account's summary from the cache, then again once each has synced from disk. */
    private suspend fun loadSummaries(accounts: List<String>) {
        accounts.forEach { refreshSummary(it) }
        accounts.forEach { account ->
            runCatching { repo.syncAccount(account, thisYear) }
            refreshSummary(account)
        }
    }

    private suspend fun refreshSummary(account: String) {
        val summary = runCatching {
            val accountMeta = repo.accountMeta(account)
            val initial = accountMeta.initialBalance(thisYear)
            val received = repo.receivedTotal(account, thisYear)
            val paid = repo.paidTotal(account, thisYear)
            AccountSummary(
                title = accountMeta.title,
                currency = accountMeta.currency,
                balance = initial?.let { it + received - paid },
                month = thisMonth,
                pending = pendingRecurring(repo.cachedExpenses(account), thisYear, thisMonth),
            )
        }.getOrNull() ?: return
        _state.update { it.copy(summaries = it.summaries + (account to summary)) }
    }

    /** Accounts list: marks a recurring bill paid for the current month. Nothing else is editable there. */
    fun markPaidThisMonth(expense: Expense) {
        if (expense.isPaid(thisMonth)) return
        val updated = expense.copy(paid = expense.paid.toMutableMap().apply { put(thisMonth, true) })
        scope.launch {
            val resolved = runCatching { repo.cacheSave(updated) }.getOrNull() ?: return@launch
            refreshSummary(expense.account)
            persistAsync(expense, resolved)
        }
    }

    /** Accounts list: types in a variable bill's amount for the current month. */
    fun setVariableAmountFromList(expense: Expense, amount: Double?) {
        val updated = expense.copy(amounts = expense.amounts.toMutableMap().apply { put(thisMonth, amount) })
        scope.launch {
            val resolved = runCatching { repo.cacheSave(updated) }.getOrNull() ?: return@launch
            refreshSummary(expense.account)
            persistAsync(expense, resolved)
        }
    }

    fun setHideAmounts(hidden: Boolean) {
        settings.setHideAmounts(hidden)
        _state.update { it.copy(hideAmounts = hidden) }
    }

    fun setHomeMonth(month: Month) =
        _state.update { it.copy(homeMonth = month, period = null, periodLedgers = emptyMap(), periodInitial = null) }

    /**
     * Shows Home over [period] — picked months or a day range — or back over a single month when null.
     * A day range can cut a ledger's month in two, so those ledgers' purchases are read first; a
     * months list takes whole months and needs none.
     */
    fun setPeriod(period: Period?) = scope.launch {
        val st = _state.value
        val account = st.selectedAccount
        if (period == null || account == null) {
            _state.update { it.copy(period = null, periodLedgers = emptyMap(), periodInitial = null) }
            return@launch
        }
        val initial = meta?.initialBalance(period.firstDay / 10_000)
        val ledgers = if (period !is Period.Range) emptyMap() else {
            val edges = setOf(period.firstDay / 100, period.lastDay / 100)
            st.expenses
                .filter { e -> e.ledger && Month.ALL.any { m -> e.amounts[m] != null && e.year * 100 + m.number in edges } }
                .mapNotNull { e -> runCatching { repo.loadLedger(account, e.id, e.year) }.getOrNull() }
                .associateBy { it.id }
        }
        _state.update { it.copy(period = period, periodLedgers = ledgers, periodInitial = initial) }
    }

    private suspend fun refreshFromCache(account: String) {
        val all = runCatching { repo.cachedExpenses(account) }.getOrDefault(emptyList())
        val years = (all.map { it.year } + thisYear).distinct().sortedDescending()
        _state.update { st ->
            st.copy(
                expenses = all,
                categories = repo.cachedCategories(),
                availableYears = years,
                year = if (st.year in years) st.year else (years.firstOrNull() ?: thisYear),
            )
        }
        recomputeBalance(account)
    }

    /** Checkbook balance: what you opened the year with, plus money received, minus money paid. */
    private suspend fun recomputeBalance(account: String) {
        val year = _state.value.year
        val initial = meta?.initialBalance(year)
        val paid = runCatching { repo.paidTotal(account, year) }.getOrDefault(0.0)
        val received = runCatching { repo.receivedTotal(account, year) }.getOrDefault(0.0)
        _state.update { it.copy(initialBalance = initial, balance = initial?.let { b -> b + received - paid }) }
    }

    fun setInitialBalance(value: Double?) = scope.launch {
        val account = _state.value.selectedAccount ?: return@launch
        val year = _state.value.year
        meta = saving { repo.setInitialBalance(account, year, value) }.getOrNull() ?: meta
        recomputeBalance(account)
    }

    /**
     * Edits the open account's display title and currency together. A blank title is ignored — the
     * account keeps the one it had — while the currency (including [Currency.NONE]) always applies.
     */
    fun editAccount(title: String, currency: Currency) = scope.launch {
        val account = _state.value.selectedAccount ?: return@launch
        val cleanTitle = title.trim().ifBlank { meta?.title ?: account }
        meta = saving { repo.updateAccount(account, cleanTitle, currency) }.getOrNull() ?: meta
        _state.update {
            it.copy(currency = meta?.currency ?: it.currency, accountTitle = meta?.title ?: it.accountTitle)
        }
    }

    // --- Editing ---

    fun openAdd() = _state.update { st ->
        val account = st.selectedAccount ?: return@update st
        st.copy(
            editor = EditorState(isNew = true, original = null, initial = Expense.empty(account, st.year), defaultMonth = st.homeMonth),
        )
    }

    /**
     * Record a one-off purchase in the month currently in view. It becomes a row in that month's
     * ledger note rather than a file of its own — a month of coffees is one note, not thirty.
     */
    fun openAddOneOff(group: String = "", month: Month? = null, reopenLedger: Boolean = false) = _state.update { st ->
        if (st.selectedAccount == null) return@update st
        // A modal sheet at a time: opening this from a ledger must dismiss the ledger, or the two
        // stack and the ledger — composed last — hides the one-off sheet entirely (App.kt).
        val m = month ?: st.homeMonth
        st.copy(
            ledger = null,
            oneOff = OneOffState(
                month = m,
                date = defaultDate(st.year, m),
                group = group,
                knownGroups = st.expenses.filter { it.ledger }.map { it.title }.distinct().sorted(),
                knownCategories = st.categories,
                reopenLedger = reopenLedger,
                otherAccounts = st.accounts.filter { it != st.selectedAccount },
                today = LedgerEntry.dateOf(thisYear, thisMonth.number, currentDay()),
                year = st.year,
                accountTitle = st.accountTitle ?: st.selectedAccount.orEmpty(),
                mostUsed = mostUsedCategories(st.expenses),
            ),
        )
    }

    /**
     * Transfers [amount] (sign ignored) from the open account to [to]: it is spent here and received
     * there. [outTitle] and [inTitle] name the two groups the rows land in.
     */
    fun saveTransfer(to: String, outTitle: String, inTitle: String, date: String, note: String, amount: Double?) = scope.launch {
        val account = _state.value.selectedAccount ?: return@launch
        val month = _state.value.oneOff?.month ?: _state.value.homeMonth
        val year = _state.value.year
        _state.update { it.copy(oneOff = null) }
        if (amount == null) return@launch
        saving { repo.addTransfer(account, to, year, month, outTitle, inTitle, date, note.trim(), amount) }
        refreshFromCache(account)
        refreshSummary(to)
    }

    fun closeOneOff() = _state.update { it.copy(oneOff = null) }

    /** Today when the month in view is the current one, otherwise that month's first day. */
    private fun defaultDate(year: Int, month: Month): String =
        if (year == thisYear && month == thisMonth) {
            LedgerEntry.dateOf(year, month.number, currentDay())
        } else {
            LedgerEntry.dateOf(year, month.number, 1)
        }

    fun saveOneOff(group: String, category: String?, date: String, note: String, amount: Double?) = scope.launch {
        val account = _state.value.selectedAccount ?: return@launch
        val oneOff = _state.value.oneOff
        val month = oneOff?.month ?: _state.value.homeMonth
        val reopenLedger = oneOff?.reopenLedger == true
        val year = _state.value.year
        _state.update { it.copy(oneOff = null) }
        if (group.isBlank() || amount == null) return@launch
        val saved = saving {
            repo.addOneOff(account, year, month, group, category?.ifBlank { null }, LedgerEntry(date, note.trim(), amount))
        }.getOrNull()
        refreshFromCache(account)
        // Came from the group's ledger: return to it, now carrying the purchase just recorded.
        if (reopenLedger && saved != null) _state.update { it.copy(ledger = saved) }
    }

    // --- ledger detail ---

    /** Opens the purchases behind a ledger row (its amount is their sum, not directly editable). */
    fun openLedger(expense: Expense) = scope.launch {
        val ledger = runCatching { repo.loadLedger(expense.account, expense.id, expense.year) }.getOrNull()
        if (ledger != null) _state.update { it.copy(ledger = ledger) }
    }

    fun closeLedger() = _state.update { it.copy(ledger = null) }

    fun removeLedgerEntry(entry: LedgerEntry) = scope.launch {
        val current = _state.value.ledger ?: return@launch
        val updated = current.copy(entries = current.entries - entry)
        if (saving { repo.saveLedger(updated) }.isSuccess) _state.update { it.copy(ledger = updated) }
        _state.value.selectedAccount?.let { refreshFromCache(it) }
    }

    /**
     * Replaces one purchase in the open ledger with an edited version, keeping its position. Matched
     * by the first equal entry, so two byte-identical rows edit the earlier one — the same rule
     * [removeLedgerEntry] follows. A blank amount leaves the ledger untouched.
     */
    fun updateLedgerEntry(original: LedgerEntry, edited: LedgerEntry) = scope.launch {
        val current = _state.value.ledger ?: return@launch
        val index = current.entries.indexOf(original)
        if (index < 0) return@launch
        val updated = current.copy(
            entries = current.entries.toMutableList().apply { this[index] = edited },
        )
        if (saving { repo.saveLedger(updated) }.isSuccess) _state.update { it.copy(ledger = updated) }
        _state.value.selectedAccount?.let { refreshFromCache(it) }
    }

    /** Moves a purchase of the open group into the group titled [toTitle] (made when new). */
    fun moveLedgerEntry(entry: LedgerEntry, toTitle: String) = scope.launch {
        val current = _state.value.ledger ?: return@launch
        val moved = saving { repo.moveEntry(current, entry, toTitle) }.getOrNull() ?: return@launch
        _state.update { it.copy(ledger = moved.first) }
        _state.value.selectedAccount?.let { refreshFromCache(it) }
    }

    /**
     * Moves a purchase of the open group into the recurring expense [target], as that month's value
     * or added to it ([mode]). Says so when the target can't take it.
     */
    fun moveLedgerEntryToRecurring(entry: LedgerEntry, target: Expense, mode: MergeMode) = scope.launch {
        val current = _state.value.ledger ?: return@launch
        val moved = saving { repo.moveEntryToRecurring(current, entry, target, mode) }.getOrElse { return@launch }
        _state.update { it.copy(ledger = moved?.first ?: it.ledger, notice = if (moved == null) Notice.CANNOT_MOVE else it.notice) }
        _state.value.selectedAccount?.let { refreshFromCache(it) }
    }

    /** Renames the open group; says so when another group of the month already has that name. */
    fun renameLedger(title: String) = scope.launch {
        val current = _state.value.ledger ?: return@launch
        if (title.isBlank()) return@launch
        val renamed = saving { repo.renameLedger(current, title) }.getOrElse { return@launch }
        _state.update { it.copy(ledger = renamed ?: it.ledger, notice = if (renamed == null) Notice.CANNOT_RENAME else it.notice) }
        _state.value.selectedAccount?.let { refreshFromCache(it) }
    }

    /** Files the open group under [category] (null for none). */
    fun setLedgerCategory(category: String?) = scope.launch {
        val current = _state.value.ledger ?: return@launch
        val updated = saving { repo.setLedgerCategory(current, category) }.getOrNull() ?: return@launch
        _state.update { it.copy(ledger = updated) }
        _state.value.selectedAccount?.let { refreshFromCache(it) }
    }

    /** Takes a purchase out of the open group, as a note of its own. */
    fun ungroupLedgerEntry(entry: LedgerEntry) = scope.launch {
        val current = _state.value.ledger ?: return@launch
        val result = saving { repo.ungroupEntry(current, entry) }.getOrNull() ?: return@launch
        _state.update { it.copy(ledger = result.first) }
        _state.value.selectedAccount?.let { refreshFromCache(it) }
    }

    /** Folds a plain one-off into the group titled [toTitle] of its month; says so when it can't. */
    fun groupExpense(expense: Expense, toTitle: String) = scope.launch {
        val moved = saving { repo.groupExpense(expense, toTitle) }.getOrElse { return@launch }
        _state.update { it.copy(editor = null, notice = if (moved == null) Notice.CANNOT_GROUP else null) }
        _state.value.selectedAccount?.let { refreshFromCache(it) }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    /** Add an income entry (salary, bonus); amounts are then entered per month like a variable bill. */
    fun openAddIncome() = _state.update { st ->
        val account = st.selectedAccount ?: return@update st
        st.copy(
            editor = EditorState(
                isNew = true,
                original = null,
                initial = Expense.empty(account, st.year, ExpenseType.INCOME),
                defaultMonth = st.homeMonth,
            ),
        )
    }

    fun openEdit(expense: Expense) = _state.update {
        it.copy(editor = EditorState(isNew = false, original = expense, initial = expense))
    }

    fun closeEditor() = _state.update { it.copy(editor = null) }

    fun saveExpense(original: Expense?, draft: Expense) = scope.launch {
        val resolved = runCatching { repo.cacheSave(draft) }.getOrNull()
        _state.update { it.copy(editor = null) }
        _state.value.selectedAccount?.let { refreshFromCache(it) }
        if (resolved != null) persistAsync(original, resolved)
    }

    /** Edit a single grid cell (amount + paid) in one write. */
    fun updateCell(expense: Expense, month: Month, amount: Double?, paid: Boolean) = applyEdit(
        expense,
        expense.copy(
            amounts = expense.amounts.toMutableMap().apply { put(month, amount) },
            paid = expense.paid.toMutableMap().apply { put(month, paid) },
        ),
    )

    fun togglePaid(expense: Expense, month: Month) = applyEdit(
        expense,
        expense.copy(paid = expense.paid.toMutableMap().apply { put(month, !(expense.paid[month] ?: false)) }),
    )

    /** Home: flip the paid flag for the month currently in view. */
    fun togglePaidThisMonth(expense: Expense) = togglePaid(expense, _state.value.homeMonth)

    /** Home: set a variable expense's amount for the month currently in view. */
    fun setVariableAmountThisMonth(expense: Expense, amount: Double?) {
        val month = _state.value.homeMonth
        applyEdit(expense, expense.copy(amounts = expense.amounts.toMutableMap().apply { put(month, amount) }))
    }

    /** Cache-first edit: write the cache and repaint instantly, then flush the file asynchronously. */
    private fun applyEdit(original: Expense, updated: Expense) = scope.launch {
        val resolved = runCatching { repo.cacheSave(updated) }.getOrNull() ?: return@launch
        _state.value.selectedAccount?.let { refreshFromCache(it) }
        persistAsync(original, resolved)
    }

    /** Runs a change to the vault, telling the user when it did not reach the files. */
    private suspend fun <T> saving(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(notice = Notice.SAVE_FAILED) }
            Result.failure(e)
        }

    private fun persistAsync(original: Expense?, resolved: Expense) {
        scope.launch(ioDispatcher) {
            if (saving { repo.persist(original, resolved) }.isSuccess) return@launch
            // The cache already shows the edit: put back what the files really hold.
            runCatching { repo.syncAccount(resolved.account, thisYear) }
            if (_state.value.selectedAccount == resolved.account) refreshFromCache(resolved.account)
            refreshSummary(resolved.account)
        }
    }

    // --- Settings ---

    fun setLanguage(language: Language?) {
        settings.setLanguage(language?.code)
        _state.update {
            it.copy(
                language = language ?: (Language.fromCode(systemLanguage()) ?: Language.EN),
                followSystem = language == null,
            )
        }
    }

    fun setDecimalSeparator(separator: DecimalSeparator) {
        settings.setDecimalSeparator(separator.code)
        _state.update { it.copy(decimalSeparator = separator) }
    }
}

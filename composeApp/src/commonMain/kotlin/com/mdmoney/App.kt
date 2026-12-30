package com.mdmoney

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.mdmoney.data.AppSettings
import com.mdmoney.data.VaultStorage
import com.mdmoney.domain.groupTitles
import com.mdmoney.ui.mostUsedCategories
import com.mdmoney.importer.ImportPlatform
import com.mdmoney.ui.AppModel
import com.mdmoney.ui.HomeTab
import com.mdmoney.ui.MdMoneyTheme
import com.mdmoney.ui.Notice
import com.mdmoney.ui.Screen
import com.mdmoney.ui.components.ReinoTabBar
import com.mdmoney.ui.i18n.EnStrings
import com.mdmoney.ui.i18n.Strings
import com.mdmoney.ui.i18n.stringsFor
import com.mdmoney.ui.screens.AccountGridScreen
import com.mdmoney.ui.screens.AccountsScreen
import com.mdmoney.ui.screens.EditExpenseSheet
import com.mdmoney.ui.screens.HomeScreen
import com.mdmoney.ui.screens.ImportScreen
import com.mdmoney.ui.screens.LedgerSheet
import com.mdmoney.ui.screens.OneOffSheet
import com.mdmoney.ui.screens.ReportsScreen
import com.mdmoney.ui.screens.SettingsScreen
import com.mdmoney.ui.screens.SetupScreen
import com.mdmoney.ui.screens.VaultChangeDialog

/** Provides the current language's strings to the whole tree. */
val LocalStrings = staticCompositionLocalOf<Strings> { EnStrings }

/** The cents separator character (`.` or `,`) for displaying and editing amounts. */
val LocalDecimalSeparator = staticCompositionLocalOf { '.' }

/**
 * The open account's currency symbol (`R$`, `€`, `$`, a custom one, or `""` for none), prefixed onto
 * every figure. Empty by default and outside an open account, where no figures are shown anyway.
 */
val LocalCurrencySymbol = staticCompositionLocalOf { "" }

@Composable
fun App(
    storage: VaultStorage,
    settings: AppSettings,
    dbPath: String,
    initialAccount: String? = null,
    importPlatform: ImportPlatform? = null,
) {
    val scope = rememberCoroutineScope()
    val model = remember { AppModel(storage, settings, scope, dbPath, initialAccount, importPlatform) }
    val state by model.state.collectAsState()

    MdMoneyTheme {
        CompositionLocalProvider(
            LocalStrings provides stringsFor(state.language),
            LocalDecimalSeparator provides state.decimalSeparator.char,
            LocalCurrencySymbol provides state.currency.symbol,
        ) {
            // Paper extends edge-to-edge (behind the status bar / home indicator); content is inset.
            Surface(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    when (state.screen) {
                        Screen.Setup -> SetupScreen(model, state)
                        Screen.Settings -> SettingsScreen(model, state)
                        Screen.Accounts -> AccountsScreen(model, state)
                        Screen.Import -> model.statementImport?.let { ImportScreen(model, it, state) }
                        Screen.AccountShell -> Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                when (state.tab) {
                                    HomeTab.HOME -> HomeScreen(model, state)
                                    HomeTab.ANNUAL -> AccountGridScreen(model, state)
                                    HomeTab.REPORTS -> ReportsScreen(model, state)
                                    HomeTab.SETTINGS -> SettingsScreen(model, state)
                                }
                            }
                            ReinoTabBar(current = state.tab, onSelect = { model.selectTab(it) })
                        }
                    }
                    state.vaultChange?.let { VaultChangeDialog(model, it, state.vaultBusy) }
                    state.editor?.let { editor ->
                        val groups = editor.original?.let { o ->
                            o.groupableMonth?.let { groupTitles(state.expenses, it, o.isIncome) }
                        }.orEmpty()
                        EditExpenseSheet(
                            model, editor, state.categories, groups,
                            accountTitle = state.accountTitle ?: state.selectedAccount.orEmpty(),
                            year = state.year,
                            mostUsed = mostUsedCategories(state.expenses),
                        )
                    }
                    state.oneOff?.let { OneOffSheet(model, it) }
                    state.ledger?.let {
                        LedgerSheet(model, it, state.categories, state.expenses)
                    }
                    state.notice?.let { notice ->
                        AlertDialog(
                            onDismissRequest = { model.dismissNotice() },
                            text = {
                                val s = LocalStrings.current
                                Text(
                                    when (notice) {
                                        Notice.CANNOT_MOVE -> s.cannotMoveNotice
                                        Notice.CANNOT_RENAME -> s.cannotRenameNotice
                                        Notice.CANNOT_GROUP -> s.cannotGroupNotice
                                        Notice.SAVE_FAILED -> s.saveFailedNotice
                                    },
                                )
                            },
                            confirmButton = { TextButton(onClick = { model.dismissNotice() }) { Text("OK") } },
                        )
                    }
                }
            }
        }
    }
}

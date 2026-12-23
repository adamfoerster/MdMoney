package com.mdmoney.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mdmoney.LocalStrings
import com.mdmoney.ui.AppModel
import com.mdmoney.ui.VaultChange

/** Asks what should happen to the current files before switching to another vault folder. */
@Composable
fun VaultChangeDialog(model: AppModel, change: VaultChange, busy: Boolean) {
    val s = LocalStrings.current
    AlertDialog(
        onDismissRequest = { model.cancelVaultChange() },
        title = { Text(s.changeVaultTitle) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(change.folder)
                Spacer(Modifier.height(12.dp))
                Text(s.moveFilesHint)
                Spacer(Modifier.height(12.dp))
                Text(if (change.canLoad) s.loadNewHint else s.newFolderEmptyHint)
            }
        },
        confirmButton = {
            // Stacked: three actions don't fit side by side on a phone.
            Column {
                TextButton(onClick = { model.moveToNewVault() }, enabled = !busy) { Text(s.moveFiles) }
                if (change.canLoad) {
                    TextButton(onClick = { model.loadNewVault() }, enabled = !busy) { Text(s.loadNewFiles) }
                }
                TextButton(onClick = { model.cancelVaultChange() }, enabled = !busy) { Text(s.cancel) }
            }
        },
    )
}

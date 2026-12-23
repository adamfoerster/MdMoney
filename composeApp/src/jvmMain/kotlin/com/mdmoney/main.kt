package com.mdmoney

import androidx.compose.ui.graphics.decodeToImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.mdmoney.platform.JvmAppSettings
import com.mdmoney.platform.JvmPrefs
import com.mdmoney.platform.JvmVaultStorage
import java.io.File

fun main() = application {
    val prefs = JvmPrefs()
    val storage = JvmVaultStorage(prefs)
    val settings = JvmAppSettings(prefs)
    val dbPath = File(System.getProperty("user.home"), ".mdmoney/cache.db")
        .also { it.parentFile?.mkdirs() }.absolutePath
    // Title bar and taskbar; an installed app's Dock and shortcut icons come from the package.
    val icon = BitmapPainter(
        checkNotNull(object {}.javaClass.getResourceAsStream("/icon.png")).readBytes().decodeToImageBitmap(),
    )
    Window(
        onCloseRequest = ::exitApplication,
        title = "MdMoney",
        icon = icon,
    ) {
        App(storage, settings, dbPath)
    }
}

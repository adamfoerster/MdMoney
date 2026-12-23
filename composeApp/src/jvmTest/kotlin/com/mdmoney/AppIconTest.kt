package com.mdmoney

import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A platform that loses its icon still builds, just with a generic one — so assert the wiring. */
class AppIconTest {

    private val root = File(System.getProperty("mdmoney.projectRoot") ?: ".")

    private fun text(path: String) = File(root, path).readText()

    @Test
    fun desktop_packages_point_at_existing_icons() {
        val gradle = text("composeApp/build.gradle.kts")
        for (icon in listOf("icons/MdMoney.icns", "icons/MdMoney.ico")) {
            assertContains(gradle, icon)
            assertTrue(File(root, "composeApp/$icon").length() > 0, icon)
        }
        assertTrue(javaClass.getResource("/icon.png") != null, "the window icon is not on the classpath")
    }

    @Test
    fun android_manifest_declares_the_launcher_icon() {
        assertContains(text("composeApp/src/androidMain/AndroidManifest.xml"), "@mipmap/ic_launcher")
        assertTrue(File(root, "composeApp/src/androidMain/res/mipmap-anydpi-v26/ic_launcher.xml").isFile)
    }

    @Test
    fun ios_project_bundles_an_opaque_1024_icon() {
        assertContains(text("iosApp/iosApp.xcodeproj/project.pbxproj"), "Assets.xcassets in Resources")
        val icon = ImageIO.read(File(root, "iosApp/iosApp/Assets.xcassets/AppIcon.appiconset/icon.png"))
        assertEquals(1024, icon.width)
        assertEquals(1024, icon.height)
        assertFalse(icon.colorModel.hasAlpha(), "the App Store rejects an icon with alpha")
    }
}

package top.focess.keystead.client

import com.sun.jna.Native
import com.sun.jna.platform.win32.WinDef.HMENU
import com.sun.jna.win32.StdCallLibrary
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import top.focess.keystead.client.i18n.AppLocale

@EnabledOnOs(OS.WINDOWS)
class WindowsTrayTest {
    @Test
    fun rightButtonReleaseWaitsForContextMenuAndIgnoresNestedNotifications() {
        val actions = mutableListOf<TrayCommand>()
        var opened = 0
        var dismissed = 0
        val context = 0x1007b
        lateinit var events: TrayNotifications
        events = TrayNotifications(
            show = { point ->
                assertEquals(-127, point.x)
                assertEquals(880, point.y)
                opened++
                events.receive(0, context)
                events.receive(0, 0x10400)
                if (opened == 1) null else TrayCommand.QUICK_ACCESS
            },
            select = { actions.add(it) },
            dismiss = { dismissed++ },
        )
        val position = (880 shl 16) or 0xff81
        events.receive(position, 0x10204) // WM_RBUTTONDOWN
        events.receive(position, 0x10205) // WM_RBUTTONUP
        events.receive(position, 0x2007b) // another icon
        assertEquals(0, opened)
        events.receive(position, context)
        assertEquals(1, opened)
        assertEquals(1, dismissed)
        assertTrue(actions.isEmpty())
        events.receive(position, context)
        assertEquals(2, opened)
        assertEquals(1, dismissed)
        assertEquals(listOf(TrayCommand.QUICK_ACCESS), actions)
    }

    @Test
    fun mouseAndKeyboardActivationOpenTheMainWindowOnce() {
        val actions = mutableListOf<TrayCommand>()
        val events = TrayNotifications(
            show = { error("Unexpected menu") },
            select = { actions.add(it) },
            dismiss = { error("Unexpected dismissal") },
        )
        events.receive(0, 0x10202) // WM_LBUTTONUP precedes NIN_SELECT
        events.receive(0, 0x10400)
        assertEquals(listOf(TrayCommand.OPEN), actions)
        events.receive(0, 0x10401)
        assertEquals(listOf(TrayCommand.OPEN, TrayCommand.OPEN), actions)
    }

    private interface MenuReader : StdCallLibrary {
        fun GetMenuInfo(menu: HMENU, info: TrayMenuInfo): Boolean
        fun GetMenuStringW(menu: HMENU, position: Int, text: CharArray, size: Int, flags: Int): Int
        fun GetMenuState(menu: HMENU, position: Int, flags: Int): Int
        fun GetMenuItemID(menu: HMENU, position: Int): Int
        fun IsMenu(menu: HMENU): Boolean
    }

    @Test
    fun nativePopupPreservesLabelsCommandsAndAvailability() {
        val reader = Native.load("user32", MenuReader::class.java)
        val byPosition = 0x0400
        for (locale in AppLocale.entries) {
            val strings = locale.strings
            for (open in listOf(false, true)) {
                for (ready in listOf(false, true)) {
                    val popup = WindowsTrayMenu(strings, vaultOpen = open, shortcutReady = ready)
                    val handle = popup.withMenu { menu ->
                        val info = TrayMenuInfo()
                        assertTrue(reader.GetMenuInfo(menu, info))
                        assertTrue(info.dwStyle and Int.MIN_VALUE != 0, "Tray menu should omit the check-mark column")
                        fun label(position: Int): String {
                            val buffer = CharArray(128)
                            val length = reader.GetMenuStringW(menu, position, buffer, buffer.size, byPosition)
                            return buffer.concatToString(0, length)
                        }
                        val inset = "\u2002\u2002"
                        assertEquals(inset + strings.openApplication, label(0))
                        assertEquals(inset + strings.quickAccess + if (ready) "\tCtrl+Alt+K" else "", label(1))
                        assertEquals(inset + strings.lock, label(2))
                        assertEquals(open, reader.GetMenuState(menu, 2, byPosition) and 3 == 0)
                        assertTrue(reader.GetMenuState(menu, 3, byPosition) and 0x0800 != 0)
                        assertEquals(inset + strings.quit, label(4))
                        assertEquals(
                            TrayCommand.entries.map { it.id },
                            listOf(0, 1, 2, 4).map { reader.GetMenuItemID(menu, it) },
                        )
                        menu
                    }
                    assertTrue(!reader.IsMenu(assertNotNull(handle)))
                }
            }
        }
    }

    @Test
    fun nativeAwtPreservesChineseAndEnglishWithUtf8AndPackagedModules() {
        val config = requireNotNull(System.getProperty("keystead.test.awtFontConfig"))
        for (language in listOf("en", "zh")) {
            val process = ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                "-Dfile.encoding=UTF-8",
                "-Duser.language=$language",
                "-Duser.country=${if (language == "zh") "CN" else "US"}",
                "-Dsun.awt.fontconfig=$config",
                "--limit-modules=java.desktop,java.logging,java.net.http,jdk.crypto.ec",
                "--add-opens=java.desktop/sun.awt.windows=ALL-UNNAMED",
                "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
                "-cp",
                Path.of(WindowsTrayFontProbe::class.java.protectionDomain.codeSource.location.toURI()).toString(),
                WindowsTrayFontProbe::class.java.name,
                *AppLocale.entries.flatMap { locale ->
                    with(locale.strings) { listOf(openApplication, quickAccess, lock, quit) }
                }.toTypedArray(),
            ).redirectErrorStream(true).start()
            try {
                assertTrue(process.waitFor(30, TimeUnit.SECONDS), "AWT font probe timed out for $language")
                val output = process.inputStream.bufferedReader().readText()
                assertEquals(0, process.exitValue(), output)
            } finally {
                process.destroy()
            }
        }
    }
}

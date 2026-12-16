package top.focess.keystead.client

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExtensionBrowserTest {
    @Test
    fun opensOnlyTheSelectedBrowserWithItsInternalUrlAsOneArgument() {
        val home = Path.of("home with spaces").toAbsolutePath()
        val chrome = home.resolve("Applications/Google Chrome.app/Contents/MacOS/Google Chrome")
        assertEquals(
            listOf(chrome.toString(), "chrome://extensions/"),
            ExtensionBrowser.CHROME.launchCommand("Mac OS X", home = home) { it == chrome },
        )
        val edge = home.resolve("Microsoft/Edge/Application/msedge.exe")
        assertEquals(
            listOf(edge.toString(), "edge://extensions/"),
            ExtensionBrowser.EDGE.launchCommand("Windows 11", mapOf("ProgramFiles(x86)" to home.toString())) { it == edge },
        )
    }

    @Test
    fun doesNotFallBackToADifferentBrowserWhenMissing() {
        assertNull(ExtensionBrowser.EDGE.launchCommand("Mac OS X") { "Google Chrome" in it.toString() })
        assertNull(ExtensionBrowser.CHROME.launchCommand("Windows 11", emptyMap()) { true })
        assertNull(ExtensionBrowser.EDGE.launchCommand("Unknown") { true })
    }
}

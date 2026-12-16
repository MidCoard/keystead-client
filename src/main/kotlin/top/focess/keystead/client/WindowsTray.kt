package top.focess.keystead.client

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import java.awt.EventQueue
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import top.focess.keystead.client.i18n.Strings

/** Native Windows menus need their own font; Compose's text fallback does not apply. */
@Composable
internal fun WindowsTray(
    image: BufferedImage,
    vaultOpen: Boolean,
    strings: Strings,
    onOpen: () -> Unit,
    onLock: () -> Unit,
    onQuit: () -> Unit,
) {
    val openAction = rememberUpdatedState(onOpen)
    val lockAction = rememberUpdatedState(onLock)
    val quitAction = rememberUpdatedState(onQuit)
    val tray = remember(image) {
        WindowsTrayMenu(image, { openAction.value() }, { lockAction.value() }, { quitAction.value() })
    }
    DisposableEffect(tray) {
        onTrayEventThread {
            tray.update(strings, vaultOpen)
            SystemTray.getSystemTray().add(tray.icon)
        }
        onDispose { onTrayEventThread { SystemTray.getSystemTray().remove(tray.icon) } }
    }
    SideEffect { onTrayEventThread { tray.update(strings, vaultOpen) } }
}

private class WindowsTrayMenu(image: BufferedImage, onOpen: () -> Unit, onLock: () -> Unit, onQuit: () -> Unit) {
    private val open = MenuItem().apply { addActionListener { onOpen() } }
    private val lock = MenuItem().apply { addActionListener { onLock() } }
    private val quit = MenuItem().apply { addActionListener { onQuit() } }
    private val menu = PopupMenu().apply {
        add(open)
        add(lock)
        addSeparator()
        add(quit)
    }
    private val trayImage = KeysteadBrand.trayImage(image, SystemTray.getSystemTray().trayIconSize)
    val icon = TrayIcon(trayImage, "Keystead", menu).apply {
        isImageAutoSize = true
        addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(event: MouseEvent) {
                if (event.button == MouseEvent.BUTTON1 && event.clickCount == 1) onOpen()
            }
        })
        // Windows also sends an action event for keyboard activation.
        addActionListener { onOpen() }
    }
    private var labels: List<String>? = null

    fun update(strings: Strings, vaultOpen: Boolean) {
        val state = if (vaultOpen) strings.vaultOpen else strings.vaultLocked
        val tooltip = "${strings.appTitle} — $state"
        if (icon.toolTip != tooltip) icon.toolTip = tooltip
        if (lock.isEnabled != vaultOpen) lock.isEnabled = vaultOpen
        val updatedLabels = listOf(strings.openApplication, strings.lock, strings.quit)
        if (labels == updatedLabels) return
        labels = updatedLabels
        val font = windowsTrayFont(updatedLabels.joinToString(""))
        menu.font = font
        listOf(open, lock, quit).zip(updatedLabels).forEach { (item, label) ->
            item.font = font
            item.label = label
        }
    }
}

internal fun windowsTrayFont(text: String): Font {
    val systemFont = Toolkit.getDefaultToolkit().getDesktopProperty("win.menu.font") as? Font
        ?: Font(Font.DIALOG, Font.PLAIN, 12)
    if (text.all { it.code < 128 } && systemFont.canDisplayUpTo(text) == -1) return systemFont
    val families = GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
    // Prefer a physical CJK font: native AWT menus cannot rely on Compose/Skia fallback.
    val candidates = listOf("Microsoft YaHei UI", "Microsoft YaHei", "SimSun")
        .filter { it in families }
        .map { Font(it, systemFont.style, systemFont.size).deriveFont(systemFont.size2D) }
    return (candidates + listOf(systemFont) + families.sorted().map { Font(it, systemFont.style, systemFont.size) })
        .firstOrNull { it.canDisplayUpTo(text) == -1 }
        ?: Font(Font.DIALOG, systemFont.style, systemFont.size)
}

private fun onTrayEventThread(action: () -> Unit) {
    if (EventQueue.isDispatchThread()) action() else EventQueue.invokeAndWait(action)
}

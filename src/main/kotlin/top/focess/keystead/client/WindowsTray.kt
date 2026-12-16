package top.focess.keystead.client

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.sun.jna.Native
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.platform.win32.BaseTSD.ULONG_PTR
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HBRUSH
import com.sun.jna.platform.win32.WinDef.HMENU
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.POINT
import com.sun.jna.platform.win32.WinDef.RECT
import com.sun.jna.win32.StdCallLibrary
import java.awt.image.BufferedImage
import top.focess.keystead.client.i18n.Strings

@Composable
internal fun WindowsTray(
    image: BufferedImage,
    vaultOpen: Boolean,
    shortcutReady: Boolean,
    strings: Strings,
    onOpen: () -> Unit,
    onQuickAccess: () -> Unit,
    onLock: () -> Unit,
    onQuit: () -> Unit,
    onUnavailable: () -> Unit,
) {
    val menu = remember(strings, vaultOpen, shortcutReady) { WindowsTrayMenu(strings, vaultOpen, shortcutReady) }
    val select = rememberUpdatedState<(TrayCommand) -> Unit> { command ->
        when (command) {
            TrayCommand.OPEN -> onOpen()
            TrayCommand.QUICK_ACCESS -> onQuickAccess()
            TrayCommand.LOCK -> if (vaultOpen) onLock()
            TrayCommand.QUIT -> onQuit()
        }
    }
    val tray = remember(image) { WindowsTrayHost(image, menu, { select.value(it) }, onUnavailable) }
    DisposableEffect(tray) {
        tray.start()
        onDispose { tray.close() }
    }
    SideEffect { tray.update(menu) }
}

internal enum class TrayCommand(val id: Int) { OPEN(1), QUICK_ACCESS(2), LOCK(3), QUIT(4) }

internal class WindowsTrayMenu(
    private val strings: Strings,
    private val vaultOpen: Boolean,
    private val shortcutReady: Boolean,
) {
    val tooltip = "${strings.appTitle} — ${if (vaultOpen) strings.vaultOpen else strings.vaultLocked}"

    fun show(owner: HWND, point: POINT): TrayCommand? = withMenu { menu ->
        val user = User32.INSTANCE
        val flags = TPM_RETURNCMD or TPM_NONOTIFY or TPM_RIGHTBUTTON or TPM_BOTTOMALIGN
        user.SetForegroundWindow(owner)
        try {
            val id = menus.TrackPopupMenu(menu, flags, point.x, point.y, 0, owner, null)
            TrayCommand.entries.firstOrNull { it.id == id }
        } finally {
            // Let the tray window's message loop finish the foreground transition.
            user.PostMessage(owner, WM_NULL, null, null)
        }
    }

    internal fun <T> withMenu(block: (HMENU) -> T): T? {
        val menu = menus.CreatePopupMenu() ?: return null
        try {
            // All tray items are commands. Don't reserve a column for check marks.
            menus.SetMenuInfo(menu, TrayMenuInfo().apply { dwStyle = MNS_NOCHECK })

            fun item(command: TrayCommand, text: String, enabled: Boolean = true): Boolean {
                val flags = if (enabled) 0 else MF_GRAYED
                // Keep a font-relative inset without restoring the full check-mark column.
                return menus.AppendMenuW(menu, flags, ULONG_PTR(command.id.toLong()), WString("\u2002\u2002$text"))
            }

            val shortcut = if (shortcutReady) "\t" + QuickAccessShortcut.label else ""
            if (!item(TrayCommand.OPEN, strings.openApplication)) return null
            if (!item(TrayCommand.QUICK_ACCESS, strings.quickAccess + shortcut)) return null
            if (!item(TrayCommand.LOCK, strings.lock, vaultOpen)) return null
            if (!menus.AppendMenuW(menu, MF_SEPARATOR, ULONG_PTR(0), null)) return null
            if (!item(TrayCommand.QUIT, strings.quit)) return null
            return block(menu)
        } finally {
            menus.DestroyMenu(menu)
        }
    }
}

private const val WM_NULL = 0
private const val MIM_STYLE = 0x0010
private const val MNS_NOCHECK = Int.MIN_VALUE
private const val MF_GRAYED = 0x0001
private const val MF_SEPARATOR = 0x0800
private const val TPM_RIGHTBUTTON = 0x0002
private const val TPM_BOTTOMALIGN = 0x0020
private const val TPM_NONOTIFY = 0x0080
private const val TPM_RETURNCMD = 0x0100

private val menus by lazy { Native.load("user32", WindowsMenuApi::class.java) }

@Structure.FieldOrder("cbSize", "fMask", "dwStyle", "cyMax", "hbrBack", "dwContextHelpID", "dwMenuData")
internal class TrayMenuInfo : Structure() {
    @JvmField var cbSize = 0
    @JvmField var fMask = MIM_STYLE
    @JvmField var dwStyle = 0
    @JvmField var cyMax = 0
    @JvmField var hbrBack: HBRUSH? = null
    @JvmField var dwContextHelpID = 0
    @JvmField var dwMenuData = ULONG_PTR(0)

    init {
        cbSize = size()
    }
}

private interface WindowsMenuApi : StdCallLibrary {
    fun CreatePopupMenu(): HMENU?
    fun SetMenuInfo(menu: HMENU, info: TrayMenuInfo): Boolean
    fun AppendMenuW(menu: HMENU, flags: Int, id: ULONG_PTR, label: WString?): Boolean
    fun TrackPopupMenu(menu: HMENU, flags: Int, x: Int, y: Int, reserved: Int, owner: HWND, rect: RECT?): Int
    fun DestroyMenu(menu: HMENU): Boolean
}

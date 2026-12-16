package top.focess.keystead.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.WindowState
import java.awt.Desktop
import java.awt.Frame
import java.awt.desktop.AppReopenedListener
import top.focess.keystead.client.i18n.AppLocale

enum class DesktopCloseAction { LOCK_AND_HIDE, EXIT }

object DesktopTrayPolicy {
    private const val DISABLE_TRAY_ARGUMENT = "--disable-tray"

    fun isEnabled(platformSupported: Boolean, arguments: List<String>): Boolean =
        platformSupported && DISABLE_TRAY_ARGUMENT !in arguments
}

object DesktopClosePolicy {
    fun action(traySupported: Boolean): DesktopCloseAction =
        if (traySupported) DesktopCloseAction.LOCK_AND_HIDE else DesktopCloseAction.EXIT
}

class DesktopAppController {
    internal var locale by mutableStateOf(AppLocale.ENGLISH)
    internal var vaultOpen by mutableStateOf(false)
    internal var onLockVault: () -> Unit = {}

    internal var onQuickAccess: () -> Unit = {}
    internal var shortcutReady by mutableStateOf(false)

    fun lockVault() = onLockVault()
}

/** Tray, Dock and browser requests all activate the same main window. */
internal class DesktopWindowController(private val state: WindowState) {
    var visible by mutableStateOf(true)
        private set

    private var frame: Frame? = null
    private val reopen = AppReopenedListener { open() }
    private val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null

    fun attach(window: Frame) {
        frame = window
        if (desktop?.isSupported(Desktop.Action.APP_EVENT_REOPENED) == true) {
            desktop.addAppEventListener(reopen)
        }
    }

    fun detach() {
        if (desktop?.isSupported(Desktop.Action.APP_EVENT_REOPENED) == true) {
            desktop.removeAppEventListener(reopen)
        }
        frame = null
    }

    fun hide() {
        visible = false
    }

    fun open() {
        visible = true
        state.isMinimized = false
        val window = frame ?: return
        // A hidden window must be mapped before the native focus request.
        if (!window.isVisible) window.isVisible = true
        if (window.extendedState and Frame.ICONIFIED != 0) {
            window.extendedState = window.extendedState and Frame.ICONIFIED.inv()
        }
        if (window.isFocused) return
        if (desktop?.isSupported(Desktop.Action.APP_REQUEST_FOREGROUND) == true) {
            desktop.requestForeground(true)
        }
        window.toFront()
        window.requestFocus()
    }
}

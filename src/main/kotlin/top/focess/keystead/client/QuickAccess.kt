package top.focess.keystead.client

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinUser
import java.awt.EventQueue
import java.nio.file.Path
import kotlin.concurrent.thread
import top.focess.keystead.model.SecretType

internal fun quickMatches(secrets: List<SecretListItem>, query: String) =
    SecretListFilter.apply(secrets, SecretListQuery(text = query, type = SecretType.LOGIN_PASSWORD.name))

internal class QuickAccessShortcut(
    private val onAvailability: (Boolean) -> Unit,
    private val onOpen: () -> Unit,
) : AutoCloseable {
    @Volatile private var closed = false
    @Volatile private var helper: Process? = null
    @Volatile private var windowsThread = 0

    companion object {
        private val os = System.getProperty("os.name")
        val label = if (os.startsWith("Mac")) "⌥⌘K" else "Ctrl+Alt+K"
    }

    private fun publish(action: () -> Unit) = EventQueue.invokeLater { if (!closed) action() }

    fun start() {
        thread(name = "Keystead shortcut", isDaemon = true) {
            try {
                when {
                    os.startsWith("Mac") -> listenMac()
                    os.startsWith("Windows") -> listenWindows()
                }
            } catch (_: java.io.IOException) {
                // A missing helper leaves the in-app command available.
            } finally {
                publish { onAvailability(false) }
            }
        }
    }

    private fun listenMac() {
        val folder = Path.of(System.getProperty("compose.application.resources.dir", "build/app-resources/macos"))
        val process = ProcessBuilder(folder.resolve("keystead-quick-access").toString()).start()
        helper = process
        try {
            if (closed) return
            process.inputReader().useLines { lines ->
                for (line in lines) when (line) {
                    "ready" -> publish { onAvailability(true) }
                    "open" -> publish(onOpen)
                }
            }
        } finally {
            process.destroy()
            helper = null
        }
    }

    private fun listenWindows() {
        val user = User32.INSTANCE
        // WM_HOTKEY for Ctrl+Alt+K, with MOD_NOREPEAT.
        if (!user.RegisterHotKey(null, 1, 0x4003, 0x4b)) return
        try {
            windowsThread = Kernel32.INSTANCE.GetCurrentThreadId()
            publish { onAvailability(true) }
            val msg = WinUser.MSG()
            while (!closed && user.GetMessage(msg, null, 0, 0) > 0) {
                if (msg.message == 0x0312 && msg.wParam.toInt() == 1) publish(onOpen)
            }
        } finally {
            windowsThread = 0
            user.UnregisterHotKey(null, 1)
        }
    }

    override fun close() {
        closed = true
        helper?.destroy()
        val id = windowsThread
        if (id != 0) User32.INSTANCE.PostThreadMessage(id, 0x0012, null, null)
    }
}

package top.focess.keystead.client

import com.sun.jna.Native
import com.sun.jna.Structure
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HICON
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.LRESULT
import com.sun.jna.platform.win32.WinDef.POINT
import com.sun.jna.platform.win32.WinUser.MSG
import com.sun.jna.platform.win32.WinUser.SM_CXSMICON
import com.sun.jna.platform.win32.WinUser.WM_CLOSE
import com.sun.jna.platform.win32.WinUser.WNDCLASSEX
import com.sun.jna.platform.win32.WinUser.WS_POPUP
import com.sun.jna.platform.win32.WinUser.WindowProc
import com.sun.jna.win32.StdCallLibrary
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.lang.ref.Reference
import javax.imageio.ImageIO
import javax.swing.ImageIcon
import kotlin.concurrent.thread

/** The shell callback and TrackPopupMenu must share a live owner, even with no Compose window visible. */
internal class WindowsTrayHost(
    private val image: BufferedImage,
    initial: WindowsTrayMenu,
    private val select: (TrayCommand) -> Unit,
    private val onUnavailable: () -> Unit,
) : AutoCloseable {
    @Volatile private var menu = initial
    @Volatile private var closed = false
    @Volatile private var owner: HWND? = null

    fun start() = thread(name = "Keystead tray", isDaemon = true) {
        try {
            runTray()
        } finally {
            EventQueue.invokeLater { if (!closed) onUnavailable() }
        }
    }

    fun update(next: WindowsTrayMenu) {
        if (menu === next) return
        menu = next
        owner?.let { User32.INSTANCE.PostMessage(it, WM_UPDATE_TIP, null, null) }
    }

    override fun close() {
        closed = true
        owner?.let { User32.INSTANCE.PostMessage(it, WM_CLOSE, null, null) }
    }

    private fun runTray() {
        val user = User32.INSTANCE
        val instance = Kernel32.INSTANCE.GetModuleHandle(null)
        val taskbarCreated = user.RegisterWindowMessage("TaskbarCreated")
        val data = NotifyIconData()
        val events = TrayNotifications(
            show = { point -> menu.show(data.hWnd!!, point) },
            select = { command -> EventQueue.invokeLater { if (!closed) select(command) } },
            dismiss = { shell.Shell_NotifyIconW(NIM_SETFOCUS, data) },
        )
        val proc = WindowProc { hwnd, message, wParam, lParam ->
            when (message) {
                WM_TRAY -> if (!closed) events.receive(wParam.toInt(), lParam.toInt())
                WM_UPDATE_TIP -> {
                    data.setTip(menu.tooltip)
                    shell.Shell_NotifyIconW(NIM_MODIFY, data)
                }
                WM_CLOSE -> user.PostQuitMessage(0)
                taskbarCreated -> if (taskbarCreated != 0 && data.hWnd != null && !data.register()) user.PostQuitMessage(0)
                else -> return@WindowProc user.DefWindowProc(hwnd, message, wParam, lParam)
            }
            LRESULT(0)
        }
        val windowClass = WNDCLASSEX().apply {
            hInstance = instance
            lpszClassName = "KeysteadTray"
            lpfnWndProc = proc
        }
        if (user.RegisterClassEx(windowClass).toInt() == 0) return
        try {
            // A hidden top-level window also receives TaskbarCreated after Explorer restarts.
            val hwnd = user.CreateWindowEx(
                0, windowClass.lpszClassName, "", WS_POPUP, 0, 0, 0, 0, null, null, instance, null,
            ) ?: return
            try {
                val icon = createTrayIcon(image) ?: return
                try {
                    owner = hwnd
                    data.hWnd = hwnd
                    data.hIcon = icon
                    data.setTip(menu.tooltip)
                    if (closed || !data.register()) return
                    val msg = MSG()
                    while (!closed && user.GetMessage(msg, null, 0, 0) > 0) {
                        user.TranslateMessage(msg)
                        user.DispatchMessage(msg)
                    }
                } finally {
                    owner = null
                    shell.Shell_NotifyIconW(NIM_DELETE, data)
                    user.DestroyIcon(icon)
                }
            } finally {
                user.DestroyWindow(hwnd)
            }
        } finally {
            user.UnregisterClass(windowClass.lpszClassName, instance)
            Reference.reachabilityFence(proc)
        }
    }
}

internal class TrayNotifications(
    private val show: (POINT) -> TrayCommand?,
    private val select: (TrayCommand) -> Unit,
    private val dismiss: () -> Unit,
) {
    private var tracking = false

    fun receive(position: Int, notification: Int) {
        // Version 4 sends both mouse messages and WM_CONTEXTMENU. Only the latter opens a menu.
        if (tracking || notification ushr 16 != ICON_ID) return
        when (notification and 0xffff) {
            NIN_SELECT, NIN_KEYSELECT -> select(TrayCommand.OPEN)
            WM_CONTEXTMENU -> {
                val point = POINT(position.toShort().toInt(), position shr 16)
                if (point.x == -1 && point.y == -1) User32.INSTANCE.GetCursorPos(point)
                tracking = true
                try {
                    val command = show(point)
                    if (command == null) dismiss() else select(command)
                } finally {
                    tracking = false
                }
            }
        }
    }
}

private fun createTrayIcon(image: BufferedImage): HICON? {
    val size = User32.INSTANCE.GetSystemMetrics(SM_CXSMICON).coerceAtLeast(16)
    val mark = ImageIcon(KeysteadBrand.trayImage(image, Dimension(size, size)))
    val bitmap = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val graphics = bitmap.createGraphics()
    try {
        mark.paintIcon(null, graphics, 0, 0)
    } finally {
        graphics.dispose()
    }
    val png = ByteArrayOutputStream().apply { ImageIO.write(bitmap, "png", this) }.toByteArray()
    return icons.CreateIconFromResourceEx(png, png.size, true, 0x00030000, size, size, 0)
}

@Structure.FieldOrder(
    "cbSize", "hWnd", "uID", "uFlags", "uCallbackMessage", "hIcon", "szTip", "dwState", "dwStateMask",
    "szInfo", "uVersion", "szInfoTitle", "dwInfoFlags", "guidItem", "hBalloonIcon",
)
internal class NotifyIconData : Structure() {
    @JvmField var cbSize = 0
    @JvmField var hWnd: HWND? = null
    @JvmField var uID = ICON_ID
    @JvmField var uFlags = 0x01 or 0x02 or 0x04 or 0x80 // NIF_MESSAGE | NIF_ICON | NIF_TIP | NIF_SHOWTIP
    @JvmField var uCallbackMessage = WM_TRAY
    @JvmField var hIcon: HICON? = null
    @JvmField var szTip = CharArray(128)
    @JvmField var dwState = 0
    @JvmField var dwStateMask = 0
    @JvmField var szInfo = CharArray(256)
    @JvmField var uVersion = 4
    @JvmField var szInfoTitle = CharArray(64)
    @JvmField var dwInfoFlags = 0
    @JvmField var guidItem = ByteArray(16)
    @JvmField var hBalloonIcon: HICON? = null

    fun setTip(text: String) {
        szTip.fill('\u0000')
        text.take(szTip.lastIndex).toCharArray(szTip)
    }

    fun register(): Boolean {
        cbSize = size()
        return shell.Shell_NotifyIconW(NIM_ADD, this) && shell.Shell_NotifyIconW(NIM_SETVERSION, this)
    }
}

private const val WM_TRAY = 0x8001
private const val WM_UPDATE_TIP = 0x8002
private const val WM_CONTEXTMENU = 0x007b
private const val ICON_ID = 1
private const val NIN_SELECT = 0x0400
private const val NIN_KEYSELECT = 0x0401
private const val NIM_ADD = 0
private const val NIM_MODIFY = 1
private const val NIM_DELETE = 2
private const val NIM_SETFOCUS = 3
private const val NIM_SETVERSION = 4

private val shell by lazy { Native.load("shell32", TrayShellApi::class.java) }
private val icons by lazy { Native.load("user32", TrayIconApi::class.java) }

private interface TrayShellApi : StdCallLibrary {
    fun Shell_NotifyIconW(message: Int, data: NotifyIconData): Boolean
}

private interface TrayIconApi : StdCallLibrary {
    fun CreateIconFromResourceEx(
        bytes: ByteArray, length: Int, icon: Boolean, version: Int, width: Int, height: Int, flags: Int,
    ): HICON?
}

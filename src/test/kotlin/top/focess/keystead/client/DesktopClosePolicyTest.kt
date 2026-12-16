package top.focess.keystead.client

import androidx.compose.ui.window.WindowState
import java.awt.EventQueue
import java.awt.Frame
import java.awt.GraphicsEnvironment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopClosePolicyTest {
    @Test
    fun reopeningRestoresTheExistingWindowAfterHideOrMinimize() {
        if (GraphicsEnvironment.isHeadless()) return
        EventQueue.invokeAndWait {
            val state = WindowState()
            val controller = DesktopWindowController(state)
            val frame = Frame("Keystead window test")
            try {
                frame.setSize(320, 160)
                controller.attach(frame)
                controller.hide()
                assertFalse(controller.visible)
                controller.open()
                assertTrue(controller.visible)
                assertTrue(frame.isShowing)

                state.isMinimized = true
                frame.extendedState = Frame.ICONIFIED
                controller.open()
                assertFalse(state.isMinimized)
                assertEquals(0, frame.extendedState and Frame.ICONIFIED)
                assertTrue(frame.isShowing)
            } finally {
                controller.detach()
                frame.dispose()
            }
        }
    }

    @Test
    fun closeLocksAndHidesWhenATrayIsAvailable() {
        assertEquals(DesktopCloseAction.LOCK_AND_HIDE, DesktopClosePolicy.action(traySupported = true))
    }

    @Test
    fun closeExitsWhenThePlatformHasNoTray() {
        assertEquals(DesktopCloseAction.EXIT, DesktopClosePolicy.action(traySupported = false))
    }

    @Test
    fun disableTrayArgumentOverridesPlatformSupport() {
        assertFalse(DesktopTrayPolicy.isEnabled(true, listOf("--disable-tray")))
    }

    @Test
    fun trayStaysEnabledWithoutTheDisableArgument() {
        assertTrue(DesktopTrayPolicy.isEnabled(true, emptyList()))
    }

    @Test
    fun trayCannotBeEnabledOnAnUnsupportedPlatform() {
        assertFalse(DesktopTrayPolicy.isEnabled(false, emptyList()))
    }
}

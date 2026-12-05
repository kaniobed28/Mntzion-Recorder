package com.mntzion.recorder.win

import com.mntzion.recorder.core.Region
import com.mntzion.recorder.core.WindowInfo
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.RECT
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import java.awt.GraphicsDevice
import java.awt.GraphicsEnvironment
import java.awt.Rectangle

private const val GWL_EXSTYLE = -20
private const val WS_EX_TRANSPARENT = 0x00000020
private const val WS_EX_TOOLWINDOW = 0x00000080
private const val WS_EX_LAYERED = 0x00080000
private const val WS_EX_NOACTIVATE = 0x08000000
private const val WDA_EXCLUDEFROMCAPTURE = 0x11
private const val DWMWA_EXTENDED_FRAME_BOUNDS = 9
private const val DWMWA_CLOAKED = 14
private const val SW_RESTORE = 9

@Suppress("FunctionName")
private interface ExtraUser32 : StdCallLibrary {
    fun SetWindowDisplayAffinity(window: HWND, affinity: Int): Boolean
    fun IsIconic(window: HWND): Boolean
}

@Suppress("FunctionName")
private interface Dwm : StdCallLibrary {
    fun DwmGetWindowAttribute(window: HWND, attribute: Int, value: Pointer, size: Int): Int
}

/** What there is to record on this desktop, and the window tricks recording needs. */
object Desktops {
    private val user32 = User32.INSTANCE
    private val extra by lazy { Native.load("user32", ExtraUser32::class.java, W32APIOptions.DEFAULT_OPTIONS) }
    private val dwm by lazy { Native.load("dwmapi", Dwm::class.java, W32APIOptions.DEFAULT_OPTIONS) }

    private fun device(display: Int): GraphicsDevice {
        val all = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
        return all.getOrElse(display) { all.first() }
    }

    /** The display's size in real pixels, whatever the Windows scaling is. */
    fun displaySize(display: Int): Pair<Int, Int> = device(display).displayMode.let { it.width to it.height }

    /** Where the display sits, in the scaled units windows are placed in. */
    fun displayBounds(display: Int): Rectangle = device(display).defaultConfiguration.bounds

    /** Pulls an area back inside a display, in case the resolution changed since it was drawn. */
    fun fit(region: Region, width: Int, height: Int): Region {
        val w = region.width.coerceIn(2, width) / 2 * 2
        val h = region.height.coerceIn(2, height) / 2 * 2
        return Region(region.x.coerceIn(0, width - w), region.y.coerceIn(0, height - h), w, h)
    }

    private fun handleOf(value: Long) = HWND(Pointer(value))

    /** The windows a person would recognise: visible, titled, and not belonging to this app. */
    fun windows(): List<WindowInfo> {
        val found = mutableListOf<WindowInfo>()
        val ownProcess = ProcessHandle.current().pid().toInt()
        user32.EnumWindows({ window, _ ->
            val title = CharArray(256)
            val length = user32.GetWindowText(window, title, title.size)
            val process = IntByReference()
            user32.GetWindowThreadProcessId(window, process)
            val style = user32.GetWindowLong(window, GWL_EXSTYLE)
            if (user32.IsWindowVisible(window) && length > 0 && process.value != ownProcess &&
                style and WS_EX_TOOLWINDOW == 0 && !isCloaked(window)
            ) {
                val name = String(title, 0, length)
                if (name != "Program Manager") found += WindowInfo(Pointer.nativeValue(window.pointer), name)
            }
            true
        }, null)
        return found
    }

    /** Windows keeps some invisible windows around, such as suspended store apps. */
    private fun isCloaked(window: HWND): Boolean {
        val value = Memory(4)
        return dwm.DwmGetWindowAttribute(window, DWMWA_CLOAKED, value, 4) == 0 && value.getInt(0) != 0
    }

    fun isOpen(handle: Long) = handle != 0L && user32.IsWindow(handleOf(handle))

    fun bringUp(handle: Long) {
        val window = handleOf(handle)
        if (extra.IsIconic(window)) {
            user32.ShowWindow(window, SW_RESTORE)
            Thread.sleep(400)
        }
        user32.SetForegroundWindow(window)
    }

    fun windowSize(handle: Long): Pair<Int, Int>? {
        if (!isOpen(handle)) return null
        val window = handleOf(handle)
        val rect = RECT()
        // The visible frame; the plain window rectangle includes an invisible resize border.
        if (dwm.DwmGetWindowAttribute(window, DWMWA_EXTENDED_FRAME_BOUNDS, rect.pointer, rect.size()) == 0) {
            rect.read()
        } else {
            user32.GetWindowRect(window, rect)
        }
        val width = rect.right - rect.left
        val height = rect.bottom - rect.top
        return if (width > 0 && height > 0) width to height else null
    }

    /** Keeps a window on screen but out of any capture. Needs Windows 10 version 2004 or newer. */
    fun excludeFromCapture(handle: Long): Boolean =
        runCatching { extra.SetWindowDisplayAffinity(handleOf(handle), WDA_EXCLUDEFROMCAPTURE) }.getOrDefault(false)

    /** Lets the mouse pass straight through a window to whatever is underneath. */
    fun makeClickThrough(window: java.awt.Window) {
        val handle = HWND(Native.getWindowPointer(window))
        val style = user32.GetWindowLong(handle, GWL_EXSTYLE)
        user32.SetWindowLong(
            handle, GWL_EXSTYLE,
            style or WS_EX_LAYERED or WS_EX_TRANSPARENT or WS_EX_NOACTIVATE or WS_EX_TOOLWINDOW,
        )
    }

    fun isKeyDown(virtualKey: Int) = user32.GetAsyncKeyState(virtualKey).toInt() and 0x8000 != 0
}

package com.mntzion.recorder.win

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinUser
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

private const val MOD_CONTROL = 0x0002
private const val MOD_SHIFT = 0x0004
private const val MOD_NOREPEAT = 0x4000
private const val VK_F9 = 0x78
private const val VK_F10 = 0x79

/** System-wide shortcuts, so recording can be controlled while the app is minimised. */
class Hotkeys(private val onRecord: () -> Unit, private val onPause: () -> Unit) {
    @Volatile private var threadId = 0

    /** Returns false if another program already owns one of the shortcuts. */
    fun start(): Boolean {
        val ready = CountDownLatch(1)
        var registered = false
        thread(name = "hotkeys", isDaemon = true) {
            val user32 = User32.INSTANCE
            threadId = Kernel32.INSTANCE.GetCurrentThreadId()
            val record = user32.RegisterHotKey(null, 1, MOD_CONTROL or MOD_SHIFT or MOD_NOREPEAT, VK_F9)
            val pause = user32.RegisterHotKey(null, 2, MOD_CONTROL or MOD_SHIFT or MOD_NOREPEAT, VK_F10)
            registered = record && pause
            ready.countDown()
            val message = WinUser.MSG()
            while (user32.GetMessage(message, null, 0, 0) > 0) {
                if (message.message == WinUser.WM_HOTKEY) {
                    if (message.wParam.toInt() == 1) onRecord() else onPause()
                }
            }
            user32.UnregisterHotKey(null, 1)
            user32.UnregisterHotKey(null, 2)
        }
        ready.await()
        return registered
    }

    fun stop() {
        if (threadId != 0) User32.INSTANCE.PostThreadMessage(threadId, WinUser.WM_QUIT, null, null)
    }
}

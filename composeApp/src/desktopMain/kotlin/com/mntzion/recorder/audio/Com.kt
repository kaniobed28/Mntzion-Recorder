package com.mntzion.recorder.audio

import com.sun.jna.Function
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Guid.GUID
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.WTypes
import com.sun.jna.ptr.PointerByReference

class ComException(val hresult: Int, action: String) :
    RuntimeException("$action failed (0x${hresult.toUInt().toString(16).uppercase()})")

/** The little COM plumbing needed to talk to WASAPI: call a method by its position in the vtable. */
internal class ComObject(private val pointer: Pointer) {
    fun call(index: Int, vararg args: Any?): Int {
        val vtable = pointer.getPointer(0)
        val method = Function.getFunction(vtable.getPointer(index.toLong() * Native.POINTER_SIZE), Function.ALT_CONVENTION)
        return method.invokeInt(arrayOf(pointer, *args))
    }

    fun check(index: Int, action: String, vararg args: Any?) {
        val hr = call(index, *args)
        if (hr < 0) throw ComException(hr, action)
    }

    fun release() {
        call(2)
    }
}

internal fun createComObject(classId: String, interfaceId: String): ComObject {
    val out = PointerByReference()
    val hr = Ole32.INSTANCE.CoCreateInstance(
        GUID.fromString(classId), null, WTypes.CLSCTX_ALL, GUID.fromString(interfaceId), out,
    ).toInt()
    if (hr < 0) throw ComException(hr, "Starting Windows audio")
    return ComObject(out.value)
}

internal fun guid(value: String): GUID.ByReference =
    GUID.ByReference(GUID.fromString(value)).also { it.write() }

internal fun <T> withCom(block: () -> T): T {
    val hr = Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_MULTITHREADED).toInt()
    try {
        return block()
    } finally {
        if (hr >= 0) Ole32.INSTANCE.CoUninitialize()
    }
}

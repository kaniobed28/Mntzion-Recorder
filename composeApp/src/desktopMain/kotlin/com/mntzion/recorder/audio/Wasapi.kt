package com.mntzion.recorder.audio

import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.platform.win32.Guid.GUID
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference

const val SAMPLE_RATE = 48_000
const val CHANNELS = 2
const val BYTES_PER_FRAME = CHANNELS * 2

enum class AudioKind {
    /** Whatever the computer is playing, taken from the default output device. */
    System,
    Microphone,
}

private const val CLSID_ENUMERATOR = "{BCDE0395-E52F-467C-8E3D-C4579291692E}"
private const val IID_ENUMERATOR = "{A95664D2-9614-4F35-A746-DE8DB63617E6}"
private const val IID_AUDIO_CLIENT = "{1CB9AD4C-DBFA-4C32-B178-C2F568A703B2}"
private const val IID_CAPTURE_CLIENT = "{C8ADBD64-E71E-48A0-A4DE-185C395CD317}"

private const val CLSCTX_ALL = 23
private const val FLAG_LOOPBACK = 0x00020000
private const val FLAG_AUTOCONVERT = 0x80000000.toInt()
private const val FLAG_SRC_QUALITY = 0x08000000
private const val BUFFER_SILENT = 0x2
private const val BUFFER_100NS = 10_000_000L // one second

@Structure.FieldOrder("fmtid", "pid")
class PropertyKey : Structure() {
    @JvmField var fmtid: GUID = GUID()
    @JvmField var pid: Int = 0
}

/**
 * One open WASAPI capture stream delivering 48 kHz stereo 16-bit PCM.
 * Must be created, read and closed on a single COM-initialised thread.
 */
internal class WasapiStream private constructor(
    private val client: ComObject,
    private val capture: ComObject,
    val deviceId: String,
    val deviceName: String,
) {
    private val data = PointerByReference()
    private val frames = IntByReference()
    private val flags = IntByReference()
    private val pending = IntByReference()

    /** Hands every waiting packet to [consume] and returns how many there were. */
    fun drain(consume: (pcm: ByteArray, frames: Int) -> Unit): Int {
        var packets = 0
        while (true) {
            capture.check(5, "Reading audio", pending)
            if (pending.value == 0) return packets
            capture.check(3, "Reading audio", data, frames, flags, null, null)
            val count = frames.value
            val bytes = count * BYTES_PER_FRAME
            val pcm = if (flags.value and BUFFER_SILENT != 0) ByteArray(bytes) else data.value.getByteArray(0, bytes)
            capture.check(4, "Reading audio", count)
            consume(pcm, count)
            packets++
        }
    }

    fun close() {
        client.call(11)
        capture.release()
        client.release()
    }

    companion object {
        private fun <T> withDefaultDevice(kind: AudioKind, block: (ComObject) -> T): T {
            val enumerator = createComObject(CLSID_ENUMERATOR, IID_ENUMERATOR)
            try {
                val out = PointerByReference()
                val flow = if (kind == AudioKind.System) 0 else 1
                if (enumerator.call(4, flow, 0, out) < 0) {
                    throw IllegalStateException(
                        if (kind == AudioKind.System) "No speaker or headphone device found" else "No microphone found",
                    )
                }
                val device = ComObject(out.value)
                try {
                    return block(device)
                } finally {
                    device.release()
                }
            } finally {
                enumerator.release()
            }
        }

        private fun idOf(device: ComObject): String {
            val out = PointerByReference()
            device.check(5, "Identifying audio device", out)
            val id = out.value.getWideString(0)
            Ole32.INSTANCE.CoTaskMemFree(out.value)
            return id
        }

        private fun nameOf(device: ComObject): String = runCatching {
            val out = PointerByReference()
            device.check(4, "Reading device name", 0, out)
            val store = ComObject(out.value)
            try {
                val key = PropertyKey().apply {
                    fmtid = GUID.fromString("{A45C254E-DF1C-4EFD-8020-67D146A850E0}")
                    pid = 14 // PKEY_Device_FriendlyName
                    write()
                }
                val variant = Memory(24).apply { clear() }
                store.check(5, "Reading device name", key.pointer, variant)
                val text = variant.getPointer(8)
                val name = text.getWideString(0)
                Ole32.INSTANCE.CoTaskMemFree(text)
                name
            } finally {
                store.release()
            }
        }.getOrDefault("Default device")

        fun defaultDeviceId(kind: AudioKind): String = withDefaultDevice(kind, ::idOf)

        fun open(kind: AudioKind): WasapiStream = withDefaultDevice(kind) { device ->
            val out = PointerByReference()
            device.check(3, "Opening audio device", guid(IID_AUDIO_CLIENT), CLSCTX_ALL, null, out)
            val client = ComObject(out.value)
            try {
                var streamFlags = FLAG_AUTOCONVERT or FLAG_SRC_QUALITY
                if (kind == AudioKind.System) streamFlags = streamFlags or FLAG_LOOPBACK
                client.check(3, "Opening audio device", 0, streamFlags, BUFFER_100NS, 0L, waveFormat(), null)
                val service = PointerByReference()
                client.check(14, "Opening audio device", guid(IID_CAPTURE_CLIENT), service)
                val capture = ComObject(service.value)
                client.check(10, "Starting audio capture")
                WasapiStream(client, capture, idOf(device), nameOf(device))
            } catch (e: Throwable) {
                client.release()
                throw e
            }
        }

        private fun waveFormat(): Pointer = Memory(18).apply {
            setShort(0, 1) // PCM
            setShort(2, CHANNELS.toShort())
            setInt(4, SAMPLE_RATE)
            setInt(8, SAMPLE_RATE * BYTES_PER_FRAME)
            setShort(12, BYTES_PER_FRAME.toShort())
            setShort(14, 16)
            setShort(16, 0)
        }
    }
}

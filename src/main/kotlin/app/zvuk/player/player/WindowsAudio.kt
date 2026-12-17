package app.zvuk.player.player

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.Shell32
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

internal data class AudioOutput(val id: String, val name: String)
internal data class AudioOutputs(val devices: List<AudioOutput>, val selectedId: String?)

internal object WindowsAudio {
    private const val RENDER = 0
    private const val CONSOLE = 0
    private const val MULTIMEDIA = 1
    private const val ACTIVE = 1
    private val noSession = 0x80070057.toInt()
    private const val DEVICE_PREFIX = "\\\\?\\SWD#MMDEVAPI#"
    private const val RENDER_SUFFIX = "#{e6327cad-dcec-4949-ae8a-991e976a79d2}"
    private val currentProcess get() = ProcessHandle.current().pid().toInt()
    private val native by lazy { Native.load("combase", AudioCom::class.java) }

    @Synchronized
    fun outputs(): AudioOutputs = withCom {
        val devices = listDevices()
        val selected = if (devices.isEmpty()) null else withSessionIfNeeded {
            withPolicy { policy -> selectedOutput(policy, MULTIMEDIA) }
        }
        AudioOutputs(devices, selected)
    }

    @Synchronized
    fun selectOutput(id: String?) = withCom {
        if (id != null && listDevices().none { it.id.equals(id, ignoreCase = true) }) {
            error("Устройство вывода больше недоступно.")
        }
        withSessionIfNeeded {
            withPolicy { policy -> applyOutput(policy, id) }
        }
    }

    @Synchronized
    fun reapplyOutput() = withCom {
        withPolicy { policy ->
            selectedOutput(policy, MULTIMEDIA)?.let { id -> applyOutput(policy, id) }
        }
    }

    private fun applyOutput(policy: Pointer, id: String?) {
        val previous = selectedOutput(policy, CONSOLE)
        withString(id?.let { DEVICE_PREFIX + it + RENDER_SUFFIX }) { endpoint ->
            requireSuccess(policy.call(25, currentProcess, RENDER, CONSOLE, endpoint))
            val result = policy.call(25, currentProcess, RENDER, MULTIMEDIA, endpoint)
            if (result < 0) {
                withString(previous?.let { DEVICE_PREFIX + it + RENDER_SUFFIX }) {
                    policy.call(25, currentProcess, RENDER, CONSOLE, it)
                }
                requireSuccess(result)
            }
        }
    }

    private fun <T> withSessionIfNeeded(block: () -> T): T {
        try {
            return block()
        } catch (failure: AudioFailure) {
            if (failure.result != noSession) throw failure
        }
        // Windows assigns an app's audio routing only after it has an audio session.
        val format = AudioFormat(44100f, 16, 2, true, false)
        return AudioSystem.getSourceDataLine(format).use { line ->
            line.open(format)
            line.start()
            val silence = ByteArray(4096)
            line.write(silence, 0, silence.size)
            block()
        }
    }

    private fun listDevices(): List<AudioOutput> {
        val enumerator = PointerByReference()
        requireSuccess(Ole32.INSTANCE.CoCreateInstance(
            Guid.GUID("bcde0395-e52f-467c-8e3d-c4579291692e"), null, 1,
            Guid.GUID("a95664d2-9614-4f35-a746-de8db63617e6"), enumerator,
        ).toInt())
        return enumerator.value.releaseAfter {
            val collection = PointerByReference()
            requireSuccess(call(3, RENDER, ACTIVE, collection))
            collection.value.releaseAfter {
                val count = IntByReference()
                requireSuccess(call(3, count))
                List(count.value) { index ->
                    val device = PointerByReference()
                    requireSuccess(call(4, index, device))
                    device.value.releaseAfter { readDevice() }
                }.sortedBy { it.name.lowercase() }
            }
        }
    }

    private fun Pointer.readDevice(): AudioOutput {
        val deviceId = PointerByReference()
        requireSuccess(call(5, deviceId))
        val id = try {
            deviceId.value.getWideString(0)
        } finally {
            Ole32.INSTANCE.CoTaskMemFree(deviceId.value)
        }
        val properties = PointerByReference()
        requireSuccess(call(4, 0, properties))
        return properties.value.releaseAfter {
            val keyType = Guid.GUID("a45c254e-df1c-4efd-8020-67d146a850e0")
            keyType.write()
            Memory(20).use { key ->
                key.write(0, keyType.pointer.getByteArray(0, 16), 0, 16)
                key.setInt(16, 14)
                Memory(24).use { value ->
                    value.clear()
                    try {
                        requireSuccess(call(5, key, value))
                        val name = if (value.getShort(0).toInt() == 31) value.getPointer(8)?.getWideString(0) else null
                        AudioOutput(id, name ?: id)
                    } finally {
                        native.PropVariantClear(value)
                    }
                }
            }
        }
    }

    private fun selectedOutput(policy: Pointer, role: Int): String? {
        val endpoint = PointerByReference()
        val result = policy.call(26, currentProcess, RENDER, role, endpoint)
        if (result == 0x80070490.toInt()) return null
        requireSuccess(result)
        val value = endpoint.value ?: return null
        return try {
            native.WindowsGetStringRawBuffer(value, null)?.getWideString(0)
                ?.takeIf(String::isNotEmpty)?.removePrefix(DEVICE_PREFIX)?.removeSuffix(RENDER_SUFFIX)
        } finally {
            native.WindowsDeleteString(value)
        }
    }

    private fun <T> withPolicy(block: (Pointer) -> T): T =
        withString("Windows.Media.Internal.AudioPolicyConfig") { name ->
            // Windows 11 and older Windows 10 releases expose different interface IDs.
            val factory = PointerByReference()
            var result = native.RoGetActivationFactory(
                name, Guid.GUID("ab3d4648-e242-459f-b02f-541c70306324"), factory,
            )
            if (result < 0) {
                result = native.RoGetActivationFactory(
                    name, Guid.GUID("2a59116d-6c4f-45e0-a74f-707e3fef9258"), factory,
                )
            }
            requireSuccess(result)
            factory.value.releaseAfter { block(this) }
        }

    private fun <T> withString(value: String?, block: (Pointer?) -> T): T {
        if (value == null) return block(null)
        val string = PointerByReference()
        requireSuccess(native.WindowsCreateString(WString(value), value.length, string))
        return try {
            block(string.value)
        } finally {
            native.WindowsDeleteString(string.value)
        }
    }

    private fun <T> withCom(block: () -> T): T {
        requireSuccess(native.RoInitialize(1))
        return try {
            block()
        } finally {
            native.RoUninitialize()
        }
    }

    private fun Pointer.call(slot: Int, vararg arguments: Any?): Int {
        val method = getPointer(0).getPointer(slot.toLong() * Native.POINTER_SIZE)
        return Function.getFunction(method, Function.ALT_CONVENTION).invokeInt(arrayOf(this, *arguments))
    }

    private fun <T> Pointer.releaseAfter(block: Pointer.() -> T): T =
        try {
            block()
        } finally {
            call(2)
        }

    private fun requireSuccess(result: Int) {
        if (result < 0) throw AudioFailure(result)
    }

    private class AudioFailure(val result: Int) :
        IllegalStateException("Windows Audio HRESULT 0x" + result.toUInt().toString(16))

    private interface AudioCom : StdCallLibrary {
        fun RoInitialize(type: Int): Int
        fun RoUninitialize()
        fun RoGetActivationFactory(name: Pointer?, iid: Guid.GUID, factory: PointerByReference): Int
        fun WindowsCreateString(value: WString, length: Int, result: PointerByReference): Int
        fun WindowsGetStringRawBuffer(value: Pointer, length: IntByReference?): Pointer?
        fun WindowsDeleteString(value: Pointer?): Int
        fun PropVariantClear(value: Pointer): Int
    }

    fun openVolumeMixer(): Boolean = runCatching {
        val result = Shell32.INSTANCE.ShellExecute(
            null, "open", "ms-settings:apps-volume", null, null, WinUser.SW_SHOWNORMAL,
        )
        result != null && result.toLong() > 32
    }.getOrDefault(false)
}

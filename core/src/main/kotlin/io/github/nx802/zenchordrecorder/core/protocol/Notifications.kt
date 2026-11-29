package io.github.nx802.zenchordrecorder.core.protocol

/** イヤホンからの通知を読んだ結果。通知の中身は、音声のパケット・録音の応答・電池残量のほかは持たない。 */
sealed interface DeviceMessage {
    data class RecordAck(val recording: Boolean) : DeviceMessage

    class Audio(val packet: ByteArray) : DeviceMessage

    data class BatteryLevel(val battery: Battery) : DeviceMessage

    /** 録音に使わない通知。診断ログに出してよい名前だけを持つ。 */
    data class Other(val name: String) : DeviceMessage

    data object Unrecognized : DeviceMessage
}

/** 通知の分解（docs/protocol.md「応答と通知」「音声ストリーム」）。 */
object Notifications {
    private const val SEPARATOR: Byte = 0x23 // '#'
    private val PREFIX = "*DEV#".toByteArray(Charsets.US_ASCII)
    private val NAME = Regex("[a-z][a-z0-9_]{0,31}")

    fun parse(bytes: ByteArray): DeviceMessage {
        if (!startsWith(bytes, PREFIX)) return DeviceMessage.Unrecognized
        val nameEnd = indexOf(bytes, SEPARATOR, PREFIX.size)
        if (nameEnd < 0) return DeviceMessage.Unrecognized
        val name = ascii(bytes, PREFIX.size, nameEnd)
        if (!NAME.matches(name)) return DeviceMessage.Unrecognized

        return when (name) {
            "stream" -> audio(bytes, nameEnd)
            "record" -> recordAck(bytes, nameEnd)
            "battery" -> battery(bytes, nameEnd)
            else -> null
        } ?: DeviceMessage.Other(name)
    }

    // *DEV#stream#<数>#<数>#<パケット>。4つ目の # より後ろは全部パケット（0x23 を含みうる）
    private fun audio(bytes: ByteArray, nameEnd: Int): DeviceMessage? {
        val first = indexOf(bytes, SEPARATOR, nameEnd + 1)
        if (first < 0) return null
        val second = indexOf(bytes, SEPARATOR, first + 1)
        if (second < 0) return null
        return DeviceMessage.Audio(bytes.copyOfRange(second + 1, bytes.size))
    }

    private fun recordAck(bytes: ByteArray, nameEnd: Int): DeviceMessage? {
        val valueEnd = indexOf(bytes, SEPARATOR, nameEnd + 1)
        if (valueEnd < 0) return null
        return when (ascii(bytes, nameEnd + 1, valueEnd)) {
            "1" -> DeviceMessage.RecordAck(recording = true)
            "0" -> DeviceMessage.RecordAck(recording = false)
            else -> null
        }
    }

    // *DEV#battery#<左>#<右>#<数>#。その耳が無いときは 0。3つ目は使わない
    private fun battery(bytes: ByteArray, nameEnd: Int): DeviceMessage? {
        val leftEnd = indexOf(bytes, SEPARATOR, nameEnd + 1)
        if (leftEnd < 0) return null
        val rightEnd = indexOf(bytes, SEPARATOR, leftEnd + 1)
        if (rightEnd < 0) return null
        val left = ascii(bytes, nameEnd + 1, leftEnd).toIntOrNull() ?: return null
        val right = ascii(bytes, leftEnd + 1, rightEnd).toIntOrNull() ?: return null
        return DeviceMessage.BatteryLevel(Battery(left.takeIf { it != 0 }, right.takeIf { it != 0 }))
    }

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean =
        bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it] }

    private fun indexOf(bytes: ByteArray, b: Byte, from: Int): Int {
        for (i in from until bytes.size) if (bytes[i] == b) return i
        return -1
    }

    private fun ascii(bytes: ByteArray, from: Int, to: Int) = String(bytes, from, to - from, Charsets.US_ASCII)
}

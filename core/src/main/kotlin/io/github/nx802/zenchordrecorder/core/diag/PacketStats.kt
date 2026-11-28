package io.github.nx802.zenchordrecorder.core.diag

/** 録音中の音声パケットを 1 秒ごとに集計する（docs/design.md「診断ログ」）。 */
class PacketStats {
    private var windowStart = 0L
    private var lastPacketAt: Long? = null
    private var packets = 0
    private var maxInterval = 0L
    private var over200 = 0
    private var unexpectedLength = 0
    private var unexpectedToc = 0
    private var maxWrite = 0L

    fun start(nowMillis: Long) {
        windowStart = nowMillis
        lastPacketAt = null
        reset()
    }

    fun onPacket(receivedAt: Long, packet: ByteArray, writeMillis: Long) {
        lastPacketAt?.let { previous ->
            val interval = receivedAt - previous
            maxInterval = maxOf(maxInterval, interval)
            if (interval > GAP_MILLIS) over200++
        }
        lastPacketAt = receivedAt
        packets++
        if (packet.size != OBSERVED_LENGTH) unexpectedLength++
        if (packet.isEmpty() || packet[0].toInt() and 0xFF != OBSERVED_TOC) unexpectedToc++
        maxWrite = maxOf(maxWrite, writeMillis)
    }

    /** 区切りから 1 秒たっていれば、その間の集計を返して次の区切りを始める。 */
    fun takeSecond(nowMillis: Long): DiagEvent.PacketsPerSecond? {
        if (nowMillis - windowStart < 1000) return null
        val summary = DiagEvent.PacketsPerSecond(packets, maxInterval, over200, unexpectedLength, unexpectedToc, maxWrite)
        windowStart = nowMillis
        reset()
        return summary
    }

    private fun reset() {
        packets = 0
        maxInterval = 0
        over200 = 0
        unexpectedLength = 0
        unexpectedToc = 0
        maxWrite = 0
    }

    private companion object {
        const val GAP_MILLIS = 200L
        const val OBSERVED_LENGTH = 80
        const val OBSERVED_TOC = 0xBC
    }
}

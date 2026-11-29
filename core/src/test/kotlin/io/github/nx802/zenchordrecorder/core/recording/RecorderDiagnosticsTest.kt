package io.github.nx802.zenchordrecorder.core.recording

import io.github.nx802.zenchordrecorder.core.diag.DiagEvent
import io.github.nx802.zenchordrecorder.core.testing.FakeClock
import io.github.nx802.zenchordrecorder.core.testing.FakeLink
import io.github.nx802.zenchordrecorder.core.testing.FakeStore
import io.github.nx802.zenchordrecorder.core.testing.RecordingDiagnostics
import io.github.nx802.zenchordrecorder.core.testing.SyntheticOpus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** 診断ログの毎秒の集計（docs/design.md「診断ログ」）。実機確認の判定に使う。 */
class RecorderDiagnosticsTest {
    private val clock = FakeClock()
    private val diag = RecordingDiagnostics()
    private val recorder = Recorder(FakeLink(), FakeStore(), clock, diag).apply {
        connect()
        onLinkEvent(LinkEvent.DeviceFound)
        onLinkEvent(LinkEvent.Ready(mtu = 517))
        startRecording()
        onLinkEvent(LinkEvent.Notification("*DEV#record#1#1#1#1#1#".toByteArray(Charsets.US_ASCII)))
    }

    private fun receiveEvery(millis: Long, packets: List<ByteArray>) = packets.forEach {
        clock.advance(millis)
        recorder.onLinkEvent(LinkEvent.Notification(SyntheticOpus.notification(it)))
    }

    private fun summaries() = diag.events.filterIsInstance<DiagEvent.PacketsPerSecond>()

    @Test
    fun `録音中に20ミリ秒おきに1秒間で50個のパケットを受け取った場合_受信数50と最大の間隔20が毎秒の集計に残る`() {
        receiveEvery(20, SyntheticOpus.packets(50))

        assertEquals(
            listOf(DiagEvent.PacketsPerSecond(packets = 50, maxIntervalMillis = 20, intervalsOver200Millis = 0, unexpectedLength = 0, unexpectedToc = 0, maxWriteMillis = 0)),
            summaries(),
        )
    }

    @Test
    fun `250ミリ秒空いて届いたパケットがある場合_最大の間隔250と200ミリ秒を超えた間隔1回が毎秒の集計に残る`() {
        val packets = SyntheticOpus.packets(40)
        receiveEvery(10, packets.take(20))
        receiveEvery(250, packets.subList(20, 21))
        receiveEvery(10, packets.drop(21)) // 640 ミリ秒まで
        clock.advance(360)
        recorder.tick()

        assertEquals(
            listOf(DiagEvent.PacketsPerSecond(packets = 40, maxIntervalMillis = 250, intervalsOver200Millis = 1, unexpectedLength = 0, unexpectedToc = 0, maxWriteMillis = 0)),
            summaries(),
        )
    }

    @Test
    fun `81バイトのパケットと先頭バイトが0xFCのパケットが混じる場合_観測と違う長さ1個と先頭バイト1個が毎秒の集計に残る`() {
        val packets = SyntheticOpus.packets(50).toMutableList()
        packets[10] = packets[10] + byteArrayOf(0)
        packets[20] = packets[20].copyOf().also { it[0] = 0xFC.toByte() }

        receiveEvery(20, packets)

        assertEquals(
            listOf(DiagEvent.PacketsPerSecond(packets = 50, maxIntervalMillis = 20, intervalsOver200Millis = 0, unexpectedLength = 1, unexpectedToc = 1, maxWriteMillis = 0)),
            summaries(),
        )
    }

    @Test
    fun `パケットが2秒届かない場合_受信数0の毎秒の集計が残る`() {
        receiveEvery(20, SyntheticOpus.packets(50))

        clock.advance(1000)
        recorder.tick()

        assertEquals(listOf(50, 0), summaries().map { it.packets })
    }

    @Test
    fun `録音中に接続済みから59500ミリ秒でイヤホン側から切断された場合_経過59500ミリ秒が診断に残る`() {
        clock.advance(59_500)

        recorder.onLinkEvent(LinkEvent.Disconnected)

        assertEquals(listOf(DiagEvent.LinkLost(sinceReadyMillis = 59_500)), diag.events.filterIsInstance<DiagEvent.LinkLost>())
    }

    @Test
    fun `録音していない接続済みから60秒でイヤホン側から切断された場合_経過60000ミリ秒が診断に残る`() {
        val idleDiag = RecordingDiagnostics()
        val r = Recorder(FakeLink(), FakeStore(), clock, idleDiag)
        r.connect()
        r.onLinkEvent(LinkEvent.DeviceFound)
        clock.advance(1_200) // GATT の接続とサービス探索にかかる時間。経過には入らない
        r.onLinkEvent(LinkEvent.Ready(mtu = 517))
        clock.advance(60_000)

        r.onLinkEvent(LinkEvent.Disconnected)

        assertEquals(listOf(DiagEvent.LinkLost(sinceReadyMillis = 60_000)), idleDiag.events.filterIsInstance<DiagEvent.LinkLost>())
    }
}

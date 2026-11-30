package io.github.nx802.zenchordrecorder.core.recording

import io.github.nx802.zenchordrecorder.core.diag.DiagEvent
import io.github.nx802.zenchordrecorder.core.protocol.Battery
import io.github.nx802.zenchordrecorder.core.testing.FakeClock
import io.github.nx802.zenchordrecorder.core.testing.FakeLink
import io.github.nx802.zenchordrecorder.core.testing.FakeStore
import io.github.nx802.zenchordrecorder.core.testing.Ffmpeg
import io.github.nx802.zenchordrecorder.core.testing.RecordingDiagnostics
import io.github.nx802.zenchordrecorder.core.testing.SyntheticOpus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RecorderTest {
    private val link = FakeLink()
    private val clock = FakeClock()
    private val diag = RecordingDiagnostics()

    /** sdkkey の 16 バイト。ASCII の文字だけにして、送ったコマンドを文字列で比べられるようにする。 */
    private val fixedKey = "0123456789abcdef".toByteArray(Charsets.US_ASCII)
    private val handshake = listOf("*APP#authsn#", "*APP#sdkkey#0123456789abcdef#")
    private val batteryQuery = "*APP#battery#"

    private fun recorder(store: FakeStore = FakeStore()) = Recorder(link, store, clock, diag, sdkKeys = { fixedKey })

    private fun ascii(s: String) = LinkEvent.Notification(s.toByteArray(Charsets.US_ASCII))
    private val startAck = ascii("*DEV#record#1#1#1#1#1#")
    private val stopAck = ascii("*DEV#record#0#1#1#1#1#")

    private fun Recorder.connected(): Recorder = apply {
        connect()
        onLinkEvent(LinkEvent.DeviceFound)
        onLinkEvent(LinkEvent.Ready(mtu = 517))
    }

    private fun Recorder.recording(): Recorder = apply {
        connected()
        startRecording()
        onLinkEvent(startAck)
    }

    private fun Recorder.receive(packets: List<ByteArray>) = packets.forEach {
        clock.advance(20)
        onLinkEvent(LinkEvent.Notification(SyntheticOpus.notification(it)))
    }

    // R1

    @Test
    fun `接続を操作して機器が見つかり購読まで終えた場合_探している・接続中・接続済みの順に状態が変わる`() {
        val r = recorder()
        val states = mutableListOf<RecorderState>()
        r.onStateChanged = { states += it }

        r.connect()
        r.onLinkEvent(LinkEvent.DeviceFound)
        r.onLinkEvent(LinkEvent.Ready(mtu = 517))

        assertEquals(listOf(RecorderState.Searching, RecorderState.Connecting, RecorderState.Connected), states)
        assertEquals(1, link.connects)
    }

    @Test
    fun `確定したMTUが100の場合_接続済みにならず失敗になり切断される`() {
        val r = recorder()
        r.connect()
        r.onLinkEvent(LinkEvent.DeviceFound)

        r.onLinkEvent(LinkEvent.Ready(mtu = 100))

        assertEquals(RecorderState.Failed(Failure.MTU_TOO_SMALL, fileName = null, connected = false), r.state)
        assertEquals(1, link.disconnects)
    }

    @Test
    fun `確定したMTUが101の場合_接続済みになる`() {
        val r = recorder()
        r.connect()
        r.onLinkEvent(LinkEvent.DeviceFound)

        r.onLinkEvent(LinkEvent.Ready(mtu = 101))

        assertEquals(RecorderState.Connected, r.state)
    }

    @Test
    fun `接続済みで接続が切れた場合_切断の状態になる`() {
        val r = recorder().connected()

        r.onLinkEvent(LinkEvent.Disconnected)

        assertEquals(RecorderState.Disconnected, r.state)
    }

    @Test
    fun `録音中に接続の要求が来ても録音が続く`() {
        val store = FakeStore()
        val r = recorder(store).recording()
        r.receive(SyntheticOpus.packets(3))

        r.connect()

        assertEquals(RecorderState.Recording("rec-1.opus", packets = 3, elapsedMillis = 60), r.state)
        assertEquals(1, link.connects)
        assertEquals(false, store.created.single().second.closed)
    }

    @Test
    fun `接続済みで接続の要求が来ても接続し直されない`() {
        val r = recorder().connected()

        r.connect()

        assertEquals(RecorderState.Connected, r.state)
        assertEquals(1, link.connects)
        assertEquals(0, link.disconnects)
    }

    @Test
    fun `接続済みでアプリが閉じられると切断される`() {
        val r = recorder().connected()

        r.appClosed()

        assertEquals(1, link.disconnects)
        assertEquals(RecorderState.Idle, r.state)
    }

    @Test
    fun `録音を保存したあとアプリが閉じられると切断される`() {
        val r = recorder().recording()
        r.receive(SyntheticOpus.packets(10))
        r.stopRecording()
        r.onLinkEvent(stopAck)

        r.appClosed()

        assertEquals(1, link.disconnects)
        assertEquals(RecorderState.Idle, r.state)
    }

    @Test
    fun `録音中にアプリが閉じられても録音が続く`() {
        val store = FakeStore()
        val r = recorder(store).recording()
        r.receive(SyntheticOpus.packets(3))

        r.appClosed()

        assertEquals(RecorderState.Recording("rec-1.opus", packets = 3, elapsedMillis = 60), r.state)
        assertEquals(0, link.disconnects)
        assertEquals(false, store.created.single().second.closed)
    }

    @Test
    fun `録音の停止待ちでアプリが閉じられても保存まで続く`() {
        val store = FakeStore()
        val r = recorder(store).recording()
        r.receive(SyntheticOpus.packets(10))
        r.stopRecording()

        r.appClosed()
        r.onLinkEvent(stopAck)

        assertEquals(RecorderState.Saved("rec-1.opus", packets = 10, connected = true), r.state)
        assertEquals(0, link.disconnects)
        assertEquals(true, store.created.single().second.closed)
    }

    // R2

    @Test
    fun `接続済みでイヤホンが応答する場合_録音開始でrecord1のコマンドが送られ開始の応答のあと録音中になる`() {
        val r = recorder().connected()

        r.startRecording()
        assertEquals(handshake + listOf(batteryQuery, "*APP#record#1#1#1#"), link.written)
        assertEquals(RecorderState.Starting, r.state)

        r.onLinkEvent(startAck)
        assertEquals(RecorderState.Recording("rec-1.opus", packets = 0, elapsedMillis = 0), r.state)
    }

    @Test
    fun `録音中に録音停止を操作した場合_record0のコマンドが送られ停止の応答のあとファイルが閉じられ保存済みになる`() {
        val store = FakeStore()
        val r = recorder(store).recording()
        r.receive(SyntheticOpus.packets(50))

        r.stopRecording()
        assertEquals(handshake + listOf(batteryQuery, "*APP#record#1#1#1#", "*APP#record#0#1#1#"), link.written)

        r.onLinkEvent(stopAck)
        assertEquals(RecorderState.Saved("rec-1.opus", packets = 50, connected = true), r.state)
        val sink = store.created.single().second
        assertEquals(true, sink.closed)
        assertEquals(48000, Ffmpeg.decode(sink.syncedBytes).samplesPerChannel)
    }

    @Test
    fun `ファイル名rec-1_opusで作られた録音は_TITLEがrec-1と読める`() {
        val store = FakeStore()
        val r = recorder(store).recording()
        r.receive(SyntheticOpus.packets(50))

        r.stopRecording()
        r.onLinkEvent(stopAck)

        assertEquals("rec-1", Ffmpeg.title(store.created.single().second.syncedBytes))
    }

    @Test
    fun `接続済みでイヤホンが応答しない場合_録音開始から3秒で失敗になり理由が応答なしになる`() {
        val r = recorder().connected()
        r.startRecording()

        clock.advance(2999)
        r.tick()
        assertEquals(RecorderState.Starting, r.state)

        clock.advance(1)
        r.tick()
        assertEquals(RecorderState.Failed(Failure.NO_RESPONSE, fileName = null, connected = true), r.state)
    }

    @Test
    fun `録音開始から65秒たった場合_経過時間65000ミリ秒と受け取ったパケットの数が状態に入る`() {
        val r = recorder().recording()
        r.receive(SyntheticOpus.packets(3))

        clock.advance(65_000 - 60)
        r.tick()

        assertEquals(RecorderState.Recording("rec-1.opus", packets = 3, elapsedMillis = 65_000), r.state)
    }

    @Test
    fun `開始の応答より先に音声が届いた場合_録音中になりその音声もファイルに入り診断に残る`() {
        val store = FakeStore()
        val r = recorder(store).connected()
        r.startRecording()

        r.receive(SyntheticOpus.packets(50))
        assertEquals(RecorderState.Recording("rec-1.opus", packets = 50, elapsedMillis = 980), r.state)
        r.stopRecording()
        r.onLinkEvent(stopAck)

        assertEquals(48000, Ffmpeg.decode(store.created.single().second.syncedBytes).samplesPerChannel)
        assertEquals(1, diag.events.count { it == DiagEvent.AudioBeforeAck })
    }

    @Test
    fun `停止待ちで応答が来ないまま3秒たった場合_ファイルが閉じられ保存済みになる`() {
        val store = FakeStore()
        val r = recorder(store).recording()
        r.receive(SyntheticOpus.packets(10))
        r.stopRecording()

        clock.advance(3000)
        r.tick()

        assertEquals(RecorderState.Saved("rec-1.opus", packets = 10, connected = true), r.state)
        assertEquals(true, store.created.single().second.closed)
    }

    @Test
    fun `停止待ちのあいだに届いた10個の音声は_ファイルに入る`() {
        val store = FakeStore()
        val r = recorder(store).recording()
        val packets = SyntheticOpus.packets(60)
        r.receive(packets.take(50))
        r.stopRecording()

        r.receive(packets.drop(50))
        r.onLinkEvent(stopAck)

        assertEquals(60 * 960, Ffmpeg.decode(store.created.single().second.syncedBytes).samplesPerChannel)
    }

    @Test
    fun `保存済みのあと録音をもう一度始めた場合_新しいファイルに書かれる`() {
        val store = FakeStore()
        val r = recorder(store).recording()
        r.receive(SyntheticOpus.packets(50))
        r.stopRecording()
        r.onLinkEvent(stopAck)

        r.startRecording()
        r.onLinkEvent(startAck)
        r.receive(SyntheticOpus.packets(100))
        r.stopRecording()
        r.onLinkEvent(stopAck)

        assertEquals(listOf("rec-1.opus", "rec-2.opus"), store.created.map { it.first })
        assertEquals(listOf(48000, 96000), store.created.map { Ffmpeg.decode(it.second.syncedBytes).samplesPerChannel })
    }

    // R5

    @Test
    fun `録音中に120個のパケットを受け取ってから接続が切れた場合_中断になりファイルが閉じられ120個分が再生できる`() {
        val store = FakeStore()
        val r = recorder(store).recording()
        r.receive(SyntheticOpus.packets(120))

        r.onLinkEvent(LinkEvent.Disconnected)

        assertEquals(RecorderState.Interrupted("rec-1.opus", packets = 120), r.state)
        val sink = store.created.single().second
        assertEquals(true, sink.closed)
        assertEquals(120 * 960, Ffmpeg.decode(sink.syncedBytes).samplesPerChannel)
    }

    @Test
    fun `停止待ちで接続が切れた場合_ファイルが閉じられ保存済みになる`() {
        val store = FakeStore()
        val r = recorder(store).recording()
        r.receive(SyntheticOpus.packets(10))
        r.stopRecording()

        r.onLinkEvent(LinkEvent.Disconnected)

        assertEquals(RecorderState.Saved("rec-1.opus", packets = 10, connected = false), r.state)
        assertEquals(true, store.created.single().second.closed)
    }

    @Test
    fun `録音中に2ページ目の書き込みが失敗した場合_失敗になり理由が保存できないになり停止が送られ1ページ目までが残る`() {
        // 書き込み先への書き込みは、ヘッダー2ページ・音声1ページ目までの3回が通る
        val store = FakeStore(failAfterWrites = 3)
        val r = recorder(store).recording()

        r.receive(SyntheticOpus.packets(120))

        assertEquals(RecorderState.Failed(Failure.CANNOT_SAVE, fileName = "rec-1.opus", connected = true), r.state)
        assertEquals("*APP#record#0#1#1#", link.written.last())
        val sink = store.created.single().second
        assertEquals(true, sink.closed)
        assertEquals(48000, Ffmpeg.decode(sink.syncedBytes).samplesPerChannel)
        assertEquals(DiagEvent.WriteFailed("IOException", "No space left on device"), diag.events.filterIsInstance<DiagEvent.WriteFailed>().single())
    }

    @Test
    fun `録音の開始でファイルを作れない場合_失敗になり理由が保存できないになり停止が送られる`() {
        val r = recorder(FakeStore(failToCreate = true)).connected()
        r.startRecording()

        r.onLinkEvent(startAck)

        assertEquals(RecorderState.Failed(Failure.CANNOT_SAVE, fileName = null, connected = true), r.state)
        assertEquals("*APP#record#0#1#1#", link.written.last())
    }

    @Test
    fun `録音中に直近の同期から1秒分の50個のパケットを受け取った場合_そこまでの内容が記憶装置へ同期される`() {
        val store = FakeStore()
        val r = recorder(store).recording()

        r.receive(SyntheticOpus.packets(50))

        assertEquals(48000, Ffmpeg.decode(store.created.single().second.syncedBytes).samplesPerChannel)
    }

    @Test
    fun `録音中に機器の識別値を含むedrと未知の名前の通知を受け取った場合_録音は続き診断には名前だけが残りファイルには音声だけが入る`() {
        val store = FakeStore()
        val r = recorder(store).recording()
        val packets = SyntheticOpus.packets(100)

        r.receive(packets.take(50))
        r.onLinkEvent(ascii("*DEV#edr#1#00:11:22:33:44:55#Zenchord Buds#"))
        r.onLinkEvent(ascii("*DEV#mystery#00:11:22:33:44:55#"))
        r.onLinkEvent(ascii("*DEV#00:11:22:33:44:55#"))
        r.receive(packets.drop(50))
        r.stopRecording()
        r.onLinkEvent(stopAck)

        assertEquals(RecorderState.Saved("rec-1.opus", packets = 100, connected = true), r.state)
        assertEquals(
            listOf(DiagEvent.NotificationReceived("edr"), DiagEvent.NotificationReceived("mystery"), DiagEvent.NotificationReceived(null)),
            diag.events.filterIsInstance<DiagEvent.NotificationReceived>(),
        )
        assertEquals(96000, Ffmpeg.decode(store.created.single().second.syncedBytes).samplesPerChannel)
    }

    @Test
    fun `中断のあと接続し直して録音を始めた場合_新しいファイルに書かれる`() {
        val store = FakeStore()
        val r = recorder(store).recording()
        r.receive(SyntheticOpus.packets(10))
        r.onLinkEvent(LinkEvent.Disconnected)

        r.recording()

        assertEquals(RecorderState.Recording("rec-2.opus", packets = 0, elapsedMillis = 0), r.state)
        assertEquals(2, link.connects)
    }

    // 電池の問い合わせ（docs/design.md「電池の問い合わせ」）

    private val bothEars = ascii("*DEV#battery#80#80#0#")
    private val rightInCase = ascii("*DEV#battery#80#0#0#")

    /** サービスと同じく 250 ミリ秒ごとに tick を呼びながら時計を進める。 */
    private fun Recorder.tickFor(millis: Long) {
        repeat((millis / 250).toInt()) {
            clock.advance(250)
            tick()
        }
    }

    @Test
    fun `接続してから60秒たっても電池の問い合わせは接続直後の1回だけ`() {
        val r = recorder().connected()

        r.tickFor(60_000)

        assertEquals(handshake + batteryQuery, link.written)
    }

    @Test
    fun `接続したまま画面を開き直すと電池が問い合わせられる`() {
        val r = recorder().connected()

        r.screenOpened()

        assertEquals(handshake + batteryQuery + batteryQuery, link.written)
    }

    @Test
    fun `問い合わせていないときに届いた電池の値で残量が変わる`() {
        val r = recorder().connected()
        r.onLinkEvent(rightInCase)

        r.onLinkEvent(bothEars)

        assertEquals(Battery(left = 80, right = 80), r.battery)
    }

    @Test
    fun `切断すると残量が消える`() {
        val r = recorder().connected()
        r.onLinkEvent(bothEars)

        r.onLinkEvent(LinkEvent.Disconnected)

        assertEquals(null, r.battery)
    }

    // 接続直後のハンドシェイク（docs/design.md「接続直後のハンドシェイク」）

    @Test
    fun `購読まで終えた場合_authsnのあとに23と0xFFを含む16バイトを挟んだsdkkeyが送られる`() {
        val key = byteArrayOf(0x23, 0xFF.toByte(), 0x00, 0x7F, 0x80.toByte(), 0x2A, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x23)
        Recorder(link, FakeStore(), clock, diag, sdkKeys = { key }).connected()

        assertEquals(
            listOf(
                "*APP#authsn#".toByteArray(Charsets.US_ASCII).toList(),
                "*APP#sdkkey#".toByteArray(Charsets.US_ASCII).toList() + key.toList() + '#'.code.toByte(),
                batteryQuery.toByteArray(Charsets.US_ASCII).toList(),
            ),
            link.writtenBytes.map { it.toList() },
        )
    }

    @Test
    fun `切断のあと接続し直した場合_ハンドシェイクが2つ目の16バイトでもう一度送られる`() {
        val keys = ArrayDeque(listOf("AAAAAAAAAAAAAAAA", "BBBBBBBBBBBBBBBB").map { it.toByteArray(Charsets.US_ASCII) })
        val r = Recorder(link, FakeStore(), clock, diag, sdkKeys = { keys.removeFirst() }).connected()
        r.onLinkEvent(LinkEvent.Disconnected)

        r.connected()

        assertEquals(
            listOf("*APP#authsn#", "*APP#sdkkey#AAAAAAAAAAAAAAAA#", batteryQuery, "*APP#authsn#", "*APP#sdkkey#BBBBBBBBBBBBBBBB#", batteryQuery),
            link.written,
        )
    }
}

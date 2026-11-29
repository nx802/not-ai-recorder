package io.github.nx802.zenchordrecorder.core.testing

import io.github.nx802.zenchordrecorder.core.diag.DiagEvent
import io.github.nx802.zenchordrecorder.core.diag.Diagnostics
import io.github.nx802.zenchordrecorder.core.recording.Clock
import io.github.nx802.zenchordrecorder.core.recording.OpenedRecording
import io.github.nx802.zenchordrecorder.core.recording.RecordingStore
import io.github.nx802.zenchordrecorder.core.recording.ZenchordLink
import java.io.IOException

class FakeLink : ZenchordLink {
    val written = mutableListOf<String>()
    val writtenBytes = mutableListOf<ByteArray>()
    var connects = 0
    var disconnects = 0

    override fun connect() {
        connects++
    }

    override fun write(command: ByteArray) {
        written += command.toString(Charsets.US_ASCII)
        writtenBytes += command.copyOf()
    }

    override fun disconnect() {
        disconnects++
    }
}

/** 作るたびに新しい [MemorySink] を渡す。[failAfterWrites] はそれぞれの書き込み先に渡す。 */
class FakeStore(private val failAfterWrites: Int = Int.MAX_VALUE, private val failToCreate: Boolean = false) : RecordingStore {
    val created = mutableListOf<Pair<String, MemorySink>>()

    override fun create(): OpenedRecording {
        if (failToCreate) throw IOException("No space left on device")
        val name = "rec-${created.size + 1}.opus"
        val sink = MemorySink(failAfterWrites)
        created += name to sink
        return OpenedRecording(name, sink)
    }
}

class FakeClock(var now: Long = 1_000_000) : Clock {
    override fun nowMillis() = now
    fun advance(millis: Long) {
        now += millis
    }
}

class RecordingDiagnostics : Diagnostics {
    val events = mutableListOf<DiagEvent>()
    override fun record(event: DiagEvent) {
        events += event
    }
}

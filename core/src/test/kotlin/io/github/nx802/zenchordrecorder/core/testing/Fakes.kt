package io.github.nx802.zenchordrecorder.core.testing

import io.github.nx802.zenchordrecorder.core.diag.DiagEvent
import io.github.nx802.zenchordrecorder.core.diag.Diagnostics
import io.github.nx802.zenchordrecorder.core.recording.Clock
import io.github.nx802.zenchordrecorder.core.recording.OpenedRecording
import io.github.nx802.zenchordrecorder.core.recording.RecordingStore
import io.github.nx802.zenchordrecorder.core.recording.SavedRecordings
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

/** 保存先にある録音の名前。[failToRename] なら改名は失敗し、名前は変わらない。 */
class FakeSavedRecordings(vararg names: String, private val failToRename: Boolean = false) : SavedRecordings {
    val names = names.toMutableSet()

    override fun exists(fileName: String) = fileName in names

    override fun rename(fileName: String, newName: String): String {
        if (failToRename) throw IOException("rename failed")
        check(names.remove(fileName)) { "無い録音を改名した" }
        check(names.add(newName)) { "ある名前に改名した" }
        return newName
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

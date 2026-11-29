package io.github.nx802.zenchordrecorder

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** docs/requirements.md R6。依存ライブラリが持ち込むものも含め、マージ後のマニフェストの権限を表の5つに限る。 */
class ManifestPermissionsTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private fun releasePermissions(): Map<String, String> {
        val path = checkNotNull(System.getProperty("zr.releaseManifest")) { "release のマージ後のマニフェストの場所が渡されていない" }
        val document = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(File(path))
        val nodes = document.documentElement.getElementsByTagName("uses-permission")
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .associate { it.getAttributeNS(android, "name") to it.getAttributeNS(android, "usesPermissionFlags") }
    }

    @Test
    fun `リリース用のビルドのマージ後のマニフェストは_権限がR6の表の5つだけでスキャンは位置に使わない印が付く`() {
        assertEquals(
            mapOf(
                "android.permission.BLUETOOTH_SCAN" to "neverForLocation",
                "android.permission.BLUETOOTH_CONNECT" to "",
                "android.permission.FOREGROUND_SERVICE" to "",
                "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE" to "",
                "android.permission.POST_NOTIFICATIONS" to "",
            ),
            releasePermissions(),
        )
    }
}

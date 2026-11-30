package io.github.nx802.zenchordrecorder.ui

import android.content.Intent
import androidx.compose.runtime.Composable

/** release は見本の画面を持たず、どの intent でもふだんの表示にする（docs/design.md「見本の画面」）。 */
object DemoScreens {
    fun content(@Suppress("UNUSED_PARAMETER") intent: Intent?): (@Composable () -> Unit)? = null
}

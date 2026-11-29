package io.github.nx802.zenchordrecorder.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build

/**
 * スマホの通話・音声の接続（ヘッドセット・A2DP のプロファイル）の機器の名前を取る（docs/design.md「画面を開いたときの自動接続」）。
 * 名前を読むには BLUETOOTH_CONNECT の許可が要る。許可が無いときは名前が取れず、空の一覧として扱う。
 */
object PhoneAudioDevices {
    private val profiles = listOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)

    /** 両方のプロファイルで接続中の機器の名前を集めて、main スレッドで [onResult] へ渡す。Bluetooth が使えなければ空の一覧を渡す。 */
    @SuppressLint("MissingPermission")
    fun connectedNames(context: Context, onResult: (List<String>) -> Unit) {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            onResult(emptyList())
            return
        }
        val names = mutableListOf<String>()
        var remaining = profiles.size
        fun done() {
            remaining--
            if (remaining == 0) onResult(names)
        }
        for (profile in profiles) {
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                    try {
                        proxy.connectedDevices.mapNotNullTo(names) { it.name }
                    } catch (_: SecurityException) {
                        // 許可が無い。この機器は数えない
                    }
                    adapter.closeProfileProxy(p, proxy)
                    done()
                }

                override fun onServiceDisconnected(p: Int) = Unit
            }
            if (!adapter.getProfileProxy(context, listener, profile)) done()
        }
    }

    /** 通話・音声の接続に機器がつながるたびに、その名前を [onConnected] へ渡す受け手。登録と解除は呼ぶ側で行う。 */
    fun connectionReceiver(onConnected: (String) -> Unit): BroadcastReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) != BluetoothProfile.STATE_CONNECTED) return
            val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }
            val name = try {
                device?.name
            } catch (_: SecurityException) {
                null
            }
            name?.let(onConnected)
        }
    }

    val connectionChanges = IntentFilter().apply {
        addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
    }

    /**
     * 知らせを送るのは Bluetooth のスタック（システムとは別のアプリ）なので、外からの知らせを受ける形で登録する。
     * どちらの action も保護された知らせで、ほかのアプリは送れない。
     */
    fun register(context: Context, receiver: BroadcastReceiver) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, connectionChanges, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, connectionChanges)
        }
    }
}

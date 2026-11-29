package io.github.nx802.zenchordrecorder.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import io.github.nx802.zenchordrecorder.core.diag.DiagEvent
import io.github.nx802.zenchordrecorder.core.diag.Diagnostics
import io.github.nx802.zenchordrecorder.core.recording.Failure
import io.github.nx802.zenchordrecorder.core.recording.LinkEvent
import io.github.nx802.zenchordrecorder.core.recording.ZenchordLink
import java.util.UUID

/**
 * BluetoothGatt による [ZenchordLink]（docs/protocol.md、docs/design.md「BLE の実装」）。
 *
 * メソッドは [handler] のスレッド（録音のキュー）から呼ぶ。BLE のコールバックも [handler] へ積み直してから扱い、
 * 出来事は [events] へ同じスレッドで渡す。
 * 機器・GATT のオブジェクトを文字列にしない（アドレスが入る）。
 */
@SuppressLint("MissingPermission") // 権限は connect() で確かめる
class GattZenchordLink(
    private val context: Context,
    private val handler: Handler,
    private val events: (LinkEvent) -> Unit,
    private val diagnostics: Diagnostics,
) : ZenchordLink {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter

    private var scanning = false
    private val found = LinkedHashMap<String, BluetoothDevice>() // キーはアドレス。ログに出さない
    private var gatt: BluetoothGatt? = null
    private var commandCharacteristic: BluetoothGattCharacteristic? = null
    private var mtu = DEFAULT_MTU
    private val pendingWrites = ArrayDeque<ByteArray>()
    private var writing = false

    override fun connect() {
        if (adapter == null || !adapter.isEnabled) return fail(Failure.BLUETOOTH_OFF)
        if (!granted(Manifest.permission.BLUETOOTH_SCAN) || !granted(Manifest.permission.BLUETOOTH_CONNECT)) {
            return fail(Failure.PERMISSION_DENIED)
        }
        val scanner = adapter.bluetoothLeScanner ?: return fail(Failure.BLUETOOTH_OFF)
        found.clear()
        scanning = true
        // 名前は部分一致で絞るため、スキャンの絞り込みは使わない（ScanFilter の名前は完全一致）
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback)
        handler.postDelayed(scanFinished, SCAN_MILLIS)
        diagnostics.record(DiagEvent.Link("スキャン開始"))
    }

    override fun write(command: ByteArray) {
        pendingWrites.addLast(command)
        drainWrites()
    }

    override fun disconnect() {
        stopScan()
        handler.removeCallbacks(scanFinished)
        handler.removeCallbacks(writeTimeout)
        pendingWrites.clear()
        writing = false
        gatt?.let {
            it.disconnect()
            it.close()
            diagnostics.record(DiagEvent.Link("切断を操作"))
        }
        gatt = null
        commandCharacteristic = null
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name
            if (name == null || !name.contains(NAME_PART)) return
            val device = result.device
            handler.post { if (scanning) found[device.address] = device }
        }

        override fun onScanFailed(errorCode: Int) {
            handler.post {
                if (!scanning) return@post
                handler.removeCallbacks(scanFinished)
                scanning = false
                diagnostics.record(DiagEvent.Link("スキャン失敗 errorCode=$errorCode"))
                events(LinkEvent.Failed(Failure.CONNECT_FAILED))
            }
        }
    }

    private val scanFinished = Runnable {
        stopScan()
        diagnostics.record(DiagEvent.Link("スキャン終了 候補=${found.size}"))
        when (found.size) {
            0 -> events(LinkEvent.Failed(Failure.DEVICE_NOT_FOUND))
            1 -> {
                events(LinkEvent.DeviceFound)
                mtu = DEFAULT_MTU
                // API 37 で BluetoothGattConnectionSettings を渡す形が入ったが、minSdk 31 のためこの形を使う
                @Suppress("DEPRECATION")
                gatt = found.values.single().connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            }
            else -> events(LinkEvent.Failed(Failure.MULTIPLE_DEVICES))
        }
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        try {
            adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (e: IllegalStateException) {
            // Bluetooth がオフになった後は止められない。止める必要もない
            diagnostics.record(DiagEvent.Link("スキャン停止 ${e.javaClass.simpleName}"))
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) = onGatt(g) {
            diagnostics.record(DiagEvent.Link("接続状態 newState=$newState status=$status"))
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> if (!g.discoverServices()) failAndClose(Failure.CONNECT_FAILED)
                BluetoothProfile.STATE_DISCONNECTED -> {
                    g.close()
                    gatt = null
                    commandCharacteristic = null
                    events(LinkEvent.Disconnected)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = onGatt(g) {
            diagnostics.record(DiagEvent.Link("サービス探索 status=$status"))
            val service = g.getService(SERVICE)
            val command = service?.getCharacteristic(COMMAND)
            val notify = service?.getCharacteristic(NOTIFY)
            if (status != BluetoothGatt.GATT_SUCCESS || command == null || notify == null) {
                return@onGatt failAndClose(Failure.SERVICE_MISSING)
            }
            commandCharacteristic = command
            if (!g.requestMtu(REQUESTED_MTU)) {
                diagnostics.record(DiagEvent.Link("MTU の要求を送れない"))
                subscribe(g)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) = onGatt(g) {
            diagnostics.record(DiagEvent.Link("MTU mtu=$mtu status=$status"))
            if (status == BluetoothGatt.GATT_SUCCESS) this@GattZenchordLink.mtu = mtu
            subscribe(g)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = onGatt(g) {
            diagnostics.record(DiagEvent.Link("購読 status=$status"))
            if (status == BluetoothGatt.GATT_SUCCESS) events(LinkEvent.Ready(mtu)) else failAndClose(Failure.SUBSCRIBE_FAILED)
        }

        // API 33 以降はこちらだけが呼ばれる
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            onNotification(g, characteristic.uuid, value.copyOf())
        }

        // API 31・32 はこちらだけが呼ばれる
        @Deprecated("API 31・32 向け")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val value = characteristic.value ?: return
            onNotification(g, characteristic.uuid, value.copyOf())
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) = onGatt(g) {
            if (status != BluetoothGatt.GATT_SUCCESS) diagnostics.record(DiagEvent.Link("書き込み status=$status"))
            handler.removeCallbacks(writeTimeout)
            writing = false
            drainWrites()
        }
    }

    private fun onNotification(g: BluetoothGatt, uuid: UUID, value: ByteArray) {
        if (uuid != NOTIFY) return
        onGatt(g) { events(LinkEvent.Notification(value)) }
    }

    /** コールバックを録音のキューへ積み直す。閉じた後の古い接続からのものは捨てる。 */
    private fun onGatt(g: BluetoothGatt, block: () -> Unit) {
        handler.post { if (g === gatt) block() }
    }

    private fun subscribe(g: BluetoothGatt) {
        val notify = g.getService(SERVICE)?.getCharacteristic(NOTIFY) ?: return failAndClose(Failure.SERVICE_MISSING)
        val cccd = notify.getDescriptor(CCCD) ?: return failAndClose(Failure.SUBSCRIBE_FAILED)
        if (!g.setCharacteristicNotification(notify, true)) return failAndClose(Failure.SUBSCRIBE_FAILED)
        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.setValue(value) && g.writeDescriptor(cccd)
        }
        if (!started) failAndClose(Failure.SUBSCRIBE_FAILED)
    }

    /** コマンドは1件ずつ書く。前の書き込みの完了（onCharacteristicWrite）を待ってから次を送る。 */
    private fun drainWrites() {
        if (writing) return
        val g = gatt ?: return
        val characteristic = commandCharacteristic ?: return
        val command = pendingWrites.removeFirstOrNull() ?: return
        val type = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val code = g.writeCharacteristic(characteristic, command, type)
            if (code != BluetoothStatusCodes.SUCCESS) diagnostics.record(DiagEvent.Link("書き込みを始められない code=$code"))
            code == BluetoothStatusCodes.SUCCESS
        } else {
            characteristic.writeType = type
            @Suppress("DEPRECATION")
            characteristic.setValue(command) && g.writeCharacteristic(characteristic)
        }
        if (started) {
            writing = true
            handler.postDelayed(writeTimeout, WRITE_TIMEOUT_MILLIS)
        } else {
            drainWrites()
        }
    }

    /** 完了のコールバックが来ないときに、次のコマンドを止めたままにしない。 */
    private val writeTimeout = Runnable {
        diagnostics.record(DiagEvent.Link("書き込みの完了が来ない"))
        writing = false
        drainWrites()
    }

    private fun failAndClose(reason: Failure) {
        diagnostics.record(DiagEvent.Link("失敗 $reason"))
        disconnect()
        events(LinkEvent.Failed(reason))
    }

    private fun fail(reason: Failure) {
        diagnostics.record(DiagEvent.Link("失敗 $reason"))
        events(LinkEvent.Failed(reason))
    }

    private fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val NAME_PART = "Zenchord"
        const val SCAN_MILLIS = 3_000L
        const val WRITE_TIMEOUT_MILLIS = 1_000L
        const val DEFAULT_MTU = 23
        const val REQUESTED_MTU = 517
        val SERVICE: UUID = UUID.fromString("06068d0c-6b97-11ef-b864-0240ac120002")
        val COMMAND: UUID = UUID.fromString("06068d1c-6b97-11ef-b864-0241ac120002")
        val NOTIFY: UUID = UUID.fromString("06068d2c-6b97-11ef-b864-0242ac120002")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}

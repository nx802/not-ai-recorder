package io.github.nx802.zenchordrecorder.core.protocol

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

class NotificationsTest {

    private fun ascii(s: String) = s.toByteArray(Charsets.US_ASCII)

    @Test
    fun `末尾と途中が0x23の80バイトのOpusパケットを含む音声の通知では_80バイトのパケットがそのまま取り出される`() {
        val packet = ByteArray(80) { (0xBC + it * 7).toByte() }
        packet[0] = 0xBC.toByte()
        packet[30] = 0x23
        packet[79] = 0x23
        val notification = ascii("*DEV#stream#80#80#") + packet

        val message = Notifications.parse(notification)

        val audio = assertInstanceOf(DeviceMessage.Audio::class.java, message)
        assertArrayEquals(packet, audio.packet)
    }

    @Test
    fun `録音開始の応答の通知は_録音中を示す応答として読まれる`() {
        assertEquals(DeviceMessage.RecordAck(recording = true), Notifications.parse(ascii("*DEV#record#1#1#1#1#1#")))
    }

    @Test
    fun `録音停止の応答の通知は_録音していないことを示す応答として読まれる`() {
        assertEquals(DeviceMessage.RecordAck(recording = false), Notifications.parse(ascii("*DEV#record#0#1#1#1#1#")))
    }

    @Test
    fun `機器の識別値を含むedrの通知では_名前のedrだけが取り出される`() {
        val message = Notifications.parse(ascii("*DEV#edr#1#00:11:22:33:44:55#Zenchord Buds#"))

        assertEquals(DeviceMessage.Other("edr"), message)
    }

    @Test
    fun `名前の位置に識別値が入った通知は_名前の無い形式外の通知として読まれる`() {
        val message = Notifications.parse(ascii("*DEV#00:11:22:33:44:55#1#"))

        assertEquals(DeviceMessage.Unrecognized, message)
    }

    @Test
    fun `電池の応答_80_80_0_では左右とも80になる`() {
        val message = Notifications.parse(ascii("*DEV#battery#80#80#0#"))

        val battery = assertInstanceOf(DeviceMessage.BatteryLevel::class.java, message).battery
        assertEquals(Battery(left = 80, right = 80), battery)
        assertEquals("L80 R80", battery.label)
    }

    @Test
    fun `右をケースに入れた応答_80_0_0_では右の残量が無い`() {
        val message = Notifications.parse(ascii("*DEV#battery#80#0#0#"))

        val battery = assertInstanceOf(DeviceMessage.BatteryLevel::class.java, message).battery
        assertEquals(Battery(left = 80, right = null), battery)
        assertEquals("L80 R--", battery.label)
    }
}

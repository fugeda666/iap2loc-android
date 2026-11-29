package com.github.IAP2Loc

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException
import java.util.UUID

class BluetoothController(context: Context) : Closeable {
    private val context = context.applicationContext
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    @Volatile private var activeSocket: android.bluetooth.BluetoothSocket? = null
    @Volatile private var link: Iap2Link? = null
    @Volatile private var location: Iap2LocationSession? = null

    fun isAvailable() = adapter != null
    fun isEnabled() = adapter?.isEnabled == true

    fun pairedDevices(): List<BluetoothDevice> = adapter?.bondedDevices
        ?.sortedBy { it.name ?: it.address }
        .orEmpty()

    suspend fun connect(device: BluetoothDevice, onStatus: (String) -> Unit) = withContext(Dispatchers.IO) {
        close()
        onStatus("正在连接 ${device.name ?: "iPhone"}…")
        val identityDirectory = java.io.File(context.filesDir, "identity")
        val identity = runCatching {
            identityDirectory.mkdirs()
            listOf("identity.pk8", "certificate.p7b").forEach { name ->
                val destination = java.io.File(identityDirectory, name)
                if (!destination.isFile) {
                    runCatching {
                        context.assets.open(name).use { input -> destination.outputStream().use(input::copyTo) }
                    }
                }
            }
            if (!java.io.File(identityDirectory, "identity.pk8").isFile ||
                !java.io.File(identityDirectory, "certificate.p7b").isFile
            ) return@runCatching null
            MfiIdentity.load(identityDirectory).also(MfiIdentity::verifyKeyMatchesCertificate)
        }.onFailure { onStatus("MFi 身份不可用：${it.message ?: "请检查内置证书和私钥"}") }.getOrNull()
        val socket = device.createRfcommSocketToServiceRecord(IAP2_UUID)
        try {
            socket.connect()
            activeSocket = socket
            lateinit var session: Iap2LocationSession
            val newLink = Iap2Link(socket, { id, parameters -> session.onMessage(id, parameters) }, onStatus)
            session = Iap2LocationSession(newLink, identity, identityDirectory, localBluetoothAddress(), onStatus)
            location = session
            link = newLink
            newLink.start()
            onStatus("蓝牙已连接 · 正在启动 iAP2")
        } catch (error: IOException) {
            runCatching { socket.close() }
            throw error
        }
    }

    fun setTarget(point: GeoPoint) { location?.setTarget(point) }

    fun startSending(point: GeoPoint): String {
        val session = location ?: return "请先连接 iPhone"
        session.startSending(point)
        return when {
            !session.authenticated -> "已开始；等待 iAP2/MFi 认证完成"
            !session.isSubscribed() -> "认证已通过；等待 iPhone 订阅定位"
            else -> "正在发送定位数据"
        }
    }

    fun pauseSending() { location?.pauseSending() }

    private fun localBluetoothAddress(): ByteArray = runCatching {
        adapter?.address?.split(":")?.map { it.toInt(16).toByte() }?.toByteArray()?.takeIf { it.size == 6 }
    }.getOrNull() ?: ByteArray(6)

    override fun close() {
        runCatching { location?.close() }
        runCatching { link?.close() }
        runCatching { activeSocket?.close() }
        location = null
        link = null
        activeSocket = null
    }

    companion object {
        private val IAP2_UUID = UUID.fromString("00000000-deca-fade-deca-deafdecacafe")
    }
}

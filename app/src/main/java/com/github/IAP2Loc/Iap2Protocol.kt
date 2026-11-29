package com.github.IAP2Loc

import android.bluetooth.BluetoothSocket
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private object CsmCodec {
    fun parameter(id: Int, bytes: ByteArray): ByteArray {
        val size = bytes.size + 4
        return byteArrayOf((size shr 8).toByte(), size.toByte(), (id shr 8).toByte(), id.toByte()) + bytes
    }

    fun message(id: Int, vararg parameters: ByteArray): ByteArray {
        val size = 6 + parameters.sumOf { it.size }
        val out = ByteArrayOutputStream(size)
        out.write(byteArrayOf(0x40, 0x40, (size shr 8).toByte(), size.toByte(), (id shr 8).toByte(), id.toByte()))
        parameters.forEach(out::write)
        return out.toByteArray()
    }

    fun parse(data: ByteArray, offset: Int, end: Int): Map<Int, ByteArray> {
        val result = LinkedHashMap<Int, ByteArray>()
        var i = offset
        while (i + 4 <= end) {
            val length = readU16(data, i)
            require(length >= 4 && i + length <= end) { "malformed iAP2 parameter" }
            result[readU16(data, i + 2)] = data.copyOfRange(i + 4, i + length)
            i += length
        }
        require(i == end) { "trailing bytes in iAP2 parameters" }
        return result
    }

    fun u16(value: Int) = byteArrayOf((value shr 8).toByte(), value.toByte())
    private fun readU16(data: ByteArray, offset: Int) = ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    fun string(value: String) = (value + "\u0000").toByteArray(StandardCharsets.UTF_8)
}

class Iap2Link(
    private val socket: BluetoothSocket,
    private val onMessage: (Int, Map<Int, ByteArray>) -> Unit,
    private val onState: (String) -> Unit
) : AutoCloseable {
    @Volatile var ready = false
        private set
    @Volatile private var closed = false
    private val writeLock = Any()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var timer: ScheduledFuture<*>? = null
    private val incoming = ByteArrayOutputStream()
    private val csm = ByteArrayOutputStream()
    private var txSequence = 0
    private var rxSequence = 0
    private var retries = 0
    private var lastPacketAt = System.currentTimeMillis()
    private var lastSyncAt = 0L
    private var lastSyncLogAt = 0L
    private var linkStartedAt = 0L
    private var maxOutgoing = 4
    private var timeoutMs = 500
    private val pending = LinkedHashMap<Int, ByteArray>()
    private val pendingAcknowledgements = LinkedHashMap<Int, () -> Unit>()

    fun start() {
        linkStartedAt = System.currentTimeMillis()
        DebugLog.add("iAP2 链路初始化 · 传输 RFCOMM")
        writeRaw(MARKER)
        DebugLog.add("iAP2 已发送探测标记")
        timer = scheduler.scheduleAtFixedRate({ tick() }, 100, 100, TimeUnit.MILLISECONDS)
        Thread(::readLoop, "iap2-reader").apply { isDaemon = true; start() }
    }

    fun send(messageId: Int, vararg parameters: ByteArray, onAcknowledged: (() -> Unit)? = null) {
        check(ready && !closed) { "iAP2 link is not ready" }
        if (messageId != 0xFFFB) DebugLog.add("iAP2 发送消息 ${messageId.toString(16).uppercase().padStart(4, '0')} · ${parameters.size} 个参数")
        val data = CsmCodec.message(messageId, *parameters)
        synchronized(this) {
            var offset = 0
            while (offset < data.size) {
                val take = minOf(maxLength - 10, data.size - offset)
                val payload = data.copyOfRange(offset, offset + take)
                txSequence = (txSequence + 1) and 0xFF
                writePacket(ACK, txSequence, rxSequence, CONTROL_SESSION, payload)
                pending[txSequence] = payload
                if (onAcknowledged != null) pendingAcknowledgements[txSequence] = onAcknowledged
                offset += take
                if (pending.size >= maxOutgoing) break
            }
        }
    }

    @Volatile private var maxLength = 4000

    private fun readLoop() {
        val chunk = ByteArray(8192)
        try {
            while (!closed) {
                val count = socket.inputStream.read(chunk)
                if (count < 0) throw IOException("iPhone closed the Bluetooth socket")
                synchronized(this) {
                    if (!ready) {
                        val sample = chunk.take(minOf(count, 32)).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
                        DebugLog.add("RFCOMM 收到 $count 字节 · $sample")
                    }
                    incoming.write(chunk, 0, count)
                    processIncoming()
                }
            }
        } catch (error: Exception) {
            if (!closed) onState("iAP2 连接中断：${error.message ?: "未知错误"}")
            close()
        }
    }

    private fun processIncoming() {
        var bytes = incoming.toByteArray()
        var offset = 0
        while (bytes.size - offset >= 6) {
            if (matches(bytes, offset, MARKER)) {
                offset += MARKER.size
                if (!ready) {
                    DebugLog.add("iAP2 收到设备协议标记")
                    onState("检测到 iAP2，正在协商链路")
                    sendSync()
                }
                continue
            }
            if ((bytes[offset].toInt() and 0xFF) != 0xFF || (bytes[offset + 1].toInt() and 0xFF) != 0x5A) {
                offset++
                continue
            }
            val length = u16(bytes, offset + 2)
            if (length < 9 || length > 65535) { offset++; continue }
            if (bytes.size - offset < length) break
            val packet = bytes.copyOfRange(offset, offset + length)
            offset += length
            if (!checksumOk(packet, 0, 9)) {
                DebugLog.add("丢弃 iAP2 帧：头校验失败 · ${packet.take(12).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }}")
                continue
            }
            val control = packet[4].toInt() and 0xFF
            val seq = packet[5].toInt() and 0xFF
            val ack = packet[6].toInt() and 0xFF
            val session = packet[7].toInt() and 0xFF
            val payloadLength = packet.size - 10
            val payload = if (payloadLength > 0) packet.copyOfRange(9, 9 + payloadLength) else null
            if (payload != null && !checksumOk(packet, 9, 9 + payloadLength + 1)) {
                DebugLog.add("丢弃 iAP2 帧：数据校验失败 · ctrl=0x${(packet[4].toInt() and 0xFF).toString(16).uppercase()} len=$payloadLength")
                continue
            }
            lastPacketAt = System.currentTimeMillis()
            if ((control and SYNC) != 0) DebugLog.add("iAP2 收到 SYNC · seq=$seq ack=$ack payload=${payloadLength}B")
            else if ((control and ACK) != 0 && !ready) DebugLog.add("iAP2 协商收到 ACK · seq=$seq ack=$ack session=$session")
            acknowledge(ack)
            if ((control and RESET) != 0) throw IOException("iPhone reset the iAP2 link")
            if ((control and SYNC) != 0) {
                if (payload != null && payload.size >= 10 && payload[0].toInt() == 1) {
                    maxOutgoing = (payload[1].toInt() and 0xFF).coerceIn(1, 64)
                    maxLength = maxOf(64, u16(payload, 2))
                    timeoutMs = maxOf(50, u16(payload, 4))
                }
                rxSequence = seq
                writePacket(ACK, txSequence, rxSequence, 0, null)
            }
            if ((control and ACK) != 0 && !ready) {
                ready = true
                onState("iAP2 链路已建立，正在识别配件")
            }
            if ((control and RETRANSMIT) != 0 && payload != null) {
                payload.forEach { missing -> pending[missing.toInt() and 0xFF]?.let { retrySeq -> writePacket(ACK, missing.toInt() and 0xFF, rxSequence, CONTROL_SESSION, retrySeq) } }
                continue
            }
            if ((control and (ACK or SYNC or RETRANSMIT or RESET)) == 0x00 && payload != null && session == CONTROL_SESSION) {
                if (((seq - rxSequence) and 0xFF) == 1) {
                    rxSequence = seq
                    deliverCsm(payload)
                    writePacket(ACK, txSequence, rxSequence, 0, null)
                }
            } else if ((control and RETRANSMIT) == 0 && payload != null && session == CONTROL_SESSION && (control and SYNC) == 0) {
                if (((seq - rxSequence) and 0xFF) == 1) {
                    rxSequence = seq
                    deliverCsm(payload)
                    writePacket(ACK, txSequence, rxSequence, 0, null)
                }
            }
        }
        if (offset > 0) bytes = bytes.copyOfRange(offset, bytes.size)
        incoming.reset(); incoming.write(bytes)
    }

    private fun deliverCsm(data: ByteArray) {
        csm.write(data)
        var bytes = csm.toByteArray()
        var offset = 0
        while (bytes.size - offset >= 6) {
            if (bytes[offset] != 0x40.toByte() || bytes[offset + 1] != 0x40.toByte()) throw IOException("invalid CSM marker")
            val length = u16(bytes, offset + 2)
            if (length < 6) throw IOException("invalid CSM length")
            if (bytes.size - offset < length) break
            val messageId = u16(bytes, offset + 4)
            val parameters = CsmCodec.parse(bytes, offset + 6, offset + length)
            DebugLog.add("iAP2 收到消息 ${messageId.toString(16).uppercase().padStart(4, '0')} · ${parameters.size} 个参数")
            onMessage(messageId, parameters)
            offset += length
        }
        bytes = bytes.copyOfRange(offset, bytes.size)
        csm.reset(); csm.write(bytes)
    }

    private fun acknowledge(sequence: Int) {
        val iterator = pending.keys.iterator()
        while (iterator.hasNext()) {
            val sent = iterator.next()
            if (((sequence - sent) and 0xFF) < 128) {
                iterator.remove()
                pendingAcknowledgements.remove(sent)?.invoke()
            }
        }
    }

    private fun tick() {
        if (closed) return
        val now = System.currentTimeMillis()
        if (!ready && now - linkStartedAt > NEGOTIATION_TIMEOUT_MS) {
            DebugLog.add("iAP2 链路协商超时 · 未收到有效 SYNC/ACK")
            onState("iAP2 链路协商超时：未收到 iPhone 的有效回应")
            close()
            return
        }
        if (!ready && now - lastSyncAt > 500) sendSync()
        if (pending.isNotEmpty() && now - lastPacketAt > timeoutMs) synchronized(this) {
            if (++retries > 4) { onState("iAP2 确认超时"); close(); return }
            pending.forEach { (seq, payload) -> writePacket(ACK, seq, rxSequence, CONTROL_SESSION, payload) }
            lastPacketAt = now
        }
    }

    private fun sendSync() {
        lastSyncAt = System.currentTimeMillis()
        if (lastSyncAt - lastSyncLogAt >= 2000L) {
            lastSyncLogAt = lastSyncAt
            DebugLog.add("iAP2 发送 SYNC · tx=$txSequence rx=$rxSequence")
        }
        writePacket(SYNC, txSequence, rxSequence, 0, SYNC_PAYLOAD)
    }

    private fun writePacket(control: Int, seq: Int, ack: Int, session: Int, payload: ByteArray?) {
        val length = if (payload == null) 9 else payload.size + 10
        val packet = ByteArray(length)
        packet[0] = 0xFF.toByte(); packet[1] = 0x5A; packet[2] = (length shr 8).toByte(); packet[3] = length.toByte()
        packet[4] = control.toByte(); packet[5] = seq.toByte(); packet[6] = ack.toByte(); packet[7] = session.toByte()
        packet[8] = checksum(packet, 0, 8)
        if (payload != null) { payload.copyInto(packet, 9); packet[packet.lastIndex] = checksum(payload, 0, payload.size) }
        writeRaw(packet)
    }

    private fun writeRaw(data: ByteArray) {
        synchronized(writeLock) { socket.outputStream.write(data); socket.outputStream.flush() }
    }

    private fun checksum(bytes: ByteArray, start: Int, end: Int): Byte {
        var sum = 0
        for (i in start until end) sum += bytes[i].toInt() and 0xFF
        return (-sum).toByte()
    }

    private fun checksumOk(bytes: ByteArray, start: Int, end: Int): Boolean {
        var sum = 0
        for (i in start until end) sum += bytes[i].toInt() and 0xFF
        return sum and 0xFF == 0
    }

    private fun u16(bytes: ByteArray, offset: Int) = ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
    private fun matches(bytes: ByteArray, offset: Int, marker: ByteArray) = marker.indices.all { bytes[offset + it] == marker[it] }

    override fun close() {
        if (closed) return
        closed = true
        ready = false
        timer?.cancel(true)
        scheduler.shutdownNow()
        runCatching { socket.close() }
    }

    companion object {
        private const val CONTROL_SESSION = 10
        private const val ACK = 0x40
        private const val RETRANSMIT = 0x20
        private const val RESET = 0x10
        private const val SYNC = 0x80
        private const val NEGOTIATION_TIMEOUT_MS = 20_000L
        private val MARKER = byteArrayOf(0xFF.toByte(), 0x55, 0x02, 0x00, 0xEE.toByte(), 0x10)
        private val SYNC_PAYLOAD = byteArrayOf(1, 4, 0xFF.toByte(), 0xFF.toByte(), 0x0F, 0xA0.toByte(), 1, 0xF4.toByte(), 4, 3, 10, 0, 2, 11, 2, 1, 12, 1, 2)
    }
}

class Iap2LocationSession(
    private val link: Iap2Link,
    private val identity: MfiIdentity?,
    private val identityDirectory: java.io.File,
    private val bluetoothAddress: ByteArray,
    private val onState: (String) -> Unit
) : AutoCloseable {
    @Volatile private var target = GeoPoint(31.230416, 121.473701)
    @Volatile private var subscribed = false
    @Volatile var authenticated = false
        private set
    private val timer = Executors.newSingleThreadScheduledExecutor()

    init {
        onState(if (identity == null) "MFi 身份未导入；等待配件识别" else "MFi 身份已载入；等待配件识别")
    }

    fun onMessage(id: Int, parameters: Map<Int, ByteArray>) {
        when (id) {
            0x1D00 -> {
                val identityInfo = buildIdentification(bluetoothAddress)
                link.send(0x1D01, identityInfo)
                onState("已发送 iAP2 配件识别信息")
            }
            0x1D02 -> onState("iPhone 已接受配件识别，等待 MFi 认证")
            0x1D03 -> onState("iPhone 拒绝配件识别")
            0xAA00 -> if (identity == null) onState("iPhone 请求 MFi 证书；请先导入身份文件") else {
                val cert = FileIdentity.readCertificate(identityDirectory)
                link.send(0xAA01, CsmCodec.parameter(0, cert))
                onState("已向 iPhone 发送 MFi 证书，等待认证挑战")
            }
            0xAA02 -> {
                val challenge = parameters[0] ?: run { onState("MFi 认证失败：缺少认证挑战"); return }
                val signature = identity?.signChallenge(challenge) ?: return
                link.send(0xAA03, CsmCodec.parameter(0, signature))
                onState("已响应 MFi 认证挑战")
            }
            0xAA04 -> onState("MFi 认证失败")
            0xAA05 -> { authenticated = true; onState("MFi 认证通过，等待 iPhone 订阅定位"); startSendingIfReady() }
            0xFFFA -> { subscribed = true; onState("iPhone 已订阅定位数据"); startSendingIfReady() }
            0xFFFC -> {
                subscribed = false
                stopSending()
                onState("iPhone 已停止定位订阅")
            }
        }
    }

    @Volatile private var sendingEnabled = false
    @Volatile private var periodic: ScheduledFuture<*>? = null
    private val sendingLock = Any()

    fun setTarget(value: GeoPoint) { target = value }
    fun isSubscribed() = subscribed

    fun startSending(value: GeoPoint) {
        synchronized(sendingLock) {
            target = value
            sendingEnabled = true
        }
        onState("已开始发送定位")
        startSendingIfReady()
    }

    fun pauseSending() {
        stopSending()
        onState("定位发送已暂停")
    }

    private fun stopSending() {
        sendingEnabled = false
        synchronized(sendingLock) {
            periodic?.cancel(false)
            periodic = null
        }
    }

    private fun startSendingIfReady() {
        if (!sendingEnabled || !subscribed || !authenticated || !link.ready) return
        synchronized(sendingLock) {
            if (!sendingEnabled || !subscribed || !authenticated || !link.ready) return
            if (periodic != null) return
            val sentPackets = AtomicInteger()
            val acknowledgedPackets = AtomicInteger()
            periodic = timer.scheduleAtFixedRate({
                if (!sendingEnabled || !subscribed || !authenticated || !link.ready) return@scheduleAtFixedRate
                val point = target
                val now = Instant.now()
                val gga = NmeaCodec.gga(point, now)
                val rmc = NmeaCodec.rmc(point, now, 0.0, 0.0)
                val sent = sentPackets.incrementAndGet()
                try {
                    if (!sendingEnabled || !subscribed || !authenticated || !link.ready) return@scheduleAtFixedRate
                    link.send(
                        0xFFFB,
                        CsmCodec.parameter(0, (gga + "\r\n\u0000").toByteArray()),
                        CsmCodec.parameter(0, (rmc + "\r\n\u0000").toByteArray()),
                        onAcknowledged = {
                            val acknowledged = acknowledgedPackets.incrementAndGet()
                            if (acknowledged == 1 || acknowledged % 4 == 0) {
                                onState("iAP2 已确认定位数据 · ${acknowledged}/${sentPackets.get()} 包")
                            }
                        }
                    )
                    if (sent == 1) onState("定位数据已开始下发，等待 iAP2 链路确认")
                } catch (error: Exception) {
                    stopSending()
                    onState("定位发送失败：${error.message ?: error.javaClass.simpleName}")
                }
            }, 0, 250, TimeUnit.MILLISECONDS)
        }
    }

    private fun buildIdentification(adapter: ByteArray): ByteArray {
        val sent = byteArrayOf(0xAA.toByte(), 1, 0xAA.toByte(), 3, 0xFF.toByte(), 0xFB.toByte())
        val received = byteArrayOf(0xAA.toByte(), 0, 0xAA.toByte(), 2, 0xAA.toByte(), 4, 0xAA.toByte(), 5, 0xFF.toByte(), 0xFA.toByte(), 0xFF.toByte(), 0xFC.toByte())
        val transport = CsmCodec.parameter(17, CsmCodec.parameter(0, CsmCodec.u16(0)) + CsmCodec.parameter(1, CsmCodec.string("blue")) + CsmCodec.parameter(2, byteArrayOf()) + CsmCodec.parameter(3, adapter) + CsmCodec.parameter(4, CsmCodec.string("blue")) + CsmCodec.parameter(5, byteArrayOf()))
        val location = CsmCodec.parameter(22, CsmCodec.parameter(0, CsmCodec.u16(0)) + CsmCodec.parameter(1, CsmCodec.string("iAP2 Location")) + CsmCodec.parameter(17, byteArrayOf()) + CsmCodec.parameter(18, byteArrayOf()))
        return listOf(
            CsmCodec.parameter(0, CsmCodec.string("经纬 iAP2")),
            CsmCodec.parameter(1, CsmCodec.string("Loc1,1")),
            CsmCodec.parameter(2, CsmCodec.string("Jingwei")),
            CsmCodec.parameter(3, CsmCodec.string("JW00000001")),
            CsmCodec.parameter(4, CsmCodec.string("0.1.0")),
            CsmCodec.parameter(5, CsmCodec.string("1.0")),
            CsmCodec.parameter(6, sent), CsmCodec.parameter(7, received),
            CsmCodec.parameter(8, byteArrayOf(0)), CsmCodec.parameter(9, CsmCodec.u16(20)),
            CsmCodec.parameter(12, CsmCodec.string("en")), CsmCodec.parameter(13, CsmCodec.string("en")),
            transport, location
        ).fold(ByteArray(0)) { acc, value -> acc + value }
    }

    override fun close() {
        subscribed = false
        stopSending()
        timer.shutdownNow()
    }
}

private object FileIdentity {
    fun readCertificate(contextDirectory: java.io.File): ByteArray = java.io.File(contextDirectory, "certificate.p7b").readBytes()
}

private object NmeaCodec {
    private val date = DateTimeFormatter.ofPattern("ddMMyy").withZone(ZoneOffset.UTC)
    private val time = DateTimeFormatter.ofPattern("HHmmss.SS").withZone(ZoneOffset.UTC)
    fun gga(point: GeoPoint, at: Instant): String {
        val body = "GPGGA,${time.format(at)},${coordinate(point.lat, true)},${coordinate(point.lon, false)},1,08,1.0,0.0,M,0.0,M,,"
        return sentence(body)
    }
    fun rmc(point: GeoPoint, at: Instant, speedKmh: Double, bearing: Double): String {
        val knots = speedKmh / 1.852
        val body = "GPRMC,${time.format(at)},A,${coordinate(point.lat, true)},${coordinate(point.lon, false)},${knots.nmea()},${bearing.nmea()},${date.format(at)},,,A"
        return sentence(body)
    }
    private fun coordinate(value: Double, latitude: Boolean): String {
        val absolute = kotlin.math.abs(value)
        val degrees = absolute.toInt()
        val minutes = (absolute - degrees) * 60.0
        return if (latitude) "%02d%07.4f,%s".format(degrees, minutes, if (value >= 0) "N" else "S") else "%03d%07.4f,%s".format(degrees, minutes, if (value >= 0) "E" else "W")
    }
    private fun sentence(body: String): String {
        var checksum = 0
        body.forEach { checksum = checksum xor it.code }
        return "$" + body + "*%02X".format(checksum)
    }
}

private fun Double.nmea() = String.format(java.util.Locale.US, "%.1f", this)

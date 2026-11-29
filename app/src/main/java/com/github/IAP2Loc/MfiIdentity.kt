package com.github.IAP2Loc

import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.interfaces.ECPrivateKey
import java.security.spec.PKCS8EncodedKeySpec

class MfiIdentity private constructor(
    private val privateKey: ECPrivateKey,
    val certificateCount: Int,
    private val leaf: java.security.cert.X509Certificate
) {
    fun verifyKeyMatchesCertificate() {
        val challenge = ByteArray(32).also(java.security.SecureRandom()::nextBytes)
        val signature = Signature.getInstance("SHA256withECDSA").run { initSign(privateKey); update(challenge); sign() }
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(leaf.publicKey)
        verifier.update(challenge)
        check(verifier.verify(signature)) { "私钥和证书不匹配" }
    }

    fun signChallenge(challenge: ByteArray): ByteArray {
        require(challenge.size == 32) { "iAP2 认证挑战长度不是 32 字节" }
        val der = Signature.getInstance("NONEwithECDSA").run { initSign(privateKey); update(challenge); sign() }
        return derToP1363LowS(der)
    }

    companion object {
        fun load(directory: File): MfiIdentity {
            val keyFile = File(directory, "identity.pk8")
            val certificateFile = File(directory, "certificate.p7b")
            require(keyFile.isFile && certificateFile.isFile) { "请同时导入 identity.pk8 和 certificate.p7b" }
            val factory = CertificateFactory.getInstance("X.509")
            val certificates = factory.generateCertificates(certificateFile.inputStream()).map { it as java.security.cert.X509Certificate }
            require(certificates.isNotEmpty()) { "证书文件中没有 X.509 证书" }
            val encoded = keyFile.readBytes()
            val keyFactory = KeyFactory.getInstance("EC")
            val key = runCatching { keyFactory.generatePrivate(PKCS8EncodedKeySpec(encoded)) }
                .recoverCatching { keyFactory.generatePrivate(PKCS8EncodedKeySpec(wrapSec1(encoded))) }
                .getOrElse { throw IllegalArgumentException("无法读取 P-256 私钥，请检查 PKCS#8/SEC1 DER 文件", it) }
            require(key is ECPrivateKey && key.params.order.bitLength() == 256) { "身份私钥不是 P-256" }
            return MfiIdentity(key, certificates.size, certificates.first())
        }

        private fun wrapSec1(sec1: ByteArray): ByteArray {
            val algorithm = hex("301306072A8648CE3D020106082A8648CE3D030107")
            val version = byteArrayOf(0x02, 0x01, 0x00)
            val privateOctets = der(0x04, sec1)
            return der(0x30, version + algorithm + privateOctets)
        }

        private fun der(tag: Int, body: ByteArray): ByteArray = byteArrayOf(tag.toByte()) + derLength(body.size) + body

        private fun derLength(size: Int): ByteArray = when {
            size < 128 -> byteArrayOf(size.toByte())
            size <= 255 -> byteArrayOf(0x81.toByte(), size.toByte())
            else -> byteArrayOf(0x82.toByte(), (size shr 8).toByte(), size.toByte())
        }

        private fun hex(value: String): ByteArray = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        private fun derToP1363LowS(signature: ByteArray): ByteArray {
            val input = java.io.ByteArrayInputStream(signature)
            require(input.read() == 0x30) { "ECDSA 签名格式错误" }
            readDerLength(input)
            require(input.read() == 0x02) { "ECDSA 签名格式错误" }
            val r = ByteArray(readDerLength(input)).also { check(input.read(it) == it.size) }
            require(input.read() == 0x02) { "ECDSA 签名格式错误" }
            val s = ByteArray(readDerLength(input)).also { check(input.read(it) == it.size) }
            val order = BigInteger("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16)
            var scalarS = BigInteger(1, s)
            if (scalarS > order.shiftRight(1)) scalarS = order.subtract(scalarS)
            return ByteArray(64).also { out -> copyScalar(BigInteger(1, r), out, 0); copyScalar(scalarS, out, 32) }
        }

        private fun readDerLength(input: java.io.ByteArrayInputStream): Int {
            val first = input.read()
            if (first < 0x80) return first
            val bytes = first and 0x7F
            require(bytes in 1..2) { "ECDSA 签名长度格式错误" }
            var value = 0
            repeat(bytes) { value = (value shl 8) or input.read() }
            return value
        }

        private fun copyScalar(value: BigInteger, output: ByteArray, offset: Int) {
            val bytes = value.toByteArray().let { if (it.size == 33 && it[0] == 0.toByte()) it.copyOfRange(1, 33) else it }
            require(bytes.size <= 32) { "ECDSA P-256 签名数值超长" }
            bytes.copyInto(output, offset + 32 - bytes.size)
        }
    }
}

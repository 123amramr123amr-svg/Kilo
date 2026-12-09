package com.personalaiagent.domain.usecase.agent

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** A private key and its self-signed certificate, ready for v2/v3 APK signing. */
class SigningKey(
    val alias: String,
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
) {
    /** `AB:CD:…`, the fingerprint a person compares with `apksigner verify --print-certs`. */
    val fingerprint: String
        get() = certificate.encoded
            .let { java.security.MessageDigest.getInstance("SHA-256").digest(it) }
            .joinToString(":") { "%02X".format(it.toInt() and 0xff) }
}

/**
 * Creates the signing identity on the device.
 *
 * An APK signature needs a certificate, and a certificate needs an X.509 DER
 * structure with a signature over it. Rather than ship BouncyCastle (megabytes, a
 * second crypto stack) this writes the small subset of DER that a self-signed
 * certificate needs and validates the result with `CertificateFactory` — if the
 * encoding is wrong, that call fails instead of producing a broken APK.
 */
object SigningKeys {

    fun create(alias: String = "kilo", validityYears: Int = 30): Outcome<SigningKey> = runCatching {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048, SecureRandom())
        val pair = generator.generateKeyPair()

        val algorithm = sequence(oid(1, 2, 840, 113549, 1, 1, 11), der(0x05, ByteArray(0)))
        val name = sequence(setOf(sequence(oid(2, 5, 4, 3), utf8(alias))))
        val now = System.currentTimeMillis()
        val validity = sequence(
            time(now - DAY_MS),
            time(now + validityYears * 365L * DAY_MS),
        )
        val serial = ByteArray(8).also { SecureRandom().nextBytes(it); it[0] = (it[0].toInt() and 0x7f).toByte() }
        val tbs = sequence(
            der(0xA0, integer(byteArrayOf(2))),   // version: v3
            integer(serial),
            algorithm,
            name,                                  // issuer
            validity,
            name,                                  // subject
            pair.public.encoded,                   // SubjectPublicKeyInfo, already DER
        )
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(pair.private)
            update(tbs)
            sign()
        }
        val certificateDer = sequence(tbs, algorithm, der(0x03, byteArrayOf(0) + signature))
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certificateDer)) as X509Certificate
        certificate.verify(pair.public)
        Outcome.Success(SigningKey(alias, pair.private, certificate))
    }.getOrElse { error -> Outcome.Failure(AppError.Unknown(error.message ?: "key_failed")) }

    // ------------------------------------------------------------------ DER

    private fun der(tag: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val length = body.size
        if (length < 0x80) {
            out.write(length)
        } else {
            val bytes = lengthBytes(length)
            out.write(0x80 or bytes.size)
            out.write(bytes)
        }
        out.write(body)
        return out.toByteArray()
    }

    private fun lengthBytes(value: Int): ByteArray {
        var count = 0
        var remaining = value
        while (remaining > 0) {
            count++
            remaining = remaining shr 8
        }
        val bytes = ByteArray(count)
        var rest = value
        for (index in count - 1 downTo 0) {
            bytes[index] = (rest and 0xff).toByte()
            rest = rest shr 8
        }
        return bytes
    }

    private fun sequence(vararg parts: ByteArray): ByteArray = der(0x30, concat(parts))

    private fun setOf(vararg parts: ByteArray): ByteArray = der(0x31, concat(parts))

    private fun concat(parts: Array<out ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }

    private fun integer(value: ByteArray): ByteArray =
        der(0x02, if (value.isNotEmpty() && value[0] < 0) byteArrayOf(0) + value else value)

    private fun utf8(value: String): ByteArray = der(0x0C, value.toByteArray(Charsets.UTF_8))

    private fun oid(vararg nodes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(nodes[0] * 40 + nodes[1])
        for (index in 2 until nodes.size) {
            var value = nodes[index]
            val stack = ArrayList<Int>()
            stack.add(value and 0x7f)
            value = value shr 7
            while (value > 0) {
                stack.add((value and 0x7f) or 0x80)
                value = value shr 7
            }
            stack.asReversed().forEach { out.write(it) }
        }
        return der(0x06, out.toByteArray())
    }

    /**
     * X.509 time: UTCTime for 1950–2049, GeneralizedTime outside it.
     *
     * A certificate that runs to 2056 written as `yy=56` is read back as **1956**,
     * which makes it expired — the exact bug that made every signature fail
     * verification until the encoding switched by year.
     */
    private fun time(epochMillis: Long): ByteArray {
        val calendar = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        calendar.timeInMillis = epochMillis
        val year = calendar.get(java.util.Calendar.YEAR)
        val pattern = if (year in 1950..2049) "yyMMddHHmmss'Z'" else "yyyyMMddHHmmss'Z'"
        val format = SimpleDateFormat(pattern, Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        val tag = if (year in 1950..2049) 0x17 else 0x18
        return der(tag, format.format(Date(epochMillis)).toByteArray(Charsets.US_ASCII))
    }

    private const val DAY_MS = 24L * 60L * 60L * 1000L
}

/** Signs an APK with v2 and v3 schemes through apksig — the library `apksigner` uses. */
object ApkSignerTool {

    fun sign(apk: ByteArray, key: SigningKey, workDir: File? = null): Outcome<ByteArray> {
        if (apk.size < 4 || apk[0] != 'P'.code.toByte() || apk[1] != 'K'.code.toByte()) {
            return Outcome.Failure(AppError.InvalidInput("not_an_apk"))
        }
        val directory = workDir ?: File(System.getProperty("java.io.tmpdir") ?: ".")
        var input: File? = null
        var output: File? = null
        return runCatching {
            input = File.createTempFile("kilo-unsigned", ".apk", directory)
            output = File.createTempFile("kilo-signed", ".apk", directory)
            input!!.writeBytes(apk)
            val config = ApkSigner.SignerConfig.Builder(
                "CERT",
                key.privateKey,
                listOf(key.certificate),
            ).build()
            ApkSigner.Builder(listOf(config))
                .setInputApk(input!!)
                .setOutputApk(output!!)
                // v1 as well: a verifier that cannot read the manifest's minSdk
                // (ours is a fixture) assumes the worst and demands META-INF.
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .build()
                .sign()
            Outcome.Success(output!!.readBytes())
        }.getOrElse { error ->
            Outcome.Failure(AppError.Unknown(error.message ?: "sign_failed"))
        }.also {
            input?.delete()
            output?.delete()
        }
    }

    /** True when the APK carries a signature the platform would accept. */
    fun verify(apk: ByteArray): Boolean = verifyReport(apk) == VERIFIED

    /**
     * The verifier's own words, so a failure says *which* check failed instead of
     * "not verified" — the difference between a bad digest and a bad certificate.
     */
    fun verifyReport(apk: ByteArray): String {
        var file: File? = null
        return try {
            file = File.createTempFile("kilo-verify", ".apk")
            file.writeBytes(apk)
            val result = ApkVerifier.Builder(file).build().verify()
            if (result.isVerified) {
                VERIFIED
            } else {
                result.errors.joinToString("; ") { it.toString() }.ifEmpty { "unverified" }
            }
        } catch (error: Exception) {
            error::class.java.simpleName + ": " + (error.message ?: "")
        } finally {
            file?.delete()
        }
    }

    private const val VERIFIED = "verified"
}

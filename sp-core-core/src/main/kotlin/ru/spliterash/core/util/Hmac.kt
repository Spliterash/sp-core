package ru.spliterash.core.util

import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** HMAC signatures of webhooks and tokens. A signature is compared in constant time; a malformed one simply does not match. */
object Hmac {
    const val SHA_256 = "HmacSHA256"

    fun sign(key: ByteArray, data: ByteArray, algorithm: String = SHA_256): ByteArray {
        val mac = Mac.getInstance(algorithm)
        mac.init(SecretKeySpec(key, algorithm))
        return mac.doFinal(data)
    }

    fun signHex(key: ByteArray, data: ByteArray, algorithm: String = SHA_256): String = HexFormat.of().formatHex(sign(key, data, algorithm))

    fun signBase64(key: ByteArray, data: ByteArray, algorithm: String = SHA_256): String = Base64.getEncoder().encodeToString(sign(key, data, algorithm))

    fun verifyHex(key: ByteArray, data: ByteArray, signature: String, algorithm: String = SHA_256): Boolean =
        verify(key, data, algorithm) { HexFormat.of().parseHex(signature) }

    fun verifyBase64(key: ByteArray, data: ByteArray, signature: String, algorithm: String = SHA_256): Boolean =
        verify(key, data, algorithm) { Base64.getDecoder().decode(signature) }

    private fun verify(key: ByteArray, data: ByteArray, algorithm: String, decode: () -> ByteArray): Boolean {
        val given = try {
            decode()
        } catch (_: IllegalArgumentException) {
            return false
        }
        return MessageDigest.isEqual(sign(key, data, algorithm), given)
    }
}

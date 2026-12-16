package tieplate.core.ledger

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

public object Hashing {
    /** The previous-hash value of the first link in any chain. */
    public val GENESIS: String = "0".repeat(64)

    public fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    public fun sha256Hex(bytes: ByteArray): String = sha256(bytes).toHex()

    public fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

    public fun ByteArray.toHex(): String {
        val hex = "0123456789abcdef"
        val out = CharArray(size * 2)
        for (i in indices) {
            val v = this[i].toInt() and 0xff
            out[i * 2] = hex[v ushr 4]
            out[i * 2 + 1] = hex[v and 0x0f]
        }
        return String(out)
    }

    public fun String.hexToBytes(): ByteArray {
        require(length % 2 == 0) { "Odd-length hex" }
        return ByteArray(length / 2) { i -> substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    public fun isSha256Hex(s: String): Boolean = s.length == 64 && s.all { it in '0'..'9' || it in 'a'..'f' }
}

/** An Ed25519 key pair as raw 32-byte keys. */
public class SigningKey(
    public val privateKey: ByteArray,
) {
    init {
        require(privateKey.size == Ed25519PrivateKeyParameters.KEY_SIZE) { "Ed25519 private keys are 32 bytes" }
    }

    public val publicKey: ByteArray = Ed25519PrivateKeyParameters(privateKey, 0).generatePublicKey().encoded

    /** A short, stable identifier for the public key: the first 16 hex digits of its SHA-256. */
    public val keyId: String = Ed25519.keyId(publicKey)

    public fun sign(message: ByteArray): ByteArray = Ed25519.sign(privateKey, message)

    public companion object {
        public fun generate(random: SecureRandom = SecureRandom()): SigningKey = SigningKey(Ed25519PrivateKeyParameters(random).encoded)
    }
}

/** Ed25519 signatures (RFC 8032), via the Bouncy Castle lightweight API so Android and the JVM match. */
public object Ed25519 {
    public fun keyId(publicKey: ByteArray): String = Hashing.sha256Hex(publicKey).take(16)

    public fun sign(
        privateKey: ByteArray,
        message: ByteArray,
    ): ByteArray {
        val signer = Ed25519Signer()
        signer.init(true, Ed25519PrivateKeyParameters(privateKey, 0))
        signer.update(message, 0, message.size)
        return signer.generateSignature()
    }

    public fun verify(
        publicKey: ByteArray,
        message: ByteArray,
        signature: ByteArray,
    ): Boolean =
        try {
            if (publicKey.size != Ed25519PublicKeyParameters.KEY_SIZE || signature.size != 64) {
                false
            } else {
                val verifier = Ed25519Signer()
                verifier.init(false, Ed25519PublicKeyParameters(publicKey, 0))
                verifier.update(message, 0, message.size)
                verifier.verifySignature(signature)
            }
        } catch (_: IllegalArgumentException) {
            false
        }

    public fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    public fun decode(text: String): ByteArray = Base64.getDecoder().decode(text)
}

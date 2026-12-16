package tieplate.server.auth

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Argon2id password hashing (OWASP minimum: m = 19 MiB, t = 2, p = 1), stored in PHC string format. */
object Passwords {
    private const val MEMORY_KIB = 19_456
    private const val ITERATIONS = 2
    private const val PARALLELISM = 1
    private const val HASH_BYTES = 32
    private val random = SecureRandom()
    private val b64 = Base64.getEncoder().withoutPadding()
    private val b64d = Base64.getDecoder()

    fun hash(password: String): String {
        val salt = ByteArray(16).also(random::nextBytes)
        val out = derive(password, salt, MEMORY_KIB, ITERATIONS, PARALLELISM, HASH_BYTES)
        return "\$argon2id\$v=19\$m=$MEMORY_KIB,t=$ITERATIONS,p=$PARALLELISM\$${b64.encodeToString(salt)}\$${b64.encodeToString(out)}"
    }

    fun verify(
        password: String,
        stored: String,
    ): Boolean {
        val parts = stored.split('$')
        if (parts.size != 6 || parts[1] != "argon2id") return false
        val params = parts[3].split(',').associate { it.substringBefore('=') to it.substringAfter('=').toInt() }
        val salt = b64d.decode(parts[4])
        val expected = b64d.decode(parts[5])
        val actual = derive(password, salt, params.getValue("m"), params.getValue("t"), params.getValue("p"), expected.size)
        return MessageDigest.isEqual(expected, actual)
    }

    /** Minimum policy: 10 characters. Long passphrases are better than complex short ones (NIST SP 800-63B). */
    fun problem(password: String): String? =
        when {
            password.length < 10 -> "Passwords must be at least 10 characters"
            password.length > 256 -> "Passwords must be at most 256 characters"
            else -> null
        }

    private fun derive(
        password: String,
        salt: ByteArray,
        m: Int,
        t: Int,
        p: Int,
        len: Int,
    ): ByteArray {
        val gen = Argon2BytesGenerator()
        gen.init(
            Argon2Parameters
                .Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(m)
                .withIterations(t)
                .withParallelism(p)
                .withSalt(salt)
                .build(),
        )
        val out = ByteArray(len)
        gen.generateBytes(password.toByteArray(Charsets.UTF_8), out)
        return out
    }
}

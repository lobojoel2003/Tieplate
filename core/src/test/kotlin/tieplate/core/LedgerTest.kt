package tieplate.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tieplate.core.ledger.CanonicalJson
import tieplate.core.ledger.DeviceChain
import tieplate.core.ledger.Ed25519
import tieplate.core.ledger.Hashing
import tieplate.core.ledger.Ledger
import tieplate.core.ledger.Records
import tieplate.core.ledger.SigningKey
import tieplate.core.record.Person
import tieplate.core.record.RecordKind
import java.security.SecureRandom
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LedgerTest {
    private val key = SigningKey.generate(SecureRandom.getInstance("SHA1PRNG").apply { setSeed(42) })
    private val author = Person("u1", "Sam Ortega")

    private fun payload(
        id: String,
        note: String = "ok",
    ) = buildJsonObject {
        put("id", id)
        put("note", note)
        put("milepost", 4380)
    }

    @Test
    fun `canonical json sorts keys and escapes minimally`() {
        val e =
            buildJsonObject {
                put("b", 1)
                put("a", "x\"y\n\u0001é")
                put(
                    "c",
                    buildJsonArray {
                        add(JsonPrimitive(true))
                        add(JsonPrimitive(-3))
                    },
                )
            }
        assertEquals("""{"a":"x\"y\n\u0001é","b":1,"c":[true,-3]}""", CanonicalJson.encode(e))
    }

    @Test
    fun `canonical json rejects floating point`() {
        assertFailsWith<IllegalArgumentException> { CanonicalJson.encode(buildJsonObject { put("x", 1.5) }) }
    }

    @Test
    fun `known sha256 vector`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Hashing.sha256Hex("abc"))
    }

    @Test
    fun `ed25519 matches the RFC 8032 test vector`() {
        // RFC 8032 section 7.1, TEST 1 (empty message).
        val sk = with(Hashing) { "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60".hexToBytes() }
        val k = SigningKey(sk)
        assertEquals("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a", with(Hashing) { k.publicKey.toHex() })
        assertEquals(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
            with(Hashing) { k.sign(ByteArray(0)).toHex() },
        )
    }

    @Test
    fun `sealed records verify and chain on the device`() {
        var chain = DeviceChain("tablet-1")
        val (r1, c1) = Records.seal(RecordKind.INSPECTION, "r1", "rr", author, key, chain, payload("r1"), Instant.parse("2026-12-15T13:00:00Z"))
        chain = c1
        val (r2, _) = Records.seal(RecordKind.INSPECTION, "r2", "rr", author, key, chain, payload("r2"), Instant.parse("2026-12-15T14:00:00Z"))
        assertTrue(Records.verify(r1, key.publicKey).ok)
        assertTrue(Records.verify(r2, key.publicKey).ok)
        assertEquals(Hashing.GENESIS, r1.prevDeviceHash)
        assertEquals(r1.recordHash, r2.prevDeviceHash)
        assertEquals(emptyList(), Records.verifyDeviceChain(listOf(r2, r1)))
        assertEquals("2026-12-15T13:00:00Z", r1.signedAt)
    }

    @Test
    fun `any change to a sealed record is detected`() {
        val (r, _) = Records.seal(RecordKind.INSPECTION, "r1", "rr", author, key, DeviceChain("d"), payload("r1"), Instant.now())
        val tamperedPayload = r.copy(payload = payload("r1", "changed"))
        assertFalse(Records.verify(tamperedPayload, key.publicKey).ok)
        val rehashed = tamperedPayload.copy(payloadHash = Records.payloadHash(tamperedPayload.payload))
        val check = Records.verify(rehashed, key.publicKey)
        assertFalse(check.ok)
        assertTrue(check.problems.any { "Record hash" in it })
        val otherKey = SigningKey.generate()
        assertFalse(Records.verify(r, otherKey.publicKey).ok)
        assertFalse(Records.verify(r.copy(authorName = "Someone Else"), key.publicKey).ok)
        assertFalse(Records.verify(r, null).ok)
    }

    @Test
    fun `a record removed from a device leaves a gap`() {
        var chain = DeviceChain("d")
        val recs =
            (1..3).map { i ->
                val (r, c) = Records.seal(RecordKind.INSPECTION, "r$i", "rr", author, key, chain, payload("r$i"), Instant.now())
                chain = c
                r
            }
        val problems = Records.verifyDeviceChain(listOf(recs[0], recs[2]))
        assertTrue(problems.any { "Gap" in it }, problems.toString())
    }

    @Test
    fun `server ledger detects edits and deletions`() {
        var prev: tieplate.core.ledger.LedgerEntry? = null
        val entries =
            (1..4).map { i ->
                Ledger.next(prev, "r$i", Hashing.sha256Hex("record $i"), "2026-12-15T13:0$i:00Z").also { prev = it }
            }
        assertTrue(Ledger.verify(entries).ok)
        assertFalse(Ledger.verify(entries.filterNot { it.seq == 2L }).ok)
        val edited = entries.map { if (it.seq == 3L) it.copy(recordHash = Hashing.sha256Hex("forged")) else it }
        assertFalse(Ledger.verify(edited).ok)
        val hashes = entries.associate { it.recordId to it.recordHash } + ("r4" to Hashing.sha256Hex("other"))
        assertFalse(Ledger.verify(entries, hashes).ok)
        assertEquals(entries.last().entryHash, Ledger.verify(entries).headHash)
    }

    @Test
    fun `key ids are stable`() {
        assertEquals(16, key.keyId.length)
        assertEquals(key.keyId, Ed25519.keyId(key.publicKey))
    }
}

package tieplate.core.ledger

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * One link in the server's append-only ledger. Each entry commits to the
 * record hash it stores and to the entry before it, so altering, removing or
 * reordering any stored record breaks every later [entryHash].
 */
@Serializable
public data class LedgerEntry(
    val seq: Long,
    val recordId: String,
    val recordHash: String,
    val prevEntryHash: String,
    val receivedAt: String,
    val entryHash: String,
)

@Serializable
public data class ChainVerification(
    val ok: Boolean,
    val entries: Long,
    val headHash: String,
    val problems: List<String>,
)

public object Ledger {
    public fun entryHash(
        seq: Long,
        recordId: String,
        recordHash: String,
        prevEntryHash: String,
        receivedAt: String,
    ): String =
        Hashing.sha256Hex(
            CanonicalJson.encodeToBytes(
                buildJsonObject {
                    put("seq", seq)
                    put("recordId", recordId)
                    put("recordHash", recordHash)
                    put("prevEntryHash", prevEntryHash)
                    put("receivedAt", receivedAt)
                },
            ),
        )

    public fun next(
        prev: LedgerEntry?,
        recordId: String,
        recordHash: String,
        receivedAt: String,
    ): LedgerEntry {
        val seq = (prev?.seq ?: 0) + 1
        val prevHash = prev?.entryHash ?: Hashing.GENESIS
        return LedgerEntry(seq, recordId, recordHash, prevHash, receivedAt, entryHash(seq, recordId, recordHash, prevHash, receivedAt))
    }

    /** Recomputes every link. [recordHashes] maps record ids to hashes recomputed from the stored records. */
    public fun verify(
        entries: List<LedgerEntry>,
        recordHashes: Map<String, String>? = null,
    ): ChainVerification {
        val problems = ArrayList<String>()
        var prev = Hashing.GENESIS
        var expectedSeq = 1L
        for (e in entries.sortedBy { it.seq }) {
            if (e.seq != expectedSeq) problems += "Entry $expectedSeq is missing (found ${e.seq})"
            if (e.prevEntryHash != prev) problems += "Entry ${e.seq} does not link to entry ${e.seq - 1}"
            val h = entryHash(e.seq, e.recordId, e.recordHash, e.prevEntryHash, e.receivedAt)
            if (h != e.entryHash) problems += "Entry ${e.seq} hash does not match its contents"
            val actual = recordHashes?.get(e.recordId)
            if (recordHashes != null && actual != e.recordHash) {
                problems += "Record ${e.recordId} (entry ${e.seq}) no longer matches the hash in the ledger"
            }
            prev = e.entryHash
            expectedSeq = e.seq + 1
        }
        return ChainVerification(problems.isEmpty(), entries.size.toLong(), prev, problems)
    }
}

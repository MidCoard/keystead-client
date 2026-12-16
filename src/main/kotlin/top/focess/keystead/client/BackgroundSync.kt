package top.focess.keystead.client

import top.focess.keystead.client.i18n.Strings

/** Poll the event stream without moving the user's download cursor or accepting a record.
 * A periodic full comparison also catches history removals that append no event.
 */
internal class BackgroundSync {
    private var probes = 0

    fun changedRecords(
        cursor: Long?,
        probe: (Long) -> PersonalVaultRecordPage,
        refresh: () -> List<PersonalVaultRecord>,
    ): List<PersonalVaultRecord>? {
        if (cursor != null && probes < 4) {
            val page = probe(cursor)
            probes++
            if (page.records.isEmpty() && page.highestSequence == cursor) return null
        }
        probes = 0
        return refresh()
    }
}

internal fun PersonalVaultRecordInventory.attention(strings: Strings): String? {
    if (vaultMismatch) return strings.syncMismatch
    val entries = comparisons.orEmpty()
    if (entries.any { it.status == RecordComparisonStatus.HASH_MISMATCH ||
            it.status == RecordComparisonStatus.CONFLICT ||
            it.status == RecordComparisonStatus.UNVERIFIED ||
            it.status == RecordComparisonStatus.LEGACY_UNVERIFIABLE }) return strings.syncAttention
    val downloads = entries.count { it.canReviewDownload }
    return if (downloads > 0) "${strings.syncReview} ($downloads)" else null
}

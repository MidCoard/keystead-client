package top.focess.keystead.client

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal data class BreachFinding(val revision: Long?, val count: Int)

internal fun Map<String, BreachFinding>.currentFindings(
    revisions: Map<String, Long?>,
): Map<String, BreachFinding> =
    filter { (id, finding) -> id in revisions && finding.revision == revisions[id] }

internal fun PasswordBreachAuditResult.mergeFindings(
    previous: Map<String, BreachFinding>,
    revisions: Map<String, Long?>,
): Map<String, BreachFinding> =
    previous.currentFindings(revisions).filterKeys { it !in checkedSecretIds } +
        findings.mapValues { (id, count) -> BreachFinding(revisions.getValue(id), count) }

// Only opaque identifiers for acknowledged record versions leave memory. Never use password
// material here, even when the breach lookup already has a digest available.
internal class BreachNoticeStore(directory: Path, private val vault: String) {
    private val file = directory.resolve("breach-notices").resolve(RecordDisplayHash.of(vault))

    fun key(id: String, revision: Long?): String = RecordDisplayHash.of("$vault/$id/$revision")

    fun load(): Set<String> =
        try {
            Files.readAllLines(file).toSet()
        } catch (_: IOException) {
            emptySet()
        }

    fun save(keys: Set<String>) {
        Files.createDirectories(file.parent)
        val temporary = Files.createTempFile(file.parent, "notices-", ".tmp")
        try {
            Files.write(temporary, keys)
            Files.move(temporary, file, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}

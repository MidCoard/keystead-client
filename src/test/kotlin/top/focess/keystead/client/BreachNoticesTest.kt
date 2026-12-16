package top.focess.keystead.client

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BreachNoticesTest {
    @Test
    fun acknowledgementSurvivesRestartForOnlyThatVaultAndRecordVersion() {
        val directory = Files.createTempDirectory("breach-notices-test")
        try {
            val store = BreachNoticeStore(directory, "vault-a")
            assertTrue(store.load().isEmpty())
            val key = store.key("first-login", 1)
            store.save(setOf(key))
            val restarted = BreachNoticeStore(directory, "vault-a")
            val saved = restarted.load()
            assertEquals(setOf(restarted.key("first-login", 1)), saved)
            assertFalse(restarted.key("first-login", 2) in saved)
            assertFalse(restarted.key("second-login", 1) in saved)
            assertTrue(BreachNoticeStore(directory, "vault-b").load().isEmpty())
            assertFalse(key.contains("first-login") || key.contains("vault-a"))
            val next = saved + restarted.key("second-login", 1)
            restarted.save(next)
            assertEquals(next, store.load())
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun failedChecksKeepOnlyFindingsForUnchangedRecords() {
        val old = listOf("failed", "edited", "deleted", "clean", "updated").associateWith { BreachFinding(1, 3) }
        val revisions = mapOf("failed" to 1L, "edited" to 2L, "clean" to 1L, "updated" to 1L, "new" to 1L)
        assertEquals(setOf("failed", "clean", "updated"), old.currentFindings(revisions).keys)
        val audit = PasswordBreachAuditResult(mapOf("updated" to 8, "new" to 42), setOf("clean", "updated", "new"), 3, 2)
        assertEquals(
            mapOf("failed" to BreachFinding(1, 3), "updated" to BreachFinding(1, 8), "new" to BreachFinding(1, 42)),
            audit.mergeFindings(old, revisions),
        )
    }
}

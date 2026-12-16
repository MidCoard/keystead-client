package top.focess.keystead.client

import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PasswordHealthTest {
    @Test
    fun checksLocalPasswordsWithoutNetworkAndCountsOverlapsOnce() {
        val directory = createTempDirectory("health")
        try {
            LocalVaultSession.openOrCreate(directory.resolve("vault.kvault"), "example-passphrase".toCharArray()).use { vault ->
                val one = vault.addLogin("Alpha", "alice", "short", null)
                val two = vault.addLogin("Beta", "bob", "short", null)
                val three = vault.addLogin("Gamma", "charlie", "long-example-only-123", null)
                val rows = vault.listSecrets().map { if (it.id == three) it.copy(expiry = "2026-12-30") else it }
                val local = LocalPasswordHealth.scan(vault, setOf(one, two, three))
                val health = PasswordHealth.summarize(rows, setOf(two), local, 1, LocalDate.parse("2026-12-16"))
                assertEquals(setOf(one, two), health.weak)
                assertEquals(setOf(one, two), health.reused)
                assertEquals(setOf(three), health.expiring)
                assertEquals(setOf(one, two, three), health.ids(HealthFilter.ALL))
                assertEquals(setOf(two), health.ids(HealthFilter.EXPOSED))
                assertTrue(health.incomplete)
                assertFalse(health.checking)
                assertTrue(LocalPasswordHealth.scan(vault, setOf(one, three)).reused.isEmpty())
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}

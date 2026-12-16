package top.focess.keystead.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QuickAccessTest {
    @Test
    fun searchesLoginMetadataWithoutIncludingOtherTypes() {
        val beta = SecretListItem("2", "Beta", "LOGIN_PASSWORD", null, null, null, null,
            username = "alex", url = "https://sample.test/login")
        val alpha = beta.copy(id = "1", title = "Alpha", username = "bob")
        val rows = listOf(beta, alpha, beta.copy(id = "3", type = "SECURE_NOTE"))
        assertEquals(listOf(alpha, beta), quickMatches(rows, "SAMPLE.test"))
        assertEquals(listOf(beta), quickMatches(rows, "Alex"))
        assertTrue(quickMatches(rows, "no-such-login").isEmpty())
    }
}

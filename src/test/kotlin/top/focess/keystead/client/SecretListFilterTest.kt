package top.focess.keystead.client

import kotlin.test.Test
import kotlin.test.assertEquals
import top.focess.keystead.model.SecretType

class SecretListFilterTest {
    private val secrets =
        listOf(
            SecretListItem(
                id = "github-login",
                username = "alice@example.org",
                url = "https://login.example.net",
                tags = setOf("personal"),
                title = "GitHub password",
                type = SecretType.LOGIN_PASSWORD.name,
                category = "development",
                provider = "github",
                software = "github.com",
                account = "alice",
            ),
            SecretListItem(
                id = "ssh-key",
                title = "Work SSH key",
                type = SecretType.SSH_KEY.name,
                category = "development",
                provider = "ssh",
                software = "openssh",
                account = "git",
            ),
            SecretListItem(
                id = "wechat-login",
                title = "WeChat login",
                type = SecretType.LOGIN_PASSWORD.name,
                category = "communication",
                provider = "wechat",
                software = "wechat",
                account = "alice",
            ),
        )

    @Test
    fun emptyQuerySortsSecretsByTitleIgnoringCase() {
        assertEquals(
            listOf("github-login", "wechat-login", "ssh-key"),
            SecretListFilter.apply(secrets, SecretListQuery()).map { it.id },
        )
    }

    @Test
    fun filtersByTaxonomyFieldsCaseInsensitively() {
        assertEquals(
            listOf("github-login", "ssh-key"),
            SecretListFilter.apply(secrets, SecretListQuery(category = "Development")).map { it.id },
        )
        assertEquals(
            listOf("github-login"),
            SecretListFilter.apply(secrets, SecretListQuery(software = "GITHUB.COM")).map { it.id },
        )
        assertEquals(
            listOf("wechat-login"),
            SecretListFilter.apply(secrets, SecretListQuery(provider = "wechat")).map { it.id },
        )
    }

    @Test
    fun filtersByTypeUsingExactSecretTypeName() {
        assertEquals(
            listOf("ssh-key"),
            SecretListFilter.apply(secrets, SecretListQuery(type = SecretType.SSH_KEY.name)).map { it.id },
        )
    }

    @Test
    fun matchesLoginAndTagWithoutRevealingThePassword() {
        for (term in listOf("ALICE@", "login.example", "personal")) {
            assertEquals("github-login", SecretListFilter.apply(secrets, SecretListQuery(text = term)).single().id)
        }
    }

    @Test
    fun freeTextSearchesIdentityAndTaxonomyFields() {
        assertEquals(
            listOf("wechat-login"),
            SecretListFilter.apply(secrets, SecretListQuery(text = "  chat  ")).map { it.id },
        )
        assertEquals(
            listOf("github-login"),
            SecretListFilter.apply(secrets, SecretListQuery(text = "alice", provider = "github")).map { it.id },
        )
        assertEquals(
            listOf("ssh-key"),
            SecretListFilter.apply(secrets, SecretListQuery(text = "ssh_key")).map { it.id },
        )
    }
}

package top.focess.keystead.client

import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.runBlocking
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrowserBridgeTest {
    @Test
    fun unicodeMasterAndWebsitePasswordsSurviveReopening() {
        val directory = Files.createTempDirectory("keystead-unicode")
        try {
            val file = directory.resolve("vault.kvault")
            val passphrase = "测试-Éclair-🔑-123"
            val password = "混合-Paßword-🔐"
            LocalVaultSession.openOrCreate(file, passphrase.toCharArray()).use { vault ->
                val request = BrowserRequest("saveSignup", "https://example.org", null, "alex", password)
                assertEquals("saved", request.saveSignup(vault))
            }
            LocalVaultSession.openOrCreate(file, passphrase.toCharArray()).use { vault ->
                assertEquals(password, vault.revealPassword(vault.listSecrets().single().id))
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun signupCreatesOneLoginWithoutOverwritingExistingPasswords() {
        val directory = Files.createTempDirectory("keystead-signup")
        try {
            LocalVaultSession.openOrCreate(directory.resolve("vault.kvault"), "master-password".toCharArray()).use { vault ->
                fun save(origin: String, password: String, id: String? = null) =
                    BrowserRequest("saveSignup", origin, id, "alice", password).saveSignup(vault)

                val site = "https://example.org"
                assertEquals("blocked", save("http://example.org", "test"))
                assertEquals("blocked", save(site, ""))
                assertEquals("blocked", save(site, "test", "existing"))
                assertTrue(vault.listSecrets().isEmpty())
                val key = ByteArray(32).also(SecureRandom()::nextBytes)
                BrowserBridge("fixture", "fixture.kvault", restoredKey = key) { _, request ->
                    BrowserReply(request.saveSignup(vault))
                }.use { bridge ->
                    HttpClient.newHttpClient().use { client ->
                        fun post(bytes: ByteArray): ByteArray {
                            val request = HttpRequest.newBuilder(URI("http://127.0.0.1:${bridge.port}/keystead"))
                                .header("Origin", BrowserExtension.origin)
                                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build()
                            return client.send(request, HttpResponse.BodyHandlers.ofByteArray()).body()
                        }
                        val encoded = Base64.getEncoder().encodeToString(key)
                        val payload = encrypt(encoded, "saveSignup", post(byteArrayOf()))
                        val reply = decrypt(encoded, payload, post(payload))
                        assertEquals("saved", reply["status"].asString)
                        assertFalse(reply.has("password"))
                    }
                }
                assertEquals("duplicate", save(site, "replacement"))
                val item = vault.listSecrets().single()
                assertEquals(site, item.url)
                assertEquals("alice", item.username)
                assertEquals("test-only", vault.revealPassword(item.id))
                assertEquals("saved", save("https://other.example.org", "another"))
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun updateDraftKeepsTheLoginIdentityAndRequiresExplicitReplacement() {
        val directory = Files.createTempDirectory("keystead-update")
        try {
            LocalVaultSession.openOrCreate(directory.resolve("vault.kvault"), "master-password".toCharArray()).use { vault ->
                val id = vault.addLogin("Example", "alice", "old-example", "https://example.org/settings")
                val login = vault.listSecrets().single()
                assertTrue(BrowserRequest("update", "https://example.org", id).matches(login))
                assertFalse(BrowserRequest("update", "https://other.example.org", id).matches(login))
                val draft = vault.loginEditSnapshot(id, includePassword = false)
                assertEquals("alice", draft.username)
                assertEquals("https://example.org/settings", draft.url)
                assertEquals("", draft.password)
                assertFalse(SecretFormModel.canSaveLogin(draft.title, draft.username, draft.password))
                assertEquals("old-example", vault.revealPassword(id))
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun browserOffersBiometricsOnlyForAnEnrolledAndSelectedVault() {
        val ready = DeviceUnlockUiModel(DeviceUnlockState.BIOMETRIC_READY, canUnlock = true,
            provider = DeviceProtectionProvider.MAC_TOUCH_ID)
        assertEquals("touchId", ready.browserUnlockMethod(true))
        assertEquals("windowsHello", ready.copy(provider = DeviceProtectionProvider.WINDOWS_HELLO).browserUnlockMethod(true))
        assertEquals("desktop", ready.browserUnlockMethod(false))
        assertEquals("desktop", ready.copy(canUnlock = false).browserUnlockMethod(true))
        for (state in DeviceUnlockState.entries - DeviceUnlockState.BIOMETRIC_READY) {
            assertEquals("desktop", ready.copy(state = state).browserUnlockMethod(true))
        }
    }

    @Test
    fun matchesOnlyLoginsOnTheExactHttpsOrigin() {
        val request = BrowserRequest("list", "https://example.org", null)
        val login = SecretListItem("id", "Example", "LOGIN_PASSWORD", null, null, null, null,
            url = "https://EXAMPLE.org:443/login?from=home")
        assertTrue(request.matches(login))
        assertFalse(request.matches(login.copy(type = "SECURE_NOTE")))
        for (url in listOf(null, "http://example.org", "https://other.example.org", "https://example.org:8443",
                "https://example.org.invalid", "https://user@example.org", "https://example.org@evil.test")) {
            assertFalse(request.matches(login.copy(url = url)))
        }
    }

    @Test
    fun setupPreparesACompleteExtensionAndCanBeRepeated() {
        val directory = Files.createTempDirectory("keystead-extension")
        try {
            val folder = BrowserExtension.prepareFolder(directory)
            assertEquals(directory.resolve("browser-extension"), folder)
            val manifest = folder.resolve("manifest.json")
            val original = Files.readString(manifest)
            Files.writeString(manifest, "outdated")
            assertEquals(folder, BrowserExtension.prepareFolder(directory))
            assertEquals(original, Files.readString(manifest))
            for (name in listOf("popup.html", "popup.css", "popup.js", "bridge.js", "forms.js", "watch.js", "worker.js", "keystead-icon.png")) {
                assertTrue(Files.size(folder.resolve(name)) > 0, name)
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun onlyUpdatesAnOlderManagedExtension() {
        val directory = Files.createTempDirectory("keystead-extension-update")
        try {
            assertFalse(BrowserExtension.updateInstalled(directory))
            assertFalse(Files.exists(directory.resolve("browser-extension")))
            val folder = BrowserExtension.prepareFolder(directory)
            val manifest = folder.resolve("manifest.json")
            val bundled = Files.readString(manifest)
            val old = JsonParser.parseString(bundled).asJsonObject
            old.addProperty("version", "1.0.0")
            Files.writeString(manifest, old.toString())
            Files.writeString(folder.resolve("worker.js"), "older")
            assertTrue(BrowserExtension.updateInstalled(directory))
            assertEquals(bundled, Files.readString(manifest))
            assertFalse(Files.readString(folder.resolve("worker.js")) == "older")
            assertFalse(BrowserExtension.updateInstalled(directory))
            for (version in listOf("1.99.0", "32768.0", "65535.65535.65535.65535", "65536", "01.0", "1..0")) {
                old.addProperty("version", version)
                Files.writeString(manifest, old.toString())
                assertFalse(BrowserExtension.updateInstalled(directory), version)
            }
            old.addProperty("version", 1)
            Files.writeString(manifest, old.toString())
            assertFalse(BrowserExtension.updateInstalled(directory))
            old.addProperty("version", "1.0.0")
            old.addProperty("key", "foreign")
            Files.writeString(manifest, old.toString())
            assertFalse(BrowserExtension.updateInstalled(directory))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun bundledManifestHasTheAllowedExtensionId() {
        val manifest = checkNotNull(javaClass.getResourceAsStream("/browser/manifest.json")).use {
            JsonParser.parseString(it.readAllBytes().decodeToString()).asJsonObject
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(manifest["key"].asString))
        val id = hash.toHexString().take(32).map { 'a' + it.digitToInt(16) }.joinToString("")
        assertEquals("chrome-extension://$id", BrowserExtension.origin)
    }

    @Test
    fun pairingIsSingleUseAndRepliesAreBoundToAuthenticatedRequests() {
        var calls = 0
        BrowserBridge("fixture", "fixture.kvault", onPaired = { _, _, _ -> true }) { _, _ ->
            calls++
            BrowserReply("ok", password = "test-only")
        }.use { bridge ->
            val (port, code) = bridge.pairingCode().split(".")
            val client = HttpClient.newHttpClient()
            fun send(payload: ByteArray, origin: String = BrowserExtension.origin): HttpResponse<ByteArray> {
                val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/keystead"))
                    .header("Origin", origin)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(payload))
                    .build()
                return client.send(request, HttpResponse.BodyHandlers.ofByteArray())
            }
            val epoch = send(byteArrayOf()).body()
            val pair = encrypt(code, "pair", epoch)
            assertEquals(403, send(pair, "https://example.org").statusCode())
            val device = decrypt(code, pair, send(pair).body())["deviceKey"].asString
            assertEquals(403, send(pair).statusCode())
            assertEquals(403, send(encrypt(code, "fill", epoch)).statusCode())
            val fill = encrypt(device, "fill", epoch)
            val reply = send(fill)
            assertEquals(200, reply.statusCode())
            assertFalse(reply.body().decodeToString().contains("test-only"))
            assertEquals("test-only", decrypt(device, fill, reply.body())["password"].asString)
            assertEquals(403, send(fill).statusCode())
            assertEquals(1, calls)
            client.close()
        }
    }

    @Test
    fun restartKeepsGrantsButRejectsOldRequestsAndRevocationSurvivesAnotherRestart() = runBlocking {
        val directory = Files.createTempDirectory("keystead-grants")
        val records = mutableMapOf<UUID, ByteArray>()
        var denied: UUID? = null
        val storage = object : BrowserSecrets {
            override fun add(id: UUID, secret: ByteArray): ByteArray {
                records[id] = secret.copyOf()
                return byteArrayOf()
            }
            override fun read(id: UUID, blob: ByteArray): ByteArray {
                check(id != denied)
                return records.getValue(id).copyOf()
            }
            override fun remove(id: UUID) {
                check(id != denied)
                records.remove(id)
            }
        }
        val store = BrowserGrantStore(directory, storage)
        val client = HttpClient.newHttpClient()
        fun send(port: String, body: ByteArray): HttpResponse<ByteArray> {
            val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/keystead"))
                .header("Origin", BrowserExtension.origin)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build()
            return client.send(request, HttpResponse.BodyHandlers.ofByteArray())
        }
        val handle: suspend (BrowserBridge, BrowserRequest) -> BrowserReply = { bridge, _ ->
            assertEquals("fixture.kvault", bridge.vaultPath)
            assertEquals("fixture", bridge.vault)
            BrowserReply("locked")
        }
        fun authorize(manager: BrowserPairings): Pair<String, String> {
            val (port, code) = manager.start("fixture", "fixture.kvault", { true }, { error("failed") }, handle).split(".")
            val request = encrypt(code, "pair", send(port, byteArrayOf()).body())
            return port to decrypt(code, request, send(port, request).body())["deviceKey"].asString
        }
        try {
            val grants = BrowserPairings(store)
            val (port, key) = authorize(grants)
            val old = encrypt(key, "list", send(port, byteArrayOf()).body())
            val other = authorize(grants)
            val revokedId = grants.devices.values.mapNotNull { it.grant }.single { it.port.toString() == port }.id
            assertEquals(2, store.ids().size)
            BrowserPairings(store).use { restored ->
                // The original listeners still own both ports.
                grants.use { restored.restore(handle) }
                assertEquals(BrowserDeviceState.CONNECTION_UNAVAILABLE, restored.devices.getValue(revokedId).state)
                assertEquals("Chrome", restored.devices.getValue(revokedId).grant?.browser)
                denied = revokedId
                restored.retry(revokedId, handle)
                assertEquals(BrowserDeviceState.STORAGE_UNAVAILABLE, restored.devices.getValue(revokedId).state)
                assertTrue(store.exists(revokedId))
                denied = null
                restored.retry(revokedId, handle)
                assertEquals(BrowserDeviceState.AUTHORIZED, restored.devices.getValue(revokedId).state)
                val epoch = send(port, byteArrayOf()).body()
                assertEquals(403, send(port, encrypt(key, "status", epoch)).statusCode())
                val status = encrypt(key, "status", epoch, toolbar = true)
                val connected = decrypt(key, status, send(port, status).body())
                assertEquals(setOf("status"), connected.keySet())
                assertEquals("connected", connected["status"].asString)
                assertEquals(403, send(port, old).statusCode())
                val fresh = encrypt(key, "list", send(port, byteArrayOf()).body())
                val reply = decrypt(key, fresh, send(port, fresh).body())
                assertEquals("locked", reply["status"].asString)
                assertFalse(reply.has("accounts"))
                denied = revokedId
                assertFailsWith<IllegalStateException> { restored.revoke(revokedId) }
                assertFalse(store.exists(revokedId))
                restored.retry(revokedId, handle)
                assertEquals(BrowserDeviceState.REVOKE_FAILED, restored.devices.getValue(revokedId).state)
                denied = null
                restored.revoke(revokedId)
                restored.retry(revokedId, handle)
                assertFalse(restored.devices.containsKey(revokedId))
                assertFalse(records.containsKey(revokedId))
            }
            BrowserPairings(store).use { restored ->
                restored.restore(handle)
                assertEquals(1, restored.devices.size)
                assertFalse(restored.devices.containsKey(revokedId))
                val epoch = send(other.first, byteArrayOf()).body()
                assertEquals(403, send(other.first, encrypt(key, "list", epoch)).statusCode())
                assertEquals(200, send(other.first, encrypt(other.second, "list", epoch)).statusCode())
                // Even an authenticated page-scoped request must not unpair the browser.
                assertEquals(403, send(other.first, encrypt(other.second, "unpair", epoch)).statusCode())
                assertEquals(1, restored.devices.size)
                val unpair = encrypt(other.second, "unpair", epoch, toolbar = true)
                val receipt = send(other.first, unpair)
                assertEquals(200, receipt.statusCode())
                assertEquals("unpaired", decrypt(other.second, unpair, receipt.body())["status"].asString)
                assertTrue(restored.devices.isEmpty())
                assertTrue(store.ids().isEmpty())
                assertTrue(records.isEmpty())
            }
            BrowserPairings(store).use { restored ->
                restored.restore(handle)
                assertTrue(restored.devices.isEmpty())
            }
        } finally {
            client.close()
            directory.toFile().deleteRecursively()
        }
    }

    private fun encrypt(key: String, action: String, epoch: ByteArray, toolbar: Boolean = false): ByteArray {
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val site = if (toolbar) "" else ""","origin":"https://example.org""""
        val signup = if (action == "saveSignup") ""","username":"alice","password":"test-only"""" else ""
        val body = """{"time":${System.currentTimeMillis()},"action":"$action"$site$signup}"""
        return nonce + cipher(key, nonce, Cipher.ENCRYPT_MODE, "request:${Base64.getEncoder().encodeToString(epoch)}").doFinal(body.toByteArray())
    }

    private fun decrypt(key: String, request: ByteArray, reply: ByteArray): com.google.gson.JsonObject {
        val context = "reply:" + Base64.getEncoder().encodeToString(request.copyOf(12))
        val cipher = cipher(key, reply.copyOf(12), Cipher.DECRYPT_MODE, context)
        return JsonParser.parseString(cipher.doFinal(reply, 12, reply.size - 12).decodeToString()).asJsonObject
    }

    private fun cipher(key: String, nonce: ByteArray, mode: Int, context: String) =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(Base64.getDecoder().decode(key), "AES"), GCMParameterSpec(128, nonce))
            updateAAD(context.toByteArray())
        }
}

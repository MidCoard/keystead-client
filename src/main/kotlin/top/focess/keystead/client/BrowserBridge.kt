package top.focess.keystead.client

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.awt.Desktop
import java.awt.EventQueue
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import top.focess.keystead.model.SecretType

internal object BrowserExtension {
    const val origin = "chrome-extension://glnbkhiagondjiegiindoepgdiomleml"

    @Synchronized
    fun updateInstalled(directory: Path): Boolean {
        val folder = directory.resolve("browser-extension")
        val manifest = folder.resolve("manifest.json")
        if (Files.isSymbolicLink(folder) || !Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS)) return false
        val installed = runCatching { JsonParser.parseString(Files.readString(manifest)).asJsonObject }
            .getOrNull() ?: return false
        val bundled = checkNotNull(javaClass.getResourceAsStream("/browser/manifest.json")).bufferedReader().use {
            JsonParser.parseReader(it).asJsonObject
        }
        if (installed["key"] != bundled["key"]) return false
        val current = version(installed["version"]) ?: return false
        if (current >= checkNotNull(version(bundled["version"]))) return false
        prepareFolder(directory)
        return true
    }

    // Compare all four unsigned 16-bit components, including versions starting at 32768.
    private fun version(value: JsonElement?): ULong? {
        if (value == null || !value.isJsonPrimitive || !value.asJsonPrimitive.isString) return null
        val parts = value.asString.split('.')
        if (parts.size !in 1..4) return null
        var result = 0uL
        for (index in 0..3) {
            val part = parts.getOrElse(index) { "0" }
            val number = part.toUShortOrNull() ?: return null
            if (number.toString() != part) return null
            result = (result shl 16) or number.toULong()
        }
        return result
    }

    @Synchronized
    fun prepareFolder(directory: Path): Path {
        val folder = Files.createDirectories(directory.resolve("browser-extension"))
        // Publish the version last so a failed update is retried on the next launch.
        for (file in listOf("popup.html", "popup.css", "popup.js", "bridge.js", "forms.js",
                "watch.js", "worker.js", "keystead-icon.png", "manifest.json")) {
            val resource = if (file == "keystead-icon.png") "/$file" else "/browser/$file"
            val temp = Files.createTempFile(folder, ".keystead-", ".tmp")
            try {
                checkNotNull(javaClass.getResourceAsStream(resource)).use {
                    Files.copy(it, temp, StandardCopyOption.REPLACE_EXISTING)
                }
                Files.move(temp, folder.resolve(file), StandardCopyOption.REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(temp)
            }
        }
        return folder
    }

    fun showFolder(folder: Path) {
        val desktop = Desktop.getDesktop()
        if (desktop.isSupported(Desktop.Action.BROWSE_FILE_DIR)) {
            desktop.browseFileDirectory(folder.toFile())
        } else {
            desktop.open(folder.toFile())
        }
    }

    fun site(url: String?): String? {
        val uri = url?.let { runCatching { URI(it.trim()) }.getOrNull() } ?: return null
        if (!uri.scheme.equals("https", true) || uri.rawUserInfo != null) return null
        val host = uri.host?.lowercase() ?: return null
        val port = when (uri.port) {
            -1, 443 -> ""
            in 1..65535 -> ":${uri.port}"
            else -> return null
        }
        return "https://$host$port"
    }
}

internal class BrowserRequest(
    val action: String,
    val origin: String,
    val id: String?,
    private val username: String? = null,
    private val password: String? = null,
) {
    fun matches(item: SecretListItem): Boolean =
        item.type == SecretType.LOGIN_PASSWORD.name && BrowserExtension.site(item.url) == origin

    fun saveSignup(vault: LocalVaultSession): String {
        if (action != "saveSignup" || id != null || BrowserExtension.site(origin) != origin ||
            username.isNullOrBlank() || password.isNullOrBlank() || username.length > 320 || password.length > 1024
        ) return "blocked"
        if (vault.listSecrets().any { matches(it) && it.username == username }) return "duplicate"
        vault.addLogin(origin.removePrefix("https://"), username, password, origin)
        return "saved"
    }
}

internal class BrowserAccount(val id: String, val title: String, val username: String)
internal fun DeviceUnlockUiModel.browserUnlockMethod(pairedPathSelected: Boolean): String {
    if (!pairedPathSelected || !canUnlock || state != DeviceUnlockState.BIOMETRIC_READY) return "desktop"
    return when (provider) {
        DeviceProtectionProvider.MAC_TOUCH_ID -> "touchId"
        DeviceProtectionProvider.WINDOWS_HELLO -> "windowsHello"
        DeviceProtectionProvider.UNKNOWN -> "desktop"
    }
}

internal class BrowserReply(
    val status: String,
    val unlockMethod: String? = null,
    val accounts: List<BrowserAccount>? = null,
    val username: String? = null,
    val password: String? = null,
    val deviceKey: String? = null,
    val deviceId: String? = null,
)

/** One localhost listener per browser grant. Each process starts a fresh replay domain. */
internal class BrowserBridge(
    val vault: String,
    val vaultPath: String,
    restoredPort: Int = 0,
    restoredKey: ByteArray? = null,
    val id: UUID = UUID.randomUUID(),
    private val granted: (UUID) -> Boolean = { true },
    private val onUnpair: (suspend (BrowserBridge) -> Unit)? = null,
    private var onPaired: (suspend (BrowserBridge, String, ByteArray) -> Boolean)? = null,
    private val handle: suspend (BrowserBridge, BrowserRequest) -> BrowserReply,
) : AutoCloseable {
    private val ui = Executor(EventQueue::invokeLater).asCoroutineDispatcher()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", restoredPort), 4)
    private val executor = Executors.newSingleThreadExecutor()
    private val random = SecureRandom()
    private val gson = Gson()
    private val created = System.nanoTime()
    private val recent = mutableMapOf<String, Long>()
    private val pairingKey = if (restoredKey == null) randomKey() else null
    @Volatile private var deviceKey: ByteArray? = restoredKey?.copyOf()
    @Volatile private var closed = false
    private var closeAfterReply = false
    private val epoch = randomKey()
    val port: Int get() = server.address.port

    init {
        server.executor = executor
        server.createContext("/keystead") { exchange ->
            try {
                exchange.use {
                    try {
                        respond(it)
                    } catch (_: Exception) {
                        if (it.responseCode == -1) runCatching { it.sendResponseHeaders(403, -1) }
                    }
                }
            } finally {
                // Keep the key alive through the authenticated unpair receipt, then stop listening.
                if (closeAfterReply) close()
            }
        }
        server.start()
    }

    fun pairingCode(): String = "$port.${encode(checkNotNull(pairingKey))}"

    private fun respond(exchange: HttpExchange) {
        require(exchange.requestMethod == "POST" && exchange.requestURI.toString() == "/keystead")
        require(exchange.requestHeaders.getFirst("Host") == "127.0.0.1:${server.address.port}")
        require(exchange.requestHeaders.getFirst("Origin") == BrowserExtension.origin)
        val length = exchange.requestHeaders.getFirst("Content-Length").toInt()
        require(length == 0 || length in 29..8192)
        val request = exchange.requestBody.readNBytes(length)
        require(request.size == length)
        val response = if (length == 0) epoch else process(request)
        exchange.responseHeaders.set("Cache-Control", "no-store")
        exchange.sendResponseHeaders(200, response.size.toLong())
        exchange.responseBody.write(response)
    }

    private fun process(request: ByteArray): ByteArray {
        val key = deviceKey ?: checkNotNull(pairingKey)
        val nonce = request.copyOfRange(0, 12)
        val bytes = cipher(Cipher.DECRYPT_MODE, key, nonce, "request:${encode(epoch)}").doFinal(request, 12, request.size - 12)
        val message = try {
            JsonParser.parseString(bytes.decodeToString()).asJsonObject
        } finally {
            bytes.fill(0)
        }
        val now = System.currentTimeMillis()
        val timestamp = message["time"].asLong
        require(timestamp in (now - 30_000)..(now + 30_000))
        recent.entries.removeIf { it.value < now }
        val requestId = encode(nonce)
        require(recent.size < 512 && recent.putIfAbsent(requestId, timestamp + 30_000) == null)
        val reply = if (deviceKey == null) {
            require(message["action"].asString == "pair" && System.nanoTime() - created < 120_000_000_000L)
            val nextKey = randomKey()
            val client = if (message["browser"]?.asString == "Edge") "Edge" else "Chrome"
            try {
                val authorize = checkNotNull(onPaired)
                check(runBlocking(ui) { authorize(this@BrowserBridge, client, nextKey) })
                onPaired = null
                deviceKey = nextKey
                check(!closed)
                BrowserReply("paired", deviceKey = encode(nextKey), deviceId = id.toString().take(8))
            } finally {
                if (closed || deviceKey !== nextKey) nextKey.fill(0)
            }
        } else {
            require(!closed && granted(id))
            val action = message["action"].asString
            if (action == "status" || action == "unpair") {
                require(!message.has("origin") && !message.has("id"))
                if (action == "status") {
                    BrowserReply("connected")
                } else {
                    val revoke = checkNotNull(onUnpair)
                    closeAfterReply = true
                    runBlocking(ui) { revoke(this@BrowserBridge) }
                    BrowserReply("unpaired")
                }
            } else {
                val origin = message["origin"].asString
                require(BrowserExtension.site(origin) == origin)
                val command = BrowserRequest(
                    action, origin, message["id"]?.asString,
                    message["username"]?.asString, message["password"]?.asString,
                )
                runBlocking(ui) { handle(this@BrowserBridge, command) }.also { check(!closed && granted(id)) }
            }
        }
        val iv = ByteArray(12).also(random::nextBytes)
        val body = gson.toJson(reply).toByteArray()
        return try {
            iv + cipher(Cipher.ENCRYPT_MODE, key, iv, "reply:$requestId").doFinal(body)
        } finally {
            body.fill(0)
            if (key === pairingKey) key.fill(0)
        }
    }

    private fun cipher(mode: Int, key: ByteArray, iv: ByteArray, context: String): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(context.toByteArray())
        }

    private fun randomKey() = ByteArray(32).also(random::nextBytes)
    private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

    override fun close() {
        closed = true
        server.stop(0)
        executor.shutdown()
        pairingKey?.fill(0)
        deviceKey?.fill(0)
    }
}

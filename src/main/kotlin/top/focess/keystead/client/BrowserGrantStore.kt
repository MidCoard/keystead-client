package top.focess.keystead.client

import com.sun.jna.platform.win32.Crypt32Util
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class BrowserGrant(
    val id: UUID,
    val browser: String,
    val vault: String,
    val vaultPath: String,
    val port: Int,
    val created: Long,
)

internal interface BrowserSecrets {
    fun add(id: UUID, secret: ByteArray): ByteArray
    fun read(id: UUID, blob: ByteArray): ByteArray
    fun remove(id: UUID)
}

// On macOS and Linux, the file is an empty authorization marker. On Windows it
// contains only a user-scoped DPAPI blob. Never fall back to a plaintext file.
internal class BrowserGrantStore(
    home: Path,
    private val secrets: BrowserSecrets = PlatformBrowserSecrets(home),
) {
    private val directory = home.resolve("browser-pairings")
    private fun file(id: UUID) = directory.resolve(id.toString())

    fun exists(id: UUID) = Files.isRegularFile(file(id), LinkOption.NOFOLLOW_LINKS)

    fun ids(): List<UUID> {
        if (Files.notExists(directory)) return emptyList()
        return Files.list(directory).use { files ->
            files.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }
                .map { it.fileName.toString() }
                .filter { runCatching { UUID.fromString(it).toString() == it }.getOrDefault(false) }
                .map(UUID::fromString).toList()
        }
    }

    fun save(grant: BrowserGrant, key: ByteArray) {
        require(key.size == 32)
        Files.createDirectories(directory)
        val output = ByteArrayOutputStream()
        DataOutputStream(output).use {
            it.writeUTF(grant.id.toString())
            it.writeUTF(grant.browser)
            it.writeUTF(grant.vault)
            it.writeUTF(grant.vaultPath)
            it.writeInt(grant.port)
            it.writeLong(grant.created)
            it.write(key)
        }
        val encoded = output.toByteArray()
        try {
            require(encoded.size <= 4096)
            val blob = secrets.add(grant.id, encoded)
            try {
                Files.write(file(grant.id), blob, CREATE_NEW)
            } catch (error: Exception) {
                secrets.remove(grant.id)
                throw error
            }
        } finally {
            encoded.fill(0)
        }
    }

    fun <T> read(id: UUID, use: (BrowserGrant, ByteArray) -> T): T {
        val marker = file(id)
        require(exists(id) && Files.size(marker) <= 16384)
        val encoded = secrets.read(id, Files.readAllBytes(marker))
        val key = ByteArray(32)
        try {
            val input = DataInputStream(ByteArrayInputStream(encoded))
            require(input.readUTF() == id.toString())
            val grant = BrowserGrant(id, input.readUTF(), input.readUTF(), input.readUTF(), input.readInt(), input.readLong())
            require(grant.port in 1024..65535 && grant.vault.isNotBlank() && grant.vaultPath.isNotBlank())
            input.readFully(key)
            require(input.read() == -1)
            return use(grant, key)
        } finally {
            encoded.fill(0)
            key.fill(0)
        }
    }

    fun revoke(id: UUID) {
        Files.deleteIfExists(file(id))
        secrets.remove(id)
    }
}

private class PlatformBrowserSecrets(private val home: Path) : BrowserSecrets {
    private val os = System.getProperty("os.name")
    private val windows = os.startsWith("Windows", true)
    private val mac = os.startsWith("Mac", true)

    override fun add(id: UUID, secret: ByteArray): ByteArray {
        if (windows) return Crypt32Util.cryptProtectData(secret)
        val input = if (mac) secret else Base64.getEncoder().encode(secret)
        try {
            execute("add", id, input)
        } finally {
            if (!mac) input.fill(0)
        }
        return byteArrayOf()
    }

    override fun read(id: UUID, blob: ByteArray): ByteArray {
        if (windows) return Crypt32Util.cryptUnprotectData(blob)
        val data = execute("read", id)
        if (mac) return data
        return try { Base64.getMimeDecoder().decode(data) } finally { data.fill(0) }
    }

    override fun remove(id: UUID) {
        if (!windows) execute("remove", id)
    }

    private fun execute(operation: String, id: UUID, input: ByteArray? = null): ByteArray {
        val command = if (mac) {
            listOf(MacTouchIdHelperLocator.resolve(home).toString(), "browser-$operation", id.toString())
        } else {
            val args = when (operation) {
                "add" -> listOf("store", "--label=Keystead browser pairing")
                "read" -> listOf("lookup")
                else -> listOf("clear")
            }
            listOf("/usr/bin/secret-tool") + args + listOf("application", "keystead-browser", "grant", id.toString())
        }
        val process = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            process.outputStream.use { stream -> if (input != null) stream.write(input) }
            // A Keychain access prompt can outlive a normal helper invocation.
            val timeout = if (mac && operation == "read") 120L else 15L
            check(process.waitFor(timeout, TimeUnit.SECONDS) && process.exitValue() == 0) { "Browser credential store unavailable" }
            return process.inputStream.use { it.readNBytes(8192) }
        } finally {
            if (process.isAlive) process.destroyForcibly()
            process.inputStream.close()
        }
    }
}

package top.focess.keystead.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

internal enum class BrowserDeviceState {
    RESTORING, AUTHORIZED, STORAGE_UNAVAILABLE, CONNECTION_UNAVAILABLE, REVOKING, REVOKE_FAILED;

    val canRetry: Boolean get() = this == STORAGE_UNAVAILABLE || this == CONNECTION_UNAVAILABLE
}

internal data class BrowserDevice(val grant: BrowserGrant?, val state: BrowserDeviceState)

/** Owned by the desktop UI thread. Only credential-store IO leaves that thread. */
internal class BrowserPairings(private val store: BrowserGrantStore) : AutoCloseable {
    private val active = mutableStateMapOf<UUID, BrowserBridge>()
    private val entries = mutableStateMapOf<UUID, BrowserDevice>()
    private var closed = false
    val devices: Map<UUID, BrowserDevice> get() = entries.toMap()
    var pending by mutableStateOf<BrowserBridge?>(null)
        private set

    fun authorized(bridge: BrowserBridge) = active[bridge.id] === bridge

    suspend fun restore(handle: suspend (BrowserBridge, BrowserRequest) -> BrowserReply) {
        for (id in withContext(Dispatchers.IO) { store.ids() }) {
            if (closed) return
            if (id !in entries) restoreDevice(id, handle)
        }
    }

    suspend fun retry(id: UUID, handle: suspend (BrowserBridge, BrowserRequest) -> BrowserReply) {
        if (!closed && entries[id]?.state?.canRetry == true) restoreDevice(id, handle)
    }

    private suspend fun restoreDevice(id: UUID, handle: suspend (BrowserBridge, BrowserRequest) -> BrowserReply) {
        val restoring = BrowserDevice(entries[id]?.grant, BrowserDeviceState.RESTORING)
        entries[id] = restoring
        val key = ByteArray(32)
        var unavailable = restoring.copy(state = BrowserDeviceState.STORAGE_UNAVAILABLE)
        try {
            val grant = runInterruptible(Dispatchers.IO) {
                store.read(id) { grant, secret ->
                    secret.copyInto(key)
                    grant
                }
            }
            // Revocation or shutdown may have superseded this read while Keychain was prompting.
            if (entries[id] !== restoring || !store.exists(id)) return
            unavailable = BrowserDevice(grant, BrowserDeviceState.CONNECTION_UNAVAILABLE)
            active[id] = BrowserBridge(
                grant.vault, grant.vaultPath, grant.port, key, id, store::exists,
                onUnpair = ::unpairBrowser, handle = handle,
            )
            entries[id] = BrowserDevice(grant, BrowserDeviceState.AUTHORIZED)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Keep the saved authorization for a manual retry.
        } finally {
            key.fill(0)
            if (entries[id] === restoring) entries[id] = unavailable
        }
    }

    fun start(
        vault: String,
        path: String,
        current: () -> Boolean,
        onFailure: () -> Unit,
        handle: suspend (BrowserBridge, BrowserRequest) -> BrowserReply,
    ): String {
        check(!closed)
        cancelPending()
        val listener = BrowserBridge(vault, path, granted = store::exists, onUnpair = ::unpairBrowser, onPaired = pair@{ bridge, name, key ->
            if (pending !== bridge || !current()) return@pair false
            val grant = BrowserGrant(bridge.id, name, vault, path, bridge.port, System.currentTimeMillis())
            try {
                withContext(Dispatchers.IO) { store.save(grant, key) }
                if (pending !== bridge || !current()) {
                    withContext(Dispatchers.IO) { store.revoke(grant.id) }
                    return@pair false
                }
                entries[grant.id] = BrowserDevice(grant, BrowserDeviceState.AUTHORIZED)
                active[grant.id] = bridge
                pending = null
                true
            } catch (_: Exception) {
                if (pending === bridge) cancelPending()
                onFailure()
                false
            }
        }, handle = handle)
        pending = listener
        return listener.pairingCode()
    }

    fun cancelPending() {
        pending?.close()
        pending = null
    }

    private suspend fun unpairBrowser(bridge: BrowserBridge) {
        check(authorized(bridge))
        active.remove(bridge.id)
        removeGrant(bridge.id)
    }

    suspend fun revoke(id: UUID) {
        if (entries[id]?.state == BrowserDeviceState.REVOKING) return
        active.remove(id)?.close()
        removeGrant(id)
    }

    private suspend fun removeGrant(id: UUID) {
        val device = entries[id] ?: return
        entries[id] = device.copy(state = BrowserDeviceState.REVOKING)
        try {
            withContext(Dispatchers.IO) { store.revoke(id) }
            entries.remove(id)
        } catch (error: Exception) {
            if (!closed) entries[id] = device.copy(state = BrowserDeviceState.REVOKE_FAILED)
            throw error
        }
    }

    override fun close() {
        closed = true
        cancelPending()
        active.values.forEach { it.close() }
        active.clear()
        entries.clear()
    }
}

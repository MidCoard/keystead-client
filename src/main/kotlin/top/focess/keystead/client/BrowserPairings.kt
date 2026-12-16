package top.focess.keystead.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Owned by the desktop UI thread. Only credential-store IO leaves that thread. */
internal class BrowserPairings(private val store: BrowserGrantStore) : AutoCloseable {
    private val active = mutableStateMapOf<UUID, BrowserBridge>()
    val devices = mutableStateMapOf<UUID, BrowserGrant?>()
    var pending by mutableStateOf<BrowserBridge?>(null)
        private set

    fun authorized(bridge: BrowserBridge) = active[bridge.id] === bridge
    fun available(id: UUID) = active.containsKey(id)

    suspend fun restore(handle: suspend (BrowserBridge, BrowserRequest) -> BrowserReply) {
        for (id in withContext(Dispatchers.IO) { store.ids() }) {
            try {
                val (grant, key) = withContext(Dispatchers.IO) {
                    store.read(id) { grant, key -> grant to key.copyOf() }
                }
                try {
                    devices[id] = grant
                    active[id] = BrowserBridge(
                        grant.vault, grant.vaultPath, grant.port, key, id, store::exists,
                        onUnpair = ::unpairBrowser, handle = handle,
                    )
                } finally {
                    key.fill(0)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // A busy port or locked key store must not silently erase an authorization.
                if (!devices.containsKey(id)) devices[id] = null
            }
        }
    }

    fun start(
        vault: String,
        path: String,
        current: () -> Boolean,
        onFailure: () -> Unit,
        handle: suspend (BrowserBridge, BrowserRequest) -> BrowserReply,
    ): String {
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
                devices[grant.id] = grant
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
        active.remove(id)?.close()
        removeGrant(id)
    }

    private suspend fun removeGrant(id: UUID) {
        withContext(Dispatchers.IO) { store.revoke(id) }
        devices.remove(id)
    }

    override fun close() {
        cancelPending()
        active.values.forEach { it.close() }
        active.clear()
    }
}

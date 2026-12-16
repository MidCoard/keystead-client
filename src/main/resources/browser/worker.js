importScripts("forms.js", "bridge.js");

// The short code in the toolbar tooltip matches the desktop revocation list.
async function showDeviceId() {
    const connection = await deviceConnection();
    await chrome.action.setTitle({ title: connection?.deviceId ? "Keystead · " + connection.deviceId : "Keystead" });
}

chrome.runtime.onStartup.addListener(showDeviceId);

// v1.1 registered the same scripts dynamically. The manifest now owns registration.
chrome.runtime.onInstalled.addListener(async () => {
    const old = await chrome.scripting.getRegisteredContentScripts({ ids: ["watch"] });
    if (old.length) await chrome.scripting.unregisterContentScripts({ ids: ["watch"] });
    await chrome.storage.local.remove(["inline", "notify"]);
    await showDeviceId();
});

// Keep the one-time handshake alive if the user dismisses the toolbar during pairing.
async function pair(code) {
    const parts = /^(\d{4,5})\.([A-Za-z0-9+/]{43}=)$/.exec(code);
    if (!parts || Number(parts[1]) > 65535) return { status: "invalid" };
    const [, port, key] = parts;
    const reply = await vaultRequest({ port, key: await importDeviceKey(key) }, undefined, "pair");
    if (reply.status !== "paired" || !reply.deviceKey) return { status: "invalid" };
    await deviceConnection({ port, key: await importDeviceKey(reply.deviceKey), deviceId: reply.deviceId });
    await showDeviceId().catch(() => {});
    return { status: "paired", deviceId: reply.deviceId, connected: true };
}

// Serialize toolbar actions so reopening the popup during a handshake cannot replace a grant.
let pairingQueue = Promise.resolve();
async function toolbarAction(message) {
    const connection = await deviceConnection();
    if (connection) {
        if (message.type !== "unpair" || message.deviceId !== connection.deviceId) {
            let connected = false;
            try {
                connected = (await vaultRequest(connection, undefined, "status")).status === "connected";
            } catch {
                // Keep the local authorization while the desktop or its key store is unavailable.
            }
            return { status: "paired", deviceId: connection.deviceId, connected };
        }
        let revoked = false;
        try {
            revoked = (await vaultRequest(connection, undefined, "unpair")).status === "unpaired";
        } catch {
            // Forget this profile even if the desktop app is offline or already revoked it.
        }
        signups.clear();
        await deviceConnection(null);
        await showDeviceId().catch(() => {});
        return { status: "unpaired", revoked, deviceId: connection.deviceId };
    }
    if (message.type === "pair") {
        try { return await pair(message.pairingCode); }
        catch { return { status: "invalid" }; }
    }
    return { status: "unpaired" };
}

chrome.runtime.onMessage.addListener((message, sender, respond) => {
    if (sender.id === chrome.runtime.id && sender.url === chrome.runtime.getURL("popup.html") &&
        ["pairingStatus", "pair", "unpair"].includes(message.type)) {
        const action = pairingQueue.then(() => toolbarAction(message));
        pairingQueue = action.then(() => {}, () => {});
        action.then(respond, () => respond({ status: "unavailable" }));
        return true;
    }
    if (sender.id !== chrome.runtime.id || !sender.tab || sender.frameId !== 0 ||
        !sender.documentId || !sender.origin?.startsWith("https://") ||
        !sender.url || new URL(sender.url).origin !== sender.origin) return;
    handleMessage(message, sender).then(respond, error => respond({ status: error.message || "offline" }));
    return true;
});

async function handleMessage(message, sender) {
    if (!sender.tab.active || (sender.documentLifecycle && sender.documentLifecycle !== "active")) {
        return { status: "blocked" };
    }
    if (["stageSignup", "pendingSignup", "dismissSignup", "saveSignup"].includes(message.type)) {
        return handleSignup(message, sender);
    }
    if (!["list", "unlock", "fill", "create", "update"].includes(message.type)) return { status: "blocked" };
    if (message.kind === "signup") return { status: "blocked" };
    const site = sender.origin;
    const connection = await deviceConnection();
    if (message.type === "fill") {
        if (typeof message.id !== "string" || typeof message.token !== "string") return { status: "blocked" };
        const target = { tabId: sender.tab.id, documentIds: [sender.documentId] };
        const result = await fillDocument(connection, site, message.id, target, message.kind, message.token);
        if (result.status === "locked") result.unlockLabel = unlockLabel(result.unlockMethod, chrome.i18n.getUILanguage().startsWith("zh"));
        return result;
    }
    if (message.type === "update" && typeof message.id !== "string") return { status: "blocked" };
    const reply = await vaultRequest(connection, site, message.type, message.type === "update" ? message.id : undefined);
    return {
        status: reply.status, accounts: reply.accounts,
        unlockLabel: unlockLabel(reply.unlockMethod, chrome.i18n.getUILanguage().startsWith("zh"))
    };
}

// Only an explicit Save sends a registration to the desktop. Keep the candidate
// in this worker's memory across a same-origin navigation, never in browser storage.
const signups = new Map();
chrome.tabs.onRemoved.addListener(tabId => signups.delete(tabId));

async function handleSignup(message, sender) {
    const tab = sender.tab.id;
    const origin = sender.origin;
    const blocked = { status: "blocked" };
    if (message.type === "stageSignup") {
        const { username, password } = message;
        signups.delete(tab);
        if (typeof username !== "string" || !username.trim() || username.length > 320 ||
            typeof password !== "string" || !password.trim() || password.length > 1024) return blocked;
        const grant = await deviceConnection();
        if (!grant) return blocked;
        const token = crypto.randomUUID();
        const expires = Date.now() + 90000;
        signups.set(tab, { origin, username, password, token, expires, deviceId: grant.deviceId });
        setTimeout(() => {
            if (signups.get(tab)?.token === token) signups.delete(tab);
        }, 90000);
        return { status: "pending", token, expires };
    }

    const item = signups.get(tab);
    if (!item && message.type === "pendingSignup") {
        return { status: await deviceConnection() ? "paired" : "unpaired" };
    }
    if (!item) return blocked;
    if (item.origin !== origin || Date.now() >= item.expires) {
        signups.delete(tab);
        return message.type === "pendingSignup" && await deviceConnection() ? { status: "paired" } : blocked;
    }
    if (message.type === "pendingSignup") {
        return { status: "pending", token: item.token, expires: item.expires };
    }
    if (message.token !== item.token || item.busy) return blocked;
    if (message.type === "dismissSignup") {
        signups.delete(tab);
        return { status: "dismissed" };
    }
    item.busy = true;
    try {
        const grant = await deviceConnection();
        if (!grant || grant.deviceId !== item.deviceId || signups.get(tab) !== item) return blocked;
        const reply = await vaultRequest(grant, origin, "saveSignup", undefined, item);
        if (["saved", "duplicate"].includes(reply.status) && signups.get(tab) === item) signups.delete(tab);
        return { status: reply.status };
    } finally {
        item.busy = false;
    }
}

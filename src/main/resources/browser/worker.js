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
    return { status: "paired", deviceId: reply.deviceId };
}

// Serialize toolbar actions so reopening the popup during a handshake cannot replace a grant.
let pairingQueue = Promise.resolve();
async function toolbarAction(message) {
    const connection = await deviceConnection();
    if (connection) {
        if (message.type !== "unpair" || message.deviceId !== connection.deviceId) {
            return { status: "paired", deviceId: connection.deviceId };
        }
        let revoked = false;
        try {
            revoked = (await vaultRequest(connection, undefined, "unpair")).status === "unpaired";
        } catch {
            // Forget this profile even if the desktop app is offline or already revoked it.
        }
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
    if (message.type === "detect") {
        await notify(message, sender);
        return { status: "ok" };
    }
    if (!["list", "unlock", "fill", "create", "update"].includes(message.type) ||
        !sender.tab.active || (sender.documentLifecycle && sender.documentLifecycle !== "active")) {
        return { status: "blocked" };
    }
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

async function notify(message, sender) {
    const tabId = sender.tab.id;
    if (message.kind !== "signup" || !sender.tab.active) return;
    const key = "notice:" + tabId;
    const last = (await chrome.storage.session.get(key))[key];
    if (last && Date.now() - last < 60000) return;
    await chrome.storage.session.set({ [key]: Date.now() });
    const zh = chrome.i18n.getUILanguage().startsWith("zh");
    await chrome.notifications.create("signup:" + tabId, {
        type: "basic", iconUrl: "keystead-icon.png", title: "Keystead · " + new URL(sender.origin).host,
        message: zh ? "发现注册表单。点击输入框旁的 Keystead 图标创建账号。" :
            "Sign-up form detected. Use Keystead beside the field to create a login."
    });
}


chrome.tabs.onRemoved.addListener(tabId => chrome.storage.session.remove("notice:" + tabId));

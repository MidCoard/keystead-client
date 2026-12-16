const encoder = new TextEncoder();
const decode = value => Uint8Array.from(atob(value), c => c.charCodeAt(0));
const toBase64 = bytes => btoa(String.fromCharCode(...bytes));
// IndexedDB structured-clones CryptoKey without exporting it to JSON or sync storage.
async function deviceConnection(value) {
    const db = await new Promise((resolve, reject) => {
        const open = indexedDB.open("keystead-pairing", 1);
        open.onupgradeneeded = () => open.result.createObjectStore("device");
        open.onerror = () => reject(open.error);
        open.onsuccess = () => resolve(open.result);
    });
    try {
        return await new Promise((resolve, reject) => {
            const tx = db.transaction("device", value === undefined ? "readonly" : "readwrite");
            const store = tx.objectStore("device");
            const request = value === null ? store.delete("grant") :
                value === undefined ? store.get("grant") : store.put(value, "grant");
            tx.oncomplete = () => resolve(request.result);
            tx.onabort = () => reject(tx.error);
        });
    } finally {
        db.close();
    }
}

async function importDeviceKey(encoded) {
    const bytes = decode(encoded);
    try {
        if (bytes.length !== 32) throw new Error("invalid");
        return await crypto.subtle.importKey("raw", bytes, "AES-GCM", false, ["encrypt", "decrypt"]);
    } finally {
        bytes.fill(0);
    }
}

async function vaultRequest(connection, site, action, id, signup) {
    if (!connection) throw new Error("unpaired");
    if (!/^\d{4,5}$/.test(connection.port)) throw new Error("invalid");
    const { key, port } = connection;
    const signal = AbortSignal.timeout(action === "status" ? 2000 : action === "unpair" ? 3500 : 10000);
    async function post(body) {
        const response = await fetch("http://127.0.0.1:" + port + "/keystead", {
            method: "POST", body, redirect: "error", credentials: "omit", cache: "no-store", signal
        });
        if (!response.ok) throw new Error("offline");
        return new Uint8Array(await response.arrayBuffer());
    }
    const epoch = await post(new Uint8Array(0));
    if (epoch.length !== 32) throw new Error("offline");
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const browser = action === "pair" ? (/Edg\//.test(navigator.userAgent) ? "Edge" : "Chrome") : undefined;
    const plaintext = encoder.encode(JSON.stringify({
        action, id, origin: site, browser, time: Date.now(),
        username: signup?.username, password: signup?.password
    }));
    let ciphertext;
    try {
        ciphertext = await crypto.subtle.encrypt({
            name: "AES-GCM", iv, additionalData: encoder.encode("request:" + toBase64(epoch))
        }, key, plaintext);
    } finally {
        plaintext.fill(0);
    }
    const data = await post(new Blob([iv, ciphertext]));
    const result = await crypto.subtle.decrypt({
        name: "AES-GCM", iv: data.slice(0, 12), additionalData: encoder.encode("reply:" + toBase64(iv))
    }, key, data.slice(12));
    const reply = JSON.parse(new TextDecoder().decode(result));
    if (!["ok", "connected", "paired", "unpaired", "created", "editing", "locked", "unlocking", "desktop", "saved", "duplicate"].includes(reply.status)) throw new Error(reply.status);
    return reply;
}

// Return only status to callers. Never post a login or pairing material to the page.
async function fillDocument(connection, site, id, target, kind, token) {
    const reply = await vaultRequest(connection, site, "fill", id);
    if (reply.status !== "ok") return { status: reply.status, unlockMethod: reply.unlockMethod };
    const [injection] = await chrome.scripting.executeScript({
        target, func: inspectForm, args: [site, { username: reply.username, password: reply.password }, kind, { token }]
    }).catch(() => []);
    return { status: injection?.result === "filled" ? "filled" : "blocked" };
}

function unlockLabel(method, zh) {
    if (method === "touchId") return zh ? "使用 Touch ID 解锁" : "Unlock with Touch ID";
    if (method === "windowsHello") return zh ? "使用 Windows Hello 解锁" : "Unlock with Windows Hello";
    return zh ? "在 Keystead 中解锁" : "Unlock in Keystead";
}

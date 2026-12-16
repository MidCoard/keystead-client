const zh = chrome.i18n.getUILanguage().startsWith("zh");
const tr = (en, cn) => zh ? cn : en;
document.documentElement.lang = zh ? "zh" : "en";
const byId = id => document.getElementById(id);
const form = document.querySelector("form");
const code = byId("code");
const submit = byId("pair");
const device = byId("device");
const confirmation = byId("confirm");
const statusLine = byId("status");
const retry = byId("retry");
let deviceId;
code.placeholder = tr("Paste pairing code", "粘贴配对码");
code.setAttribute("aria-label", code.placeholder);
submit.textContent = tr("Pair", "配对");
byId("unpair").textContent = tr("Unpair", "取消配对");
byId("question").textContent = tr("Unpair this browser?", "取消此浏览器的配对？");
byId("cancel").textContent = tr("Cancel", "返回");
byId("remove").textContent = tr("Unpair", "确认取消");
retry.textContent = tr("Retry", "重试");

// Chrome may serve the new popup while the old unpacked worker is still running.
async function needsReload() {
    try {
        const file = await fetch(chrome.runtime.getURL("manifest.json"), { cache: "no-store" });
        return (await file.json()).version !== chrome.runtime.getManifest().version;
    } catch {
        return false;
    }
}

async function request(message) {
    statusLine.textContent = "";
    statusLine.hidden = false;
    retry.hidden = true;
    byId("unpair").disabled = true;
    submit.disabled = code.disabled = byId("remove").disabled = byId("cancel").disabled = true;
    let reply;
    try {
        reply = await chrome.runtime.sendMessage(message);
    } catch {
        // Never log a pairing code or a bridge response.
    }
    confirmation.hidden = true;
    form.hidden = device.hidden = true;
    submit.disabled = code.disabled = byId("remove").disabled = byId("cancel").disabled = false;
    if (message.type === "pairingStatus" &&
        ((reply?.status === "paired" && typeof reply.connected !== "boolean") || await needsReload())) {
        statusLine.textContent = tr(
            "Reload Keystead to finish updating. Your pairing will be kept.",
            "请重新加载 Keystead 以完成更新。已有配对将保留。"
        );
        retry.textContent = tr("Reload extension", "重新加载扩展");
        retry.onclick = () => chrome.runtime.reload();
        retry.hidden = false;
        return;
    }
    if (reply?.status === "paired") {
        deviceId = reply.deviceId;
        byId("unpair").disabled = false;
        byId("paired").classList.toggle("offline", !reply.connected);
        byId("paired").textContent = reply.connected
            ? tr("Paired · Connected", "已配对 · 已连接")
            : tr("Paired · Offline", "已配对 · 未连接");
        if (!reply.connected) {
            statusLine.textContent = tr(
                "Open Keystead and check this device in Settings → Browser autofill. Choose Retry there if available.",
                "请打开 Keystead，在「设置 → 浏览器自动填充」中找到此设备。如有「重试」按钮，请点击它。"
            );
            retry.hidden = false;
        }
        byId("device-id").textContent = deviceId ? tr("Device ID · ", "设备编号 · ") + deviceId : "";
        device.hidden = false;
    } else if (reply?.status === "unpaired" || reply?.status === "invalid") {
        deviceId = undefined;
        form.hidden = false;
        if (reply.status === "invalid") {
            statusLine.textContent = tr("Pairing failed. Copy a new code from Keystead.", "配对失败，请从 Keystead 复制新配对码。");
        } else if (reply.revoked === false) {
            statusLine.textContent = tr(
                "Unpaired here. Check Keystead settings to revoke device " + reply.deviceId + " if still listed.",
                "浏览器已取消配对。若 Keystead 设置中仍有设备 " + reply.deviceId + "，请撤销其授权。"
            );
        }
        code.focus();
    } else {
        statusLine.textContent = tr("Could not read or update pairing.", "无法读取或更新配对状态。");
        retry.hidden = false;
    }
}

byId("unpair").onclick = () => {
    device.hidden = true;
    statusLine.hidden = retry.hidden = true;
    confirmation.hidden = false;
    byId("cancel").focus();
};
byId("cancel").onclick = () => {
    confirmation.hidden = true;
    device.hidden = false;
    statusLine.hidden = false;
    retry.hidden = !byId("paired").classList.contains("offline");
    byId("unpair").focus();
};
byId("remove").onclick = () => request({ type: "unpair", deviceId });
retry.onclick = () => request({ type: "pairingStatus" });
form.onsubmit = event => {
    event.preventDefault();
    if (submit.disabled || form.hidden || !code.value.trim()) return;
    const pairingCode = code.value.trim();
    code.value = "";
    request({ type: "pair", pairingCode });
};
code.oninput = event => {
    statusLine.textContent = "";
    if (event.isTrusted && event.inputType === "insertFromPaste" && code.value.trim()) form.requestSubmit();
};
request({ type: "pairingStatus" });

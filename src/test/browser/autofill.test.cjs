const test = require("node:test");
const assert = require("node:assert/strict");
const vm = require("node:vm");
const fs = require("node:fs");
const path = require("node:path");

const read = file => fs.readFileSync(path.join(__dirname, "../../main/resources/browser", file), "utf8");
const origin = "https://sample.test";
const login = { username: "alex", password: "fixture" };

test("fresh installations have field controls and notifications without toolbar setup", () => {
    const manifest = JSON.parse(read("manifest.json"));
    assert.ok(manifest.permissions.includes("notifications"));
    assert.ok(manifest.host_permissions.includes("https://*/*"));
    assert.ok(manifest.content_scripts.some(script =>
        script.matches.includes("https://*/*") && script.js.join(",") === "forms.js,watch.js" && !script.all_frames));
    assert.ok(manifest.web_accessible_resources.some(entry =>
        entry.resources.includes(manifest.icons["128"]) && entry.matches.includes("https://*/*")));
    assert.doesNotMatch(read("popup.html"), /checkbox|id="accounts"/);
});

function fixture() {
    const form = { action: origin + "/login", elements: [], isConnected: true };
    class Input {
        constructor(type, value) {
            Object.assign(this, { form, type, autocomplete: "", isConnected: true, value });
        }
        get value() { return this.text; }
        set value(value) { this.text = value; }
        getBoundingClientRect() { return { width: 230, height: 40 }; }
        closest() { return null; }
        matches() { return false; }
        dispatchEvent(event) { this.listener?.(event); }
    }
    const user = new Input("email", "other");
    const password = new Input("password", "already typed");
    const fields = [user, password];
    const window = {};
    window.top = window;
    const context = vm.createContext({
        location: new URL(origin), window, HTMLInputElement: Input, Event, URL,
        getComputedStyle: () => ({ visibility: "visible", opacity: "1" }),
        document: { querySelectorAll: () => fields, baseURI: origin }
    });
    vm.runInContext(read("forms.js"), context);
    const select = () => context.inspectForm(origin, null, null, { token: "one" });
    const fill = () => context.inspectForm(origin, login, "login", { token: "one" });
    const change = () => context.inspectForm(origin, login, "change", { token: "one" });
    const choose = anchor => context.inspectForm(origin, null, null, { token: "one", anchor });
    return { form, user, password, select, fill, fields, Input, change, choose, signup: () => context.inspectForm(origin, login, "signup", { token: "one" }) };
}

test("inspection leaves existing entries alone, explicit choice replaces both only once", () => {
    const f = fixture();
    assert.equal(f.select().kind, "login");
    assert.equal(f.user.value, "other");
    assert.equal(f.password.value, "already typed");
    assert.equal(f.fill(), "filled");
    assert.equal(f.user.value, login.username);
    assert.equal(f.password.value, login.password);
    assert.equal(f.fill(), null);
});

test("registration replaces both passwords only on the pinned form", () => {
    const f = fixture();
    const confirm = new f.Input("password", "previous");
    f.fields.push(confirm);
    assert.equal(f.select().kind, "signup");
    assert.equal(f.fill(), null);
    assert.equal(confirm.value, "previous");
    assert.equal(f.select().kind, "signup");
    assert.equal(f.signup(), "filled");
    assert.equal(confirm.value, login.password);
    assert.equal(f.password.value, login.password);
});

test("form changes, cross-site actions and read-only inputs stop password delivery", () => {
    for (const change of [
        f => f.fields.splice(1, 1, new f.Input("password", "replacement")),
        f => f.form.action = "https://other.test",
        f => f.password.readOnly = true,
        f => f.user.listener = () => { f.form.action = "https://other.test"; },
    ]) {
        const f = fixture();
        f.select();
        change(f);
        assert.equal(f.fill(), null);
        assert.equal(f.password.value, "already typed");
        assert.notEqual(f.fields[1].value, login.password);
    }
});

test("worker binds messages to the sender document and never replies with a password", async () => {
    let listener, requested, injection, saved;
    const sender = {
        id: "test", frameId: 0, documentId: "doc", documentLifecycle: "active",
        tab: { id: 12, active: true }, origin, url: origin + "/login"
    };
    const chrome = {
        runtime: { id: sender.id, getURL: name => "chrome-extension://test/" + name, onStartup: { addListener() {} }, onInstalled: { addListener() {} }, onMessage: { addListener(fn) { listener = fn; } } },
        action: { setTitle: async ({ title }) => { chrome.title = title; } },
        tabs: { onRemoved: { addListener() {} } },
        storage: { session: {} },
        scripting: { executeScript: async opts => { injection = opts; return [{ result: "filled" }]; } },
        i18n: { getUILanguage: () => "zh" }
    };
    const context = vm.createContext({ chrome, URL, TextEncoder, atob, crypto: require("node:crypto").webcrypto, importScripts() {} });
    for (const file of ["forms.js", "bridge.js", "worker.js"]) vm.runInContext(read(file), context);
    context.deviceConnection = async value => value === undefined ? saved : saved = value;
    context.vaultRequest = async (_, site, action) => {
        requested = { site, action };
        if (action === "unpair") return { status: "unpaired" };
        if (action === "pair") return { status: "paired", deviceId: "aadabbbb", deviceKey: Buffer.alloc(32, 7).toString("base64") };
        return action === "fill" ? { status: "ok", ...login } : { status: "locked", unlockMethod: "touchId" };
    };
    const call = (message, source = sender) => new Promise(resolve => {
        if (listener(message, source, resolve) !== true) resolve(null);
    });
    assert.equal(await call({ type: "unlock" }, { ...sender, frameId: 1 }), null);
    assert.equal(await call({ type: "unlock" }, { ...sender, origin: "https://other.test" }), null);
    assert.equal((await call({ type: "pair" })).status, "blocked");
    assert.equal(requested, undefined);
    const popup = { id: sender.id, url: chrome.runtime.getURL("popup.html") };
    assert.equal((await call({ type: "pair", pairingCode: "invalid" }, popup)).status, "invalid");
    assert.equal(saved, undefined);
    const paired = await call({ type: "pair", pairingCode: "12345." + Buffer.alloc(32).toString("base64") }, popup);
    assert.equal(paired.status, "paired");
    assert.deepEqual(Object.keys(paired), ["status", "deviceId"]);
    const state = await call({ type: "pairingStatus" }, popup);
    assert.equal(state.status, "paired");
    assert.equal(state.deviceId, "aadabbbb");
    assert.equal((await call({ type: "pairingStatus" })).status, "blocked");
    assert.equal((await call({ type: "unpair", deviceId: "aadabbbb" })).status, "blocked");
    assert.equal((await call({ type: "unpair", deviceId: "different" }, popup)).status, "paired");
    const original = saved;
    await call({ type: "pair", pairingCode: "invalid" }, popup);
    assert.equal(saved, original);
    assert.equal(saved.port, "12345");
    assert.equal(chrome.title, "Keystead · aadabbbb");
    assert.equal(saved.key.extractable, false);
    assert.equal(saved.key.algorithm.name, "AES-GCM");
    await assert.rejects(context.crypto.subtle.exportKey("raw", saved.key));
    const locked = await call({ type: "list" });
    assert.equal(locked.status, "locked");
    assert.match(locked.unlockLabel, /Touch ID/);
    assert.equal(requested.action, "list");
    assert.equal((await call({ type: "update" })).status, "blocked");
    assert.equal((await call({ type: "update", id: "test", origin: "https://other.test" })).status, "locked");
    assert.deepEqual(requested, { site: origin, action: "update" });
    const result = await call({ type: "fill", id: "a", kind: "login", token: "t", origin: "https://other.test" });
    assert.deepEqual(requested, { site: origin, action: "fill" });
    assert.equal(injection.target.tabId, 12);
    assert.equal(injection.target.documentIds[0], "doc");
    assert.equal(injection.args[0], origin);
    assert.deepEqual(Object.keys(result), ["status"]);
    assert.equal(result.status, "filled");
    const forget = () => call({ type: "unpair", deviceId: "aadabbbb" }, popup);
    const unpaired = await forget();
    assert.equal(unpaired.status, "unpaired");
    assert.equal(unpaired.revoked, true);
    assert.deepEqual(requested, { site: undefined, action: "unpair" });
    assert.equal(chrome.title, "Keystead");
    assert.equal(saved, null);
    assert.equal((await call({ type: "pairingStatus" }, popup)).status, "unpaired");
    const pairingCode = "23456." + Buffer.alloc(32, 8).toString("base64");
    await Promise.all([call({ type: "pair", pairingCode }, popup), call({ type: "pairingStatus" }, popup)])
        .then(([, status]) => assert.equal(status.status, "paired"));
    assert.equal(saved.port, "23456");
    context.vaultRequest = async () => { throw new Error("offline"); };
    assert.equal((await forget()).revoked, false);
    assert.equal(saved, null);
});

test("change flow never fills new or confirmation fields and revalidates field roles", () => {
    const f = fixture();
    const fresh = new f.Input("password", "new");
    const repeat = new f.Input("password", "confirm");
    f.password.autocomplete = "current-password";
    fresh.autocomplete = repeat.autocomplete = "new-password";
    f.fields.push(fresh, repeat);
    assert.equal(f.choose(fresh).updating, true);
    assert.equal(f.choose(f.password).updating, false);
    assert.equal(f.change(), "filled");
    assert.equal(f.password.value, login.password);
    assert.equal(fresh.value, "new");
    assert.equal(repeat.value, "confirm");
    f.choose(f.password);
    fresh.autocomplete = "current-password";
    f.password.autocomplete = "new-password";
    assert.equal(f.change(), null);
    assert.equal(fresh.value, "new");
    repeat.autocomplete = "";
    assert.equal(f.select(), null);
});

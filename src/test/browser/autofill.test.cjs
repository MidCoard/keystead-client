const test = require("node:test");
const assert = require("node:assert/strict");
const vm = require("node:vm");
const fs = require("node:fs");
const path = require("node:path");

const read = file => fs.readFileSync(path.join(__dirname, "../../main/resources/browser", file), "utf8");
const origin = "https://sample.test";
const login = { username: "alex", password: "fixture" };

test("fresh installations have field controls without sign-up notifications", () => {
    const manifest = JSON.parse(read("manifest.json"));
    assert.ok(!manifest.permissions.includes("notifications"));
    assert.doesNotMatch(read("worker.js"), /chrome\.notifications/);
    assert.ok(manifest.host_permissions.includes("https://*/*"));
    assert.ok(manifest.content_scripts.some(script =>
        script.matches.includes("https://*/*") && script.js.join(",") === "forms.js,watch.js" && !script.all_frames));
    assert.ok(manifest.web_accessible_resources.some(entry =>
        entry.resources.includes(manifest.icons["128"]) && entry.matches.includes("https://*/*")));
    assert.doesNotMatch(read("popup.html"), /checkbox|id="accounts"/);
    new vm.Script(read("watch.js"));
});

test("the popup offers a reload for outdated files or a legacy worker, and a retry for an offline app", async () => {
    for (const [version, connected, reload] of [
        ["1.6.0", true, true], ["1.6.2", undefined, true], ["1.6.2", false, false]
    ]) {
        const elements = new Map();
        const element = id => {
            if (!elements.has(id)) elements.set(id, { setAttribute() {}, classList: { toggle() {} } });
            return elements.get(id);
        };
        let reloaded = false;
        const requests = [];
        const runtime = {
            getURL: name => name, getManifest: () => ({ version }), reload() { reloaded = true; },
            async sendMessage(message) {
                requests.push(message.type);
                return { status: "paired", deviceId: "test", connected };
            }
        };
        const context = vm.createContext({
            chrome: { runtime, i18n: { getUILanguage: () => "en" } },
            fetch: async () => ({ json: async () => ({ version: "1.6.2" }) }),
            document: { documentElement: {}, getElementById: element, querySelector: element }
        });
        await vm.runInContext(read("popup.js"), context);
        assert.equal(element("form").hidden, true);
        assert.equal(element("retry").hidden, false);
        assert.equal(element("retry").textContent, reload ? "Reload extension" : "Retry");
        await element("retry").onclick();
        assert.equal(reloaded, reload);
        assert.deepEqual(requests, reload ? ["pairingStatus"] : ["pairingStatus", "pairingStatus"]);
    }
});

function fixture() {
    class Form {
        querySelector() { return null; }
    }
    const form = Object.assign(new Form(), { action: origin + "/login", elements: [], isConnected: true });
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
        location: new URL(origin), window, HTMLInputElement: Input, HTMLFormElement: Form, Event, URL,
        navigator: { userActivation: { isActive: true } },
        getComputedStyle: () => ({ visibility: "visible", opacity: "1" }),
        document: { querySelectorAll: () => fields, baseURI: origin }
    });
    vm.runInContext(read("forms.js"), context);
    const select = () => context.inspectForm(origin, null, null, { token: "one" });
    const fill = () => context.inspectForm(origin, login, "login", { token: "one" });
    const change = () => context.inspectForm(origin, login, "change", { token: "one" });
    const choose = anchor => context.inspectForm(origin, null, null, { token: "one", anchor });
    const button = (text, type = "submit") => {
        const control = { type, tagName: "BUTTON", textContent: text, hasAttribute: () => false,
            getClientRects: () => [{}], closest: () => null, getAttribute: () => null };
        form.elements.push(control);
        return control;
    };
    const generatedFields = new WeakSet();
    const insert = value => context.insertSignupPassword("one", value, generatedFields);
    const registration = (trusted = true, edited = true) => {
        form.elements = [...fields, ...form.elements.filter(node => node.tagName === "BUTTON")];
        for (const field of fields) field.hasAttribute = () => false;
        return context.submittedSignup({ target: form, isTrusted: trusted }, edited ? new Set([password]) : generatedFields);
    };
    return { form, user, password, select, fill, fields, Input, change, choose, button, registration, insert,
        signup: () => context.inspectForm(origin, login, "signup", { token: "one" }) };
}

test("generator respects every enabled group, a symbol subset and ambiguous exclusions", () => {
    const context = vm.createContext({ crypto: require("node:crypto").webcrypto });
    vm.runInContext(read("forms.js"), context);
    const generate = options => context.generateSignupPassword({
        length: 24, upper: true, lower: true, digits: true, symbols: "!@", avoidAmbiguous: true, ...options
    });
    for (const length of [8, 24, 64]) {
        const password = generate({ length });
        assert.equal(password.length, length);
        assert.match(password, /^[A-Za-z2-9!@]+$/);
        for (const chars of [/[A-Z]/, /[a-z]/, /[2-9]/, /[!@]/]) assert.match(password, chars);
        assert.doesNotMatch(password, /[0O1Il]/);
    }
    assert.match(generate({ upper: false, lower: false, symbols: null }), /^[2-9]{24}$/);
    for (const length of [7, 10.5, 65]) assert.equal(generate({ length }), null);
    for (const symbols of ["", "abc", "密码", " "]) assert.equal(generate({ symbols }), null);
    for (const symbols of [null, "!!!"]) {
        assert.equal(generate({ upper: false, lower: false, digits: false, symbols }), null);
    }
});

test("generated password fills only the pinned registration fields and qualifies for a save offer", () => {
    const f = fixture();
    f.button("Sign up");
    const confirmation = new f.Input("password", "");
    f.fields.push(confirmation);
    f.choose(confirmation);
    assert.equal(f.registration(true, false), null);
    const password = "Example-only!234";
    assert.equal(f.insert(password), true);
    assert.equal(f.user.value, "other");
    assert.equal(f.password.value, password);
    assert.equal(confirmation.value, password);
    assert.equal(f.insert("Replacement!2345"), false);
    assert.equal(f.registration(false, false), null);
    assert.equal(f.registration(true, false).password, password);
    confirmation.value = "mismatch";
    assert.equal(f.registration(true, false), null);
});

test("generation rejects login, reset, changed controls, incompatible limits or cross-site actions", () => {
    for (const mutate of [
        (f, button) => { button.textContent = "Log in"; },
        f => { f.form.action = origin + "/reset"; },
        f => { f.form.action = "https://other.test/register"; },
        f => { f.password.autocomplete = "current-password"; },
        f => { f.password.maxLength = 8; },
        f => { f.password.minLength = 24; },
        f => { f.password.readOnly = true; },
        f => { f.fields[1] = new f.Input("password", ""); }
    ]) {
        const f = fixture();
        const button = f.button("Sign up");
        f.choose(f.password);
        mutate(f, button);
        assert.equal(f.insert("Example-only!234"), false);
        assert.equal(f.password.value, "already typed");
    }
    const f = fixture();
    f.button("Sign up");
    const confirmation = new f.Input("password", "");
    f.fields.push(confirmation);
    f.choose(f.password);
    f.password.listener = () => { f.form.action = "https://other.test/"; };
    assert.equal(f.insert("Example-only!234"), false);
    assert.equal(confirmation.value, "");
});

test("one password with Sign up is a registration, even on a reused login form", () => {
    const f = fixture();
    f.button("Continue with Google", "button");
    f.button("Continue with Apple", "button");
    f.button("Log in", "button");
    const action = f.button("Sign up");
    assert.equal(f.choose(f.user).kind, "signup");
    assert.equal(f.choose(f.password).kind, "signup");
    assert.equal(f.signup(), null);
    assert.equal(f.password.value, "already typed");
    assert.equal(f.registration().username, f.user.value);
    action.textContent = "Log in";
    assert.equal(f.select().kind, "login");
    assert.equal(f.registration(), null);
    action.textContent = "注册";
    assert.equal(f.fill(), null);
    assert.equal(f.password.value, "already typed");
});

test("secondary links, hidden actions and registration URLs do not override a login button", () => {
    const f = fixture();
    f.form.action = origin + "/signup";
    f.button("Register", "button");
    f.button("Sign up").getClientRects = () => [];
    f.button("登录");
    assert.equal(f.select().kind, "login");
    assert.equal(f.registration(), null);
    assert.equal(f.fill(), "filled");
});

test("a switch to sign-up during username entry stops the password fill", () => {
    const f = fixture();
    const action = f.button("Log in");
    assert.equal(f.select().kind, "login");
    f.user.listener = () => { action.textContent = "Sign up with email"; };
    assert.equal(f.fill(), null);
    assert.equal(f.password.value, "already typed");
});

test("only an edited, trusted same-site registration with matching passwords can be offered", () => {
    const f = fixture();
    assert.equal(f.registration(), null);
    f.form.action = origin + "/register";
    f.password.autocomplete = "new-password";
    assert.equal(f.registration(false), null);
    assert.equal(f.registration(true, false), null);
    assert.equal(f.registration().username, f.user.value);
    const confirm = new f.Input("password", "mismatch");
    f.fields.push(confirm);
    assert.equal(f.registration(), null);
    confirm.value = f.password.value;
    assert.equal(f.registration().password, f.password.value);
    f.password.autocomplete = "current-password";
    assert.equal(f.registration(), null);
    f.password.autocomplete = "new-password";
    f.form.action = "https://other.test/signup";
    assert.equal(f.registration(), null);
    f.form.action = origin + "/reset";
    assert.equal(f.registration(), null);
});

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
    const context = vm.createContext({
        chrome, URL, TextEncoder, atob, crypto: require("node:crypto").webcrypto, importScripts() {},
        setTimeout: (fn, ms) => setTimeout(fn, ms).unref()
    });
    for (const file of ["forms.js", "bridge.js", "worker.js"]) vm.runInContext(read(file), context);
    context.deviceConnection = async value => value === undefined ? saved : saved = value;
    context.vaultRequest = async (_, site, action) => {
        requested = { site, action };
        if (action === "status") return { status: "connected" };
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
    assert.deepEqual(Object.keys(paired), ["status", "deviceId", "connected"]);
    assert.equal(paired.connected, true);
    const state = await call({ type: "pairingStatus" }, popup);
    assert.equal(state.status, "paired");
    assert.equal(state.deviceId, "aadabbbb");
    assert.equal(state.connected, true);
    assert.deepEqual(requested, { site: undefined, action: "status" });
    const online = context.vaultRequest;
    const grant = saved;
    context.vaultRequest = async () => { throw new Error("offline"); };
    const offline = await call({ type: "pairingStatus" }, popup);
    assert.equal(offline.connected, false);
    assert.equal(offline.status, "paired");
    assert.equal(offline.deviceId, state.deviceId);
    assert.equal(grant, saved);
    context.vaultRequest = online;
    assert.equal((await call({ type: "pairingStatus" }, popup)).connected, true);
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
    for (const type of ["list", "update", "fill"]) {
        assert.equal((await call({ type, id: "a", kind: "signup", token: "t" })).status, "blocked");
    }
    assert.equal(injection, undefined);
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

    const stage = () => call({ type: "stageSignup", ...login });
    const redirect = { ...sender, documentId: "after", url: origin + "/welcome" };
    const offer = await stage();
    assert.equal(offer.status, "pending");
    assert.equal(JSON.stringify(offer).includes(login.password), false);
    assert.equal((await call({ type: "pendingSignup" }, redirect)).token, offer.token);
    const submit = { type: "saveSignup", token: offer.token, origin: "https://other.test" };
    assert.equal((await call(submit, { ...sender, tab: { id: 77, active: true } })).status, "blocked");
    assert.equal((await call({ ...submit, token: "wrong" })).status, "blocked");
    assert.equal(requested.action, "fill");
    assert.equal((await call(submit, redirect)).status, "locked");
    const originalRequest = context.vaultRequest;
    let writes = 0;
    context.vaultRequest = async (_, site, action, id, item) => {
        assert.equal(site, origin);
        assert.equal(action, "saveSignup");
        assert.equal(item.username, login.username);
        assert.equal(item.password, login.password);
        writes++;
        return { status: "saved" };
    };
    const replies = await Promise.all([call(submit, redirect), call(submit, redirect)]);
    assert.deepEqual(replies.map(reply => reply.status).sort(), ["blocked", "saved"]);
    assert.equal((await call(submit, redirect)).status, "blocked");
    const dismissed = await stage();
    await call({ type: "dismissSignup", token: dismissed.token });
    assert.equal((await call({ ...submit, token: dismissed.token })).status, "blocked");
    const other = await stage();
    const foreign = { ...redirect, origin: "https://other.test", url: "https://other.test/" };
    assert.equal((await call({ ...submit, token: other.token }, foreign)).status, "blocked");
    assert.equal(writes, 1);
    context.vaultRequest = originalRequest;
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

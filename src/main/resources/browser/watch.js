(() => {
    if (window !== window.top || location.protocol !== "https:" || globalThis.__keysteadWatching) return;
    globalThis.__keysteadWatching = true;
    const zh = chrome.i18n.getUILanguage().startsWith("zh");
    const tr = (en, cn) => zh ? cn : en;
    const make = (name, text = "") => {
        const node = document.createElement(name);
        node.textContent = text;
        return node;
    };
    const host = make("div");
    const shadow = host.attachShadow({ mode: "closed" });
    const style = make("style", `
        :host { all:initial!important; position:fixed!important; display:block!important; z-index:2147483647!important;
            width:0!important; height:0!important; top:0!important; left:0!important; }
        * { box-sizing:border-box; font:14px/1.45 system-ui,sans-serif; }
        [hidden] { display:none!important }
        button { cursor:pointer; color:inherit; background:transparent; border:none; text-align:left;
            padding:9px 10px; width:100%; border-radius:8px; font-weight:600; overflow-wrap:anywhere; }
        button:focus-visible { outline:2px solid #5685ff; }
        #key { position:fixed; display:grid; place-items:center; width:30px; height:30px; padding:0;
            transition:transform .12s; }
        #key:hover, #key[aria-expanded=true] { transform:scale(1.08); }
        #key img { width:34px; height:34px; margin:-2px; display:block; pointer-events:none;
            filter:drop-shadow(0 1px 2px #10182030); }
        section { position:fixed; overflow:auto; background:#fff; color:#17202a; padding:10px;
            border:1px solid #d7dde5; border-radius:13px; box-shadow:0 8px 28px #10182030; }
        header { display:flex; align-items:center; gap:6px; padding:0 0 6px 3px; }
        header img { width:25px; height:25px; }
        header span { overflow-wrap:anywhere; font-size:13px; font-weight:600; }
        header button { width:auto; margin-left:auto; padding:2px 8px; font-size:18px; }
        small,p { display:block; font-size:12px; font-weight:400; overflow-wrap:anywhere; color:#526175; }
        p { margin:3px 9px 7px; }
        section button:hover,section button:focus-visible { background:#edf1ff; }
        .action { color:#354fcc; margin-top:5px; font-size:13px; }
        .unlock, .unlock:hover, .unlock:focus-visible { background:#354fcc; color:white; text-align:center; }
        .unlock:hover { background:#283fb0; }
        .login { border:1px solid #52617540; margin:2px 0; }
        .login { display:flex; align-items:center; gap:10px; }
        .login span { flex:1; min-width:0; }
        .login b { display:grid; place-items:center; width:30px; height:30px; border-radius:9px;
            color:#344bc0; background:#e3e8ff; font-weight:700; }
        .login:focus-visible { outline-offset:-2px; }
        #prompt { position:fixed; width:auto; font-size:12px; padding:5px 10px; color:white;
            background:#344bc0; border-radius:9px; box-shadow:0 2px 10px #10182020; }
        p:empty { display:none; }
        @media (prefers-color-scheme:dark) {
            section { background:#161e27; color:#e6eaef; border-color:#39495c; }
            small,p { color:#b7c4d2; }
            .action { color:#aec0ff; }
            section button:hover,section button:focus-visible { background:#283751; }
        }
    `);
    const key = make("button");
    key.id = "key";
    const logo = make("img");
    logo.src = chrome.runtime.getURL("keystead-icon.png");
    logo.alt = "";
    logo.draggable = false;
    key.append(logo);
    key.title = tr("Fill with Keystead", "使用 Keystead 填充");
    key.setAttribute("aria-label", key.title);
    key.setAttribute("aria-expanded", "false");
    const panel = make("section");
    panel.hidden = true;
    panel.setAttribute("role", "dialog");
    panel.setAttribute("aria-label", "Keystead");
    const header = make("header");
    const close = make("button", "×");
    close.setAttribute("aria-label", tr("Close", "关闭"));
    header.append(logo.cloneNode(), make("span", location.host), close);
    const status = make("p");
    status.setAttribute("role", "status");
    const actions = make("div");
    panel.append(header, status, actions);
    const prompt = make("button", tr("Update password…", "更新密码…"));
    prompt.id = "prompt";
    prompt.hidden = true;
    shadow.append(style, key, panel, prompt);
    let anchor, selection, previous, timer, expiry, frame;
    const editedPasswords = new WeakSet();
    document.addEventListener("input", event => {
        if (event.isTrusted && event.target instanceof HTMLInputElement && event.target.type === "password") {
            editedPasswords.add(event.target);
        }
    }, true);
    const errors = {
        offline: tr("Open Keystead. If access was revoked, pair again.", "请打开 Keystead。若授权已撤销，请重新配对。"),
        wrongVault: tr("Open the paired vault in Keystead.", "请在 Keystead 打开配对时的保险库。"),
        unpaired: tr("Pair Keystead from the toolbar first.", "请先在工具栏的 Keystead 扩展中配对。"),
        busy: tr("Keystead is busy. Try again shortly.", "Keystead 正忙，请稍后重试。"),
        draft: tr("Finish the draft in Keystead first.", "请先在 Keystead 中完成当前草稿。"),
        blocked: tr("Form changed. Select the field again.", "表单已变化，请重新选择输入框。"),
        missing: tr("Login changed. Open the list again.", "账号已更新，请重新打开列表。"),
        desktop: tr("Unlock in Keystead, then return here.", "请在 Keystead 中解锁后返回。")
    };
    function dismiss() {
        clearTimeout(expiry);
        if (selection && globalThis.__keysteadSelection?.token === selection.token) delete globalThis.__keysteadSelection;
        selection = null;
        actions.replaceChildren();
        panel.hidden = true;
        key.setAttribute("aria-expanded", "false");
    }
    function place() {
        if (!anchor || !anchor.isConnected) return;
        const box = anchor.getBoundingClientRect();
        if (box.bottom < 0 || box.top > innerHeight || box.left >= innerWidth || box.right <= 0) {
            prompt.hidden = true;
            key.hidden = true;
            dismiss();
            return;
        }
        key.hidden = false;
        const offset = box.right + 38 < innerWidth ? box.right + 5 : box.right - 36;
        key.style.left = Math.max(0, offset) + "px";
        key.style.top = Math.max(0, box.top + (box.height - 30) / 2) + "px";
        prompt.hidden = !panel.hidden || !anchor.autocomplete.includes("new-password") ||
            document.activeElement !== anchor || previous !== "change" ||
            box.right + 195 > innerWidth;
        if (!prompt.hidden) {
            prompt.style.left = (box.right + 42) + "px";
            prompt.style.top = key.style.top;
        }
        if (panel.hidden) return;
        const width = Math.min(306, innerWidth - 16);
        panel.style.width = width + "px";
        const right = box.right + 44, left = box.left - width - 12;
        if (right + width + 8 <= innerWidth || left >= 8) {
            panel.style.left = (right + width + 8 <= innerWidth ? right : left) + "px";
            panel.style.maxHeight = Math.min(340, innerHeight - 16) + "px";
            panel.style.top = Math.max(8, Math.min(box.top - 6, innerHeight - panel.offsetHeight - 8)) + "px";
            return;
        }
        panel.style.left = Math.max(8, Math.min(box.right - width, innerWidth - width - 8)) + "px";
        const above = box.top - 14, below = innerHeight - box.bottom - 14;
        const flip = below < 270 && above > below;
        panel.style.maxHeight = Math.min(340, Math.max(90, flip ? above : below)) + "px";
        panel.style.top = (flip ? Math.max(6, box.top - panel.offsetHeight - 6) : box.bottom + 6) + "px";
    }
    function queuePlace() {
        if (!anchor || frame) return;
        frame = requestAnimationFrame(() => { frame = null; place(); });
    }
    function choice(label, type, account) {
        const button = make("button", label);
        if (account) {
            const details = make("span", label);
            if (account.username) details.append(make("small", account.username));
            button.replaceChildren(make("b", Array.from(label.trim())[0]?.toUpperCase() || "•"), details);
        }
        button.className = account ? "login" : type === "unlock" ? "unlock" : "action";
        button.onclick = event => {
            if (type === "toggle" && event.isTrusted && document.hasFocus() && selection) {
                selection.updating = !selection.updating;
                showAccounts(selection, selection.accounts);
                return;
            }
            if (event.isTrusted && document.hasFocus() && selection) run(selection, type, account?.id);
        };
        actions.append(button);
    }
    function showAccounts(item, accounts) {
        actions.replaceChildren();
        item.accounts = accounts;
        const hint = globalThis.__keysteadSelection?.username?.value.trim().toLowerCase();
        const rank = a => hint && a.username.toLowerCase() === hint ? 0 : 1;
        const sorted = [...accounts].sort((a,b) => rank(a) - rank(b) || a.title.localeCompare(b.title));
        status.textContent = !accounts.length ? tr("No saved logins here.", "此网站暂无已保存的账号。") :
            item.updating ? tr("Choose a login to edit in Keystead.", "选择要在 Keystead 中更新的账号。") :
            item.kind === "change" ? tr("Fill current password", "填充当前密码") : "";
        for (const account of sorted) choice(account.title, item.updating ? "update" : "fill", account);
        if (accounts.length && (item.kind !== "login" || item.updating || item.edited)) {
            choice(item.updating ? tr("Back to autofill", "返回填充") : tr("Update saved password…", "更新已保存的密码…"), "toggle");
        }
        choice(tr("+ New login", "＋ 新建登录账号"), "create");
        place();
        if (item.keyboard) actions.querySelector("button")?.focus();
    }
    async function run(item, type, id) {
        if (item !== selection || item.busy) return;
        clearTimeout(expiry);
        item.busy = true;
        actions.replaceChildren();
        status.textContent = tr("Checking Keystead…", "正在查询 Keystead…");
        place();
        try {
            for (let n = 0; n < 90 && item === selection; n++) {
                const reply = await chrome.runtime.sendMessage({ type, id, token: item.token, kind: item.kind });
                if (item !== selection) return;
                if (!reply) throw new Error("offline");
                if (reply.status === "unlocking") {
                    status.textContent = tr("Complete verification on your device…", "请完成系统身份验证…");
                    type = "list";
                    await new Promise(resolve => setTimeout(resolve, 700));
                    continue;
                }
                status.textContent = "";
                if (reply.status === "locked") {
                    choice(reply.unlockLabel || tr("Unlock", "解锁"), "unlock");
                    if (item.keyboard) actions.querySelector("button")?.focus();
                } else if (reply.status === "ok") {
                    showAccounts(item, reply.accounts);
                } else if (["filled", "created", "editing"].includes(reply.status)) {
                    dismiss();
                    return;
                } else {
                    status.textContent = errors[reply.status] || errors.offline;
                }
                return;
            }
            if (item === selection) dismiss();
        } catch {
            if (item === selection) status.textContent = errors.offline;
        } finally {
            item.busy = false;
            if (item === selection) {
                place();
                expiry = setTimeout(dismiss, 25000);
            }
        }
    }
    function openChooser(event, updating = false, keyboard = false) {
        if (!event.isTrusted || !document.hasFocus()) return;
        if (selection) return dismiss();
        const token = crypto.randomUUID();
        const info = inspectForm(location.origin, null, null, { anchor, token });
        if (!info) return update();
        const edited = globalThis.__keysteadSelection.passwords.some(input => editedPasswords.has(input));
        selection = { token, ...info, updating: updating || info.updating, keyboard, edited };
        key.setAttribute("aria-expanded", "true");
        panel.hidden = false;
        run(selection, "list");
    };
    key.onclick = event => openChooser(event);
    prompt.onclick = event => openChooser(event, true);
    close.onclick = dismiss;
    shadow.addEventListener("keydown", event => {
        if (!selection || !["ArrowDown", "ArrowUp"].includes(event.key)) return;
        const buttons = [...actions.querySelectorAll("button")];
        if (!buttons.length) return;
        event.preventDefault();
        const i = buttons.indexOf(shadow.activeElement);
        buttons[(i + (event.key === "ArrowDown" ? 1 : -1) + buttons.length) % buttons.length].focus();
    });
    document.addEventListener("pointerdown", event => {
        if (selection && event.target !== host) dismiss();
    }, true);
    document.addEventListener("keydown", event => {
        if (event.altKey && event.key === "ArrowDown" && event.target === anchor && !selection && event.isTrusted) {
            event.preventDefault();
            openChooser(event, false, true);
        }
        if (event.key === "Escape" && selection) {
            dismiss();
            anchor?.focus({ preventScroll: true });
        }
    }, true);
    document.addEventListener("visibilitychange", () => { if (document.hidden) dismiss(); });
    window.addEventListener("blur", () => { if (!selection?.busy) dismiss(); });
    window.addEventListener("pagehide", dismiss);
    window.addEventListener("scroll", queuePlace, true);
    window.addEventListener("resize", queuePlace);
    const resize = new ResizeObserver(queuePlace);
    function update() {
        if (!chrome.runtime?.id) { observer.disconnect(); dismiss(); host.remove(); return; }
        const focused = document.activeElement instanceof HTMLInputElement ? document.activeElement : null;
        const info = inspectForm(location.origin, null, null, { anchor: focused || (selection && anchor), local: true })
            || inspectForm(location.origin, null, null, { local: true });
        if (info?.kind !== previous) {
            previous = info?.kind;
            if (previous === "signup") chrome.runtime.sendMessage({ type: "detect", kind: previous }).catch(() => {});
        }
        const next = info ? (focused && (focused === info.username || info.passwords.includes(focused))
            ? focused : selection ? anchor : info.passwords[0]) : null;
        if (anchor !== next || !next?.isConnected) {
            dismiss();
            resize.disconnect();
            anchor = next;
            if (anchor?.isConnected) resize.observe(anchor);
        }
        if (!anchor?.isConnected) { host.remove(); return; }
        if (!host.isConnected) document.documentElement.append(host);
        place();
    }
    const observer = new MutationObserver(() => {
        if (!timer) timer = setTimeout(() => { timer = null; update(); }, 200);
    });
    observer.observe(document.documentElement, { childList: true, subtree: true, attributes: true,
        attributeFilter: ["type", "hidden", "autocomplete", "style", "class", "disabled", "readonly", "action"] });
    document.addEventListener("focusin", event => {
        if (event.target !== host && (selection || event.target instanceof HTMLInputElement)) {
            if (selection) dismiss();
            update();
        }
    }, true);
    update();
})();

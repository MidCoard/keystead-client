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
        #key { position:fixed; display:grid; place-items:center; padding:0;
            transition:transform .12s; }
        #key:hover, #key[aria-expanded=true] { transform:scale(1.08); }
        #key img { width:100%; height:100%; display:block; pointer-events:none;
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
        .generator { display:grid; gap:11px; padding:3px 4px 4px; color-scheme:light dark; }
        .generator input { accent-color:#5268dc; margin:0; }
        .generator label { display:flex; align-items:center; gap:7px; font-size:13px; cursor:pointer; }
        .generator input[type=checkbox] { width:15px; height:15px; }
        .generator .groups { display:grid; grid-template-columns:1fr 1fr; gap:9px; }
        .generator .length { display:flex; align-items:center; gap:10px; }
        .generator input[type=range] { flex:1; min-width:0; cursor:pointer; }
        .generator input[type=number], .generator input[type=text] {
            background:transparent; color:inherit; border:1px solid #8392a770; border-radius:6px; padding:3px 6px; }
        .generator input[type=number] { width:53px; font-weight:600; }
        .generator .symbols { display:grid; grid-template-columns:auto 1fr; }
        .generator input[type=text] { width:100%; min-width:0; font:13px monospace; }
        .generator .preview { display:flex; align-items:center; background:#7084b014; border-radius:8px; padding:6px; }
        .generator code { flex:1; min-width:0; padding:3px; font:14px/1.45 monospace; overflow-wrap:anywhere; user-select:none; }
        .generator .action { width:auto; font-size:12px; padding:6px; margin:0; }
        .generator .unlock:disabled { opacity:.5; cursor:default; }
        .generator p { margin:0; }
        #prompt { position:fixed; width:auto; font-size:12px; padding:5px 10px; color:white;
            background:#344bc0; border-radius:9px; box-shadow:0 2px 10px #10182020; }
        #signup { top:16px; right:16px; width:min(306px, calc(100vw - 32px)); padding:14px; }
        #signup header { padding:0 0 10px; }
        #signup .unlock { margin-top:4px; }
        #signup button:disabled { cursor:default; opacity:.7; }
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
        offline: tr("Check Settings → Browser autofill in Keystead.", "请在 Keystead 的「设置 → 浏览器自动填充」中检查连接。"),
        wrongVault: tr("Open the paired vault in Keystead.", "请在 Keystead 打开配对时的保险库。"),
        unpaired: tr("Pair Keystead from the toolbar first.", "请先在工具栏的 Keystead 扩展中配对。"),
        busy: tr("Keystead is busy. Try again shortly.", "Keystead 正忙，请稍后重试。"),
        draft: tr("Finish the draft in Keystead first.", "请先在 Keystead 中完成当前草稿。"),
        blocked: tr("Form changed. Select the field again.", "表单已变化，请重新选择输入框。"),
        missing: tr("Login changed. Open the list again.", "账号已更新，请重新打开列表。"),
        desktop: tr("Unlock in Keystead, then return here.", "请在 Keystead 中解锁后返回。")
    };
    const signup = make("section");
    signup.id = "signup";
    signup.hidden = true;
    signup.setAttribute("role", "dialog");
    signup.setAttribute("aria-label", "Keystead");
    const signupHeader = make("header");
    const skip = make("button", "×");
    skip.setAttribute("aria-label", tr("Dismiss", "忽略"));
    signupHeader.append(logo.cloneNode(), make("span", location.host), skip);
    const saveStatus = make("p");
    saveStatus.setAttribute("role", "status");
    const save = make("button", tr("Save to Keystead", "保存到 Keystead"));
    save.className = "unlock";
    signup.append(signupHeader, saveStatus, save);
    shadow.append(signup);
    let pending, signupTimer, paired = false;
    function clearSignup() {
        clearTimeout(signupTimer);
        const item = pending;
        pending = null;
        signup.hidden = true;
        if (item) chrome.runtime.sendMessage({ type: "dismissSignup", token: item.token }).catch(() => {});
        if (!anchor?.isConnected) host.remove();
    }
    function checkSignup() {
        if (!pending || !signup.hidden) return;
        const outcome = signupOutcome();
        if (outcome === "failed" || Date.now() >= pending.expires) return clearSignup();
        if (outcome !== "success") return;
        dismiss();
        save.hidden = save.disabled = false;
        saveStatus.textContent = "";
        signup.hidden = false;
        if (!host.isConnected) document.documentElement.append(host);
    }
    function resumeSignup(item) {
        if (item?.status !== "pending" || pending || Date.now() >= item.expires) return;
        pending = item;
        signupTimer = setTimeout(clearSignup, item.expires - Date.now());
        checkSignup();
    }
    document.addEventListener("submit", event => {
        if (pending) clearSignup();
        if (!paired) return;
        const login = submittedSignup(event, editedPasswords);
        if (!login) return;
        chrome.runtime.sendMessage({ type: "stageSignup", ...login }).then(resumeSignup).catch(() => {});
    }, true);
    skip.onclick = event => { if (event.isTrusted) clearSignup(); };
    save.onclick = async event => {
        if (!event.isTrusted || !document.hasFocus() || !pending || save.disabled) return;
        const item = pending;
        save.disabled = true;
        saveStatus.textContent = tr("Saving…", "正在保存…");
        const reply = await chrome.runtime.sendMessage({ type: "saveSignup", token: item.token }).catch(() => null);
        if (pending !== item) return;
        if (reply?.status === "saved" || reply?.status === "duplicate") {
            save.hidden = true;
            saveStatus.textContent = reply.status === "saved" ? tr("Saved to Keystead", "已保存到 Keystead") :
                tr("This login already exists. Nothing was changed.", "此账号已存在，原密码未更改。");
            clearTimeout(signupTimer);
            signupTimer = setTimeout(clearSignup, 3000);
            return;
        }
        save.disabled = false;
        if (reply?.status === "blocked") return clearSignup();
        saveStatus.textContent = reply?.status === "locked" || reply?.status === "unlocking"
            ? tr("Unlock Keystead and try again.", "请解锁 Keystead 后重试。")
            : errors[reply?.status] || tr("Could not save. Try again.", "保存失败，请重试。");
    };
    chrome.runtime.sendMessage({ type: "pendingSignup" }).then(item => {
        paired = item?.status === "paired" || item?.status === "pending";
        resumeSignup(item);
    }).catch(() => {});
    function dismiss() {
        clearTimeout(expiry);
        if (selection && globalThis.__keysteadSelection?.token === selection.token) delete globalThis.__keysteadSelection;
        selection = null;
        status.textContent = "";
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
        const size = Math.min(28, box.height - 6);
        const middle = box.top + box.height / 2;
        let iconRight = box.right - 8;
        // Step left past a site's overlaid controls, such as its show-password button.
        while (iconRight - size >= box.left + 8 && [iconRight - 2, iconRight - size / 2, iconRight - size + 2].some(x => {
            const hit = document.elementsFromPoint(x, middle).find(node => node !== host);
            return hit && hit !== anchor && hit.closest("button, a, [role=button], svg, img");
        })) iconRight -= 6;
        key.hidden = size < 16 || iconRight - size < box.left + 8;
        key.style.width = key.style.height = size + "px";
        key.style.left = (iconRight - size) + "px";
        key.style.top = (middle - size / 2) + "px";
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
    function showGenerator(item, limits) {
        const box = make("div");
        box.className = "generator";
        actions.append(box);
        if (limits.min > limits.max) {
            status.textContent = tr("The site's length limits do not fit 8–64 characters.", "网站要求的长度不在 8–64 位范围内。");
            place();
            return;
        }
        function input(type) {
            const node = make("input");
            node.type = type;
            node.autocomplete = "off";
            return node;
        }
        function toggle(parent, text) {
            const label = make("label");
            const check = input("checkbox");
            check.checked = true;
            label.append(check, text);
            parent.append(label);
            return check;
        }
        const preview = make("div");
        preview.className = "preview";
        const result = make("code");
        const reveal = make("button", tr("Show", "显示"));
        const refresh = make("button", tr("Regenerate", "换一组"));
        reveal.className = refresh.className = "action";
        preview.append(result, reveal, refresh);
        const length = make("div");
        length.className = "length";
        const slider = input("range"), count = input("number");
        const label = tr("Length", "长度");
        for (const control of [slider, count]) {
            control.min = limits.min;
            control.max = limits.max;
            control.value = Math.min(limits.max, Math.max(limits.min, 24));
            control.setAttribute("aria-label", label);
        }
        length.append(make("span", label), slider, count);
        const groups = make("div");
        groups.className = "groups";
        const upper = toggle(groups, tr("Uppercase", "大写字母"));
        const lower = toggle(groups, tr("Lowercase", "小写字母"));
        const digits = toggle(groups, tr("Digits", "数字"));
        const symbols = toggle(groups, tr("Symbols", "符号"));
        const custom = make("label", tr("Allowed", "可用符号"));
        custom.className = "symbols";
        const allowed = input("text");
        allowed.value = signupSymbols;
        allowed.spellcheck = false;
        custom.append(allowed);
        box.append(preview, length, groups, custom);
        const ambiguous = toggle(box, tr("Exclude similar characters", "排除易混字符") + "  0 O 1 I l");
        const warning = make("p");
        warning.setAttribute("role", "status");
        const replace = item.passwords.some(field => field.value);
        const fill = make("button", replace ? tr("Replace password", "替换密码") : tr("Fill password", "填入密码"));
        fill.className = "unlock";
        box.append(warning, fill);
        let password, visible = false;
        function render() {
            result.textContent = !password ? "—" : visible ? password : "•••• •••• ••••";
            reveal.textContent = visible ? tr("Hide", "隐藏") : tr("Show", "显示");
            reveal.disabled = fill.disabled = !password;
        }
        function generate() {
            custom.hidden = !symbols.checked;
            const size = count.valueAsNumber;
            const validLength = Number.isInteger(size) && size >= limits.min && size <= limits.max;
            password = validLength && generateSignupPassword({
                length: size, upper: upper.checked, lower: lower.checked, digits: digits.checked,
                symbols: symbols.checked ? allowed.value : null, avoidAmbiguous: ambiguous.checked
            });
            warning.textContent = password ? (paired ? "" : tr("Pair Keystead to save after sign-up.", "配对 Keystead 后才能在注册成功时保存。")) : !validLength
                ? tr("Length", "长度范围") + " " + limits.min + "–" + limits.max
                : symbols.checked ? tr("Choose symbols from ", "请从以下符号中选择 ") + signupSymbols
                : tr("Select at least one character type.", "请至少选择一类字符。");
            render();
            place();
        }
        box.oninput = event => {
            if (event.target === slider) count.value = slider.value;
            if (event.target === count) slider.value = count.value;
            generate();
        };
        reveal.onclick = () => { visible = !visible; render(); place(); };
        refresh.onclick = generate;
        fill.onclick = event => {
            if (!event.isTrusted || !document.hasFocus() || selection !== item || !password) return;
            if (!insertSignupPassword(item.token, password, editedPasswords)) {
                password = null;
                actions.replaceChildren();
                status.textContent = errors.blocked;
                place();
                return;
            }
            dismiss();
            anchor?.focus({ preventScroll: true });
        };
        generate();
        expiry = setTimeout(dismiss, 120000);
        if (item.keyboard) fill.focus();
    }
    function openChooser(event, updating = false, keyboard = false) {
        if (!event.isTrusted || !document.hasFocus()) return;
        if (selection) return dismiss();
        const token = crypto.randomUUID();
        const info = inspectForm(location.origin, null, null, { anchor, token, local: true });
        if (!info) return update();
        const limits = signupLimits(info);
        if (info.kind === "signup" && (!limits || !info.passwords.includes(anchor))) {
            delete globalThis.__keysteadSelection;
            return update();
        }
        const edited = info.passwords.some(input => editedPasswords.has(input));
        selection = { token, ...info, updating: updating || info.updating, keyboard, edited };
        key.setAttribute("aria-expanded", "true");
        panel.hidden = false;
        if (limits) return showGenerator(selection, limits);
        run(selection, "list");
    };
    key.onclick = event => openChooser(event);
    prompt.onclick = event => openChooser(event, true);
    close.onclick = dismiss;
    shadow.addEventListener("keydown", event => {
        if (!selection || selection.kind === "signup" || !["ArrowDown", "ArrowUp"].includes(event.key)) return;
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
        checkSignup();
        const focused = document.activeElement instanceof HTMLInputElement ? document.activeElement : null;
        const info = inspectForm(location.origin, null, null, { anchor: focused || (selection && anchor), local: true })
            || inspectForm(location.origin, null, null, { local: true });
        previous = info?.kind;
        const generating = info?.kind === "signup";
        key.title = generating ? tr("Generate password", "生成密码") : tr("Fill with Keystead", "使用 Keystead 填充");
        key.setAttribute("aria-label", key.title);
        const eligible = input => input && (info.passwords.includes(input) || (!generating && input === info.username));
        let next = null;
        if (info && (!generating || signupLimits(info))) {
            next = eligible(focused) ? focused : selection && eligible(anchor) ? anchor : info.passwords[0];
        }
        if (anchor !== next || !next?.isConnected || (selection && selection.kind !== info?.kind)) {
            dismiss();
            resize.disconnect();
            anchor = next;
            if (anchor?.isConnected) resize.observe(anchor);
        }
        key.hidden = !anchor?.isConnected;
        if (key.hidden) prompt.hidden = true;
        if (key.hidden && signup.hidden) { host.remove(); return; }
        if (!host.isConnected) document.documentElement.append(host);
        place();
    }
    const observer = new MutationObserver(() => {
        if (!timer) timer = setTimeout(() => { timer = null; update(); }, 200);
    });
    observer.observe(document.documentElement, { childList: true, subtree: true, attributes: true, characterData: true,
        attributeFilter: ["type", "hidden", "autocomplete", "style", "class", "disabled", "readonly", "action", "aria-invalid", "minlength", "maxlength"] });
    document.addEventListener("focusin", event => {
        if (event.target !== host && (selection || event.target instanceof HTMLInputElement)) {
            if (selection) dismiss();
            update();
        }
    }, true);
    update();
})();

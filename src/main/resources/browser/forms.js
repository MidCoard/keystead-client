// Executed in the isolated world. A short-lived token pins the choice to this document's actual fields.
function inspectForm(expectedOrigin, login, expectedKind, options = {}) {
    if (window !== window.top || location.protocol !== "https:" || location.origin !== expectedOrigin) return null;
    const pin = globalThis.__keysteadSelection;
    if (login && (!pin || !options.token || pin.token !== options.token || pin.expires < Date.now())) return null;
    const anchor = login ? pin.passwords[0] : options.anchor;
    const visible = input => {
        const rect = input.getBoundingClientRect();
        const style = getComputedStyle(input);
        return input.isConnected && !input.matches(":disabled") && !input.readOnly && rect.width > 5 && rect.height > 5 &&
            style.visibility === "visible" && style.opacity !== "0" && !input.closest("[inert], [aria-hidden=true]");
    };
    const fields = Array.from(document.querySelectorAll("input"))
        .filter(input => (!anchor || input.form === anchor.form) && visible(input));
    const passwords = fields.filter(input => input.type === "password");
    if (!passwords.length || passwords.length > 3) return null;
    const form = passwords[0].form;
    if (passwords.some(input => input.form !== form)) return null;
    const safeAction = () => {
        if (location.origin !== expectedOrigin || (form && !form.isConnected)) return false;
        if (!form) return true;
        try {
            return [form.action, ...Array.from(form.elements)
                .filter(element => element.hasAttribute("formaction")).map(element => element.formAction)]
                .every(action => new URL(action, document.baseURI).origin === expectedOrigin);
        } catch {
            return false;
        }
    };
    if (!safeAction()) return null;
    const current = passwords.filter(input => input.autocomplete.includes("current-password"));
    const fresh = passwords.filter(input => input.autocomplete.includes("new-password"));
    const change = current.length === 1 && fresh.length > 0 && fresh.length + 1 === passwords.length;
    if (!change && (passwords.length > 2 || (current.length && passwords.length > 1))) return null;
    // Chrome serializes inspectForm for the final fill. Keep the same decision inside it
    // for the chooser, a later fill, and a submitted registration.
    function registrationAction() {
        const signup = /\b(?:sign[ _-]?up|register|registration|create (?:an? |your )?account)\b|注册|创建(?:账号|账户)/i;
        const signin = /\b(?:log[ _-]?in|sign[ _-]?in)\b|登录|登入/i;
        const reset = /reset|forgot|recover|change.?password|重置|找回|修改密码/i;
        const scope = form || passwords[0].closest('[role="form"],dialog,main') || document;
        const heading = scope.querySelector("h1,h2,legend")?.textContent || "";
        const path = [form?.id, form?.name, form && new URL(form.action, document.baseURI).pathname,
            location.pathname].join(" ");
        if (reset.test(path) || reset.test(heading)) return false;
        const controls = form ? Array.from(form.elements) : Array.from(scope.querySelectorAll("button,input[type=submit]"));
        const buttons = options.submitter ? [options.submitter] : controls.filter(node =>
            (node.type === "submit" || node.tagName === "BUTTON" && node.type === "button") &&
            node.getClientRects().length && getComputedStyle(node).visibility === "visible" &&
            !node.closest("[inert], [aria-hidden=true]"));
        // Prefer the primary action. Links like "Already have an account? Log in"
        // and social login buttons are not evidence for the password form.
        for (const group of [buttons.filter(node => node.type === "submit"), buttons.filter(node => node.type !== "submit")]) {
            const labels = group.map(node => (node.innerText || node.textContent || node.value ||
                node.getAttribute("aria-label") || "").trim().replace(/\s+/g, " "))
                .filter(label => !/\b(?:via|with|using)\s+(?!e-?mail\b|password\b)|使用.+(?:注册|登录)/i.test(label));
            if (labels.some(label => reset.test(label) || signin.test(label))) return false;
            if (labels.some(label => signup.test(label))) return true;
        }
        if (signin.test(heading)) return false;
        return signup.test(heading) || signup.test(path);
    }
    const registration = !change && registrationAction();
    const kind = change ? "change" : registration || fresh.length || passwords.length === 2 ? "signup" : "login";
    const candidates = fields.filter(input => input.form === form &&
        ["email", "text", "tel"].includes(input.type) && !input.autocomplete.includes("one-time-code"));
    const username = candidates.find(input => input.autocomplete.includes("username")) ||
        candidates.find(input => input.type === "email" || /user|email|login/i.test(input.name + input.id)) ||
        (candidates.length === 1 ? candidates[0] : null);
    if (anchor && anchor !== username && !passwords.includes(anchor)) return null;
    if (!login) {
        if (options.token) {
            globalThis.__keysteadSelection = { token: options.token, origin: expectedOrigin, username, passwords,
                current: current[0], form, registration, expires: Date.now() + 120000 };
        }
        const updating = change && anchor !== current[0];
        if (options.local) return { kind, username, passwords, updating, registration };
        if (!options.token) return kind;
        return { kind, updating };
    }
    delete globalThis.__keysteadSelection;
    if (pin.registration || registration || kind !== expectedKind || current[0] !== pin.current || form !== pin.form || username !== pin.username ||
        passwords.length !== pin.passwords.length || passwords.some((input, i) => input !== pin.passwords[i])) return null;
    const setValue = (input, value) => {
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value").set.call(input, value);
        input.dispatchEvent(new Event("input", { bubbles: true }));
        input.dispatchEvent(new Event("change", { bubbles: true }));
    };
    // Only an explicit account selection can enter this branch. Never submit the form.
    if (username && username.value !== login.username) setValue(username, login.username);
    // On change forms the new password and confirmation belong to the user.
    for (const input of change ? current : passwords) {
        if ((change && !input.autocomplete.includes("current-password")) || (!change && registrationAction()) ||
            input.type !== "password" || input.form !== form || !safeAction() || !visible(input) ||
            (username && (!visible(username) || username.form !== form || username.value !== login.username))) return null;
        setValue(input, login.password);
    }
    return "filled";
}

const signupSymbols = "!@#$%^&*()-_=+[]{};:,.?/";

function generateSignupPassword({ length, upper, lower, digits, symbols, avoidAmbiguous }) {
    if (!Number.isInteger(length) || length < 8 || length > 64) return null;
    const groups = [];
    if (upper) groups.push("ABCDEFGHIJKLMNOPQRSTUVWXYZ");
    if (lower) groups.push("abcdefghijklmnopqrstuvwxyz");
    if (digits) groups.push("0123456789");
    if (symbols !== null) {
        if (!symbols || [...symbols].some(char => !signupSymbols.includes(char))) return null;
        groups.push([...new Set(symbols)].join(""));
    }
    const sets = groups.map(group => avoidAmbiguous ? group.replace(/[0O1Il]/g, "") : group);
    const alphabet = sets.join("");
    if (alphabet.length < 2) return null;
    const bytes = new Uint8Array(128);
    let offset = bytes.length;
    function below(limit) {
        // Discard the incomplete interval so each possible index has equal probability.
        let value;
        do {
            if (offset === bytes.length) {
                crypto.getRandomValues(bytes);
                offset = 0;
            }
            value = bytes[offset++];
        } while (value >= 256 - (256 % limit));
        return value % limit;
    }
    const pick = group => group[below(group.length)];
    const result = sets.map(pick);
    while (result.length < length) result.push(pick(alphabet));
    for (let i = result.length - 1; i > 0; i--) {
        const j = below(i + 1);
        [result[i], result[j]] = [result[j], result[i]];
    }
    bytes.fill(0);
    return result.join("");
}

function signupLimits(info) {
    if (!info?.registration || info.passwords.some(input => input.autocomplete.includes("current-password"))) return null;
    return {
        min: Math.max(8, ...info.passwords.map(input => input.minLength || 0)),
        max: Math.min(64, ...info.passwords.map(input => input.maxLength >= 0 ? input.maxLength : 64))
    };
}

// Generated passwords never go through the saved-login fill path or change the username.
function insertSignupPassword(token, password, editedPasswords) {
    const pin = globalThis.__keysteadSelection;
    if (!pin?.registration || pin.token !== token || pin.expires < Date.now() || !password) return false;
    delete globalThis.__keysteadSelection;
    function unchanged() {
        const info = inspectForm(pin.origin, null, null, { local: true, anchor: pin.passwords[0] });
        const limits = signupLimits(info);
        return limits && password.length >= limits.min && password.length <= limits.max &&
            info.username === pin.username && info.passwords.length === pin.passwords.length &&
            info.passwords.every((input, i) => input === pin.passwords[i] && input.form === pin.form);
    }
    for (const input of pin.passwords) {
        if (!unchanged()) return false;
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value").set.call(input, password);
        input.dispatchEvent(new Event("input", { bubbles: true }));
        input.dispatchEvent(new Event("change", { bubbles: true }));
    }
    if (!unchanged() || pin.passwords.some(input => input.value !== password)) return false;
    for (const input of pin.passwords) editedPasswords.add(input);
    return true;
}

// A new-password field alone also occurs on password resets. Require a sign-up
// action, the user's own edit and matching confirmation on the submitted form.
function submittedSignup(event, editedPasswords) {
    const form = event.target;
    if (!event.isTrusted || !navigator.userActivation.isActive || !(form instanceof HTMLFormElement)) return null;
    const anchor = Array.from(form.elements).find(input => input.type === "password" && editedPasswords.has(input));
    if (!anchor || anchor.autocomplete.includes("current-password")) return null;
    const info = inspectForm(location.origin, null, null, { local: true, anchor, submitter: event.submitter });
    if (!info?.registration || !info.username || info.passwords.some(input =>
        input.autocomplete.includes("current-password") || input.value !== anchor.value)) return null;
    const username = info.username.value.trim();
    return username && anchor.value ? { username, password: anchor.value } : null;
}

function signupOutcome() {
    const shown = selector => Array.from(document.querySelectorAll(selector))
        .filter(node => node.getClientRects().length && getComputedStyle(node).visibility === "visible");
    if (shown('[aria-invalid="true"], [role="alert"], .error, .error-message').some(node =>
        node.matches('[aria-invalid="true"]') || /error|failed|invalid|already|taken|incorrect|失败|错误|已存在|已注册|无效/i.test(node.innerText))) return "failed";
    const notices = shown('h1,h2,h3,[role="status"],[role="alert"],[aria-live],.success,.alert-success,main p')
        .map(node => node.innerText).join(" ");
    const success = /registration (?:was )?(?:successful|complete)|successfully registered|account (?:has been |was )?(?:successfully )?created|sign[ -]?up (?:successful|complete)|注册成功|注册完成|(?:账号|账户)(?:已成功创建|创建成功|已创建)/i;
    if (success.test(notices)) return "success";
    if (shown('input[type="password"]').length) return "pending";
    if (success.test(document.title) || success.test(document.body?.innerText.slice(0, 600))) return "success";
    if (shown('a,button,[role="button"]').some(node =>
        /^(?:sign out|log ?out|退出登录|登出)$/i.test(node.innerText?.trim()))) return "success";
    return "pending";
}

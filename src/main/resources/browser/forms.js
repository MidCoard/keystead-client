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
    const kind = change ? "change" : fresh.length || passwords.length === 2 ? "signup" : "login";
    const candidates = fields.filter(input => input.form === form &&
        ["email", "text", "tel"].includes(input.type) && !input.autocomplete.includes("one-time-code"));
    const username = candidates.find(input => input.autocomplete.includes("username")) ||
        candidates.find(input => input.type === "email" || /user|email|login/i.test(input.name + input.id)) ||
        (candidates.length === 1 ? candidates[0] : null);
    if (anchor && anchor !== username && !passwords.includes(anchor)) return null;
    if (!login) {
        if (options.token) {
            globalThis.__keysteadSelection = { token: options.token, username, passwords, current: current[0], form, expires: Date.now() + 120000 };
        }
        const updating = change && anchor !== current[0];
        if (options.local) return { kind, username, passwords, updating };
        if (!options.token) return kind;
        return { kind, updating };
    }
    delete globalThis.__keysteadSelection;
    if (kind !== expectedKind || current[0] !== pin.current || form !== pin.form || username !== pin.username ||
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
        if ((change && !input.autocomplete.includes("current-password")) ||
            input.type !== "password" || input.form !== form || !safeAction() || !visible(input) ||
            (username && (!visible(username) || username.form !== form || username.value !== login.username))) return null;
        setValue(input, login.password);
    }
    return "filled";
}

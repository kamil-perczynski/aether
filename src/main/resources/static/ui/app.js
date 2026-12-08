document.documentElement.dataset.theme = localStorage.getItem("theme") || "dark";

htmx.config.responseHandling = [
    { code: "204", swap: false },
    { code: "[2345]..", swap: true }
];

const sharedTemplates = {
    "tpl-error":
        '<div class="alert alert-danger">' +
        '<div class="alert-body">' +
        '<p class="alert-title">{{data.title}}</p>' +
        "{{#data.detail}}<p>{{data.detail}}</p>{{/data.detail}}" +
        '{{#data.validationJson}}<pre class="code">{{data.validationJson}}</pre>{{/data.validationJson}}' +
        "</div>" +
        "</div>",
    "tpl-user-menu":
        '<details class="menu user-menu">' +
        "{{#data}}" +
        '<summary><span class="avatar avatar-sm">{{initials}}</span>' +
        '<span class="user-meta"><span class="user-label">{{displayName}}</span>' +
        '{{#preferredUsername}}<span class="faint small">@{{preferredUsername}}</span>{{/preferredUsername}}</span>' +
        "</summary>" +
        '<div class="menu-panel">' +
        '<div class="menu-head">' +
        '<p class="strong">{{displayName}}</p>' +
        '{{#preferredUsername}}<p class="muted small mono">@{{preferredUsername}}</p>{{/preferredUsername}}' +
        '{{#email}}<p class="muted small">{{email}}</p>{{/email}}' +
        "<div>{{#groups}}<span class=\"badge\">{{.}}</span>{{/groups}}" +
        '{{^groups.length}}<span class="badge badge-warning">No group yet: ask an admin for access</span>{{/groups.length}}</div>' +
        "</div>" +
        '{{#canClearCaches}}<button type="button" class="menu-item" onclick="clearCaches()">Clear caches</button>{{/canClearCaches}}' +
        '<a class="danger" href="/auth/sign-out">Sign out</a>' +
        "</div>" +
        "{{/data}}" +
        "</details>"
};

const TYPE_LABELS = {
    "release": "Release",
    "experiment": "Experiment",
    "operational": "Operational",
    "kill-switch": "Kill switch",
    "permission": "Permission"
};

const STRATEGY_TYPES = [
    { name: "flexibleRollout", label: "Gradual rollout", description: "A share of users, sticky per user or session" },
    { name: "default", label: "Everyone", description: "Everyone who passes the constraints" },
    { name: "userWithId", label: "User IDs", description: "Only the listed users" },
    { name: "remoteAddress", label: "IP addresses", description: "Callers from listed IPs or CIDR ranges" },
    { name: "applicationHostname", label: "Host names", description: "SDKs running on the listed hosts" }
];

const UNUSED_AFTER_DAYS = 30;

// No SDK has reported evaluating it for a month; new toggles get a month before they count
function isUnused(feature) {
    const cutoff = Date.now() - UNUSED_AFTER_DAYS * 86400000;
    const reference = feature.lastEvaluatedAt || feature.createdAt;
    return new Date(reference).getTime() < cutoff;
}

const AUDIT_ACTIONS = {
    FEATURE_CREATED: "created the toggle",
    FEATURE_UPDATED: "edited the toggle",
    FEATURE_ARCHIVED: "archived the toggle",
    FEATURE_RESTORED: "restored the toggle",
    FEATURE_DELETED: "deleted the toggle",
    FEATURE_ENABLED: "turned it on",
    FEATURE_DISABLED: "turned it off",
    STRATEGY_ADDED: "added a strategy",
    STRATEGY_UPDATED: "changed a strategy",
    STRATEGY_DELETED: "deleted a strategy",
    VARIANTS_UPDATED: "changed variants",
    ENVIRONMENT_CREATED: "created the environment",
    ENVIRONMENT_UPDATED: "changed the environment",
    ENVIRONMENT_DELETED: "deleted the environment",
    API_TOKEN_CREATED: "created the token",
    API_TOKEN_REVOKED: "revoked the token",
    CACHES_CLEARED: "cleared the caches"
};

function prepareAuditEvent(event) {
    event.actionText = AUDIT_ACTIONS[event.action] || event.action;
    event.when = timeAgo(event.occurredAt);
    event.hasDetails = event.before != null || event.after != null;
    event.beforeJson = event.before == null ? "" : JSON.stringify(event.before, null, 2);
    event.afterJson = event.after == null ? "" : JSON.stringify(event.after, null, 2);
    return event;
}

function timeAgo(value) {
    if (!value) {
        return "never";
    }
    const seconds = Math.round((Date.now() - new Date(value).getTime()) / 1000);
    if (seconds < 60) {
        return "just now";
    }
    const units = [["day", 86400], ["hour", 3600], ["minute", 60]];
    for (const [unit, size] of units) {
        if (seconds >= size) {
            const count = Math.floor(seconds / size);
            return count + " " + unit + (count === 1 ? "" : "s") + " ago";
        }
    }
    return "just now";
}

// The signed-in user's permissions, fetched once per page
let mePromise = null;

function loadMe() {
    if (!mePromise) {
        mePromise = fetch("/api/me").then(function (response) {
            if (response.status === 401) {
                window.location.href = "/login.html";
            }
            return response.ok ? response.json() : { permissions: [] };
        });
    }
    return mePromise;
}

function hasPermission(me, permission) {
    return me.permissions.indexOf(permission) >= 0;
}

// feature:write covers every environment; feature:write:<environment> one of them
function canWriteIn(me, environment) {
    return hasPermission(me, "feature:write") || hasPermission(me, "feature:write:" + environment);
}

function canWriteAny(me) {
    return me.permissions.some(function (p) { return p === "feature:write" || p.indexOf("feature:write:") === 0; });
}

function strategyLabel(name) {
    const type = STRATEGY_TYPES.find(function (t) { return t.name === name; });
    return type ? type.label : name;
}

const viewHelpers = {
    date: function () {
        return function (text, render) {
            const value = render(text).trim();
            if (!value) {
                return "—";
            }
            return new Date(value).toLocaleDateString(undefined, { year: "numeric", month: "short", day: "numeric" });
        };
    },
    dateTime: function () {
        return function (text, render) {
            const value = render(text).trim();
            if (!value) {
                return "—";
            }
            return new Date(value).toLocaleString(undefined, { year: "numeric", month: "short", day: "numeric", hour: "2-digit", minute: "2-digit" });
        };
    },
    typeLabel: function () {
        return function (text, render) {
            const value = render(text).trim();
            return TYPE_LABELS[value] || value;
        };
    }
};

function escapeHtml(text) {
    return String(text)
        .replaceAll("&", "&amp;")
        .replaceAll("<", "&lt;")
        .replaceAll(">", "&gt;")
        .replaceAll('"', "&quot;");
}

function parseJson(text) {
    try {
        return text ? JSON.parse(text) : null;
    } catch (e) {
        return { title: "Unexpected response", detail: text };
    }
}

function prepareFeature(feature) {
    feature.environments.forEach(function (env) { env.feature = feature.name; });
    feature.origin = window.location.origin;
    feature.enabledCount = feature.environments.filter(function (env) { return env.enabled; }).length;
    return feature;
}

function maskSecret(secret) {
    const dot = secret.indexOf(".");
    return secret.slice(0, dot + 1) + secret.slice(dot + 1, dot + 5) + "••••••";
}

const preparers = {
    me: function (me) {
        me.canClearCaches = hasPermission(me, "cache:clear");
        me.displayName = me.name || me.preferredUsername || me.email || me.username || me.id;
        me.initials = me.displayName.split(/[\s@._-]+/).filter(Boolean).slice(0, 2).map(function (part) {
            return part[0];
        }).join("");
        return me;
    },
    feature: prepareFeature,
    features: function (list) {
        list.features.forEach(prepareFeature);
        list.features.forEach(function (feature) { feature.unused = isUnused(feature); });
        list.total = list.features.length;
        list.stats = list.environments.map(function (env) {
            return {
                name: env.name,
                enabled: list.features.filter(function (f) {
                    return f.environments.some(function (e) { return e.name === env.name && e.enabled; });
                }).length
            };
        });
        return list;
    },
    environments: function (environments) {
        environments.forEach(function (environment) {
            environment.production = environment.type === "production";
        });
        return { items: environments };
    },
    tokens: function (tokens) {
        tokens.forEach(function (token) {
            token.masked = maskSecret(token.secret);
            token.frontend = token.type === "frontend";
        });
        return { items: tokens };
    }
};

function partials() {
    const result = {};
    document.querySelectorAll('script[type="text/x-mustache"]').forEach(function (template) {
        result[template.id] = template.innerHTML;
    });
    return result;
}

function renderTemplate(templateId, data) {
    const template = document.getElementById(templateId);
    const source = template ? template.innerHTML : sharedTemplates[templateId];
    if (!source) {
        return "<p>Missing template: " + escapeHtml(templateId) + "</p>";
    }
    return Mustache.render(source, Object.assign({}, viewHelpers, { data: data }), partials());
}

htmx.defineExtension("json-view", {
    onEvent: function (name, event) {
        if (name === "htmx:configRequest" && event.detail.elt.hasAttribute("data-json-body")) {
            event.detail.headers["Content-Type"] = "application/json";
        }
    },
    encodeParameters: function (xhr, parameters, elt) {
        if (!elt.hasAttribute("data-json-body")) {
            return null;
        }
        const body = {};
        parameters.forEach(function (value, key) {
            if (value === "") {
                return;
            }
            const input = elt.querySelector('[name="' + key + '"]');
            body[key] = input && input.type === "number" ? Number(value) : value;
        });
        xhr.overrideMimeType("text/json");
        return JSON.stringify(body);
    },
    transformResponse: function (text, xhr, elt) {
        // Signed out or the access token expired
        if (xhr.status === 401) {
            window.location.href = "/login.html";
            return "";
        }

        const data = parseJson(text);

        if (xhr.status >= 400) {
            if (data && data.validation) {
                data.validationJson = JSON.stringify(data.validation, null, 2);
            }
            toast((data && (data.detail || data.title)) || xhr.statusText);
            return renderTemplate(elt.dataset.errorTemplate || "tpl-error", data || { title: xhr.statusText });
        }

        const prepare = preparers[elt.dataset.prepare];
        return renderTemplate(elt.dataset.template, prepare ? prepare(data) : data);
    }
});

// Failed toggles must not swap an error box into a table cell; the toast is enough
document.addEventListener("htmx:beforeSwap", function (event) {
    if (event.detail.xhr.status >= 400 && event.detail.elt.classList.contains("switch")) {
        event.detail.shouldSwap = false;
    }
});

function loadingButtons(elt) {
    if (elt.matches("button.btn, .btn")) {
        return [elt];
    }
    return Array.from(elt.querySelectorAll("button[type=submit]"));
}

document.addEventListener("htmx:beforeRequest", function (event) {
    loadingButtons(event.detail.elt).forEach(function (button) {
        if (!button.querySelector(".spinner")) {
            button.insertAdjacentHTML("afterbegin", '<span class="spinner"></span>');
        }
    });
});

document.addEventListener("htmx:afterRequest", function (event) {
    loadingButtons(event.detail.elt).forEach(function (button) {
        button.querySelectorAll(".spinner").forEach(function (spinner) {
            spinner.remove();
        });
    });
});

htmx.onLoad(function (content) {
    if (!content.querySelectorAll) {
        return;
    }
    const mac = /Mac|iPhone|iPad/.test(navigator.userAgent);
    content.querySelectorAll(".cmdk-trigger kbd").forEach(function (kbd) {
        kbd.textContent = mac ? "⌘K" : "Ctrl K";
    });
    const permissionLinks = content.querySelectorAll("a[data-permission]");
    if (permissionLinks.length) {
        loadMe().then(function (me) {
            permissionLinks.forEach(function (link) {
                link.hidden = !hasPermission(me, link.dataset.permission);
            });
            content.querySelectorAll(".nav-admin").forEach(function (section) {
                section.hidden = !section.querySelector("a[data-permission]:not([hidden])");
            });
        });
    }
    content.querySelectorAll("a[data-nav]").forEach(function (link) {
        const href = link.getAttribute("href");
        const path = window.location.pathname;
        if (href === path || (href === "/" && path === "/index.html") || (link.dataset.nav && path.startsWith(link.dataset.nav))) {
            link.classList.add("active");
        }
    });
});

// Close the user menu when clicking anywhere else
document.addEventListener("click", function (event) {
    document.querySelectorAll("details.menu[open]").forEach(function (menu) {
        if (!menu.contains(event.target)) {
            menu.removeAttribute("open");
        }
    });
});

function clearCaches() {
    confirmDialog({
        message: "Clear this instance's caches? SDKs keep working; the next requests reload toggles and tokens from the database.",
        confirmLabel: "Clear caches",
        danger: false
    }).then(function (confirmed) {
        if (!confirmed) {
            return;
        }
        fetch("/api/admin/caches/clear", { method: "POST" }).then(function (response) {
            toast(response.ok ? "Caches cleared" : "Couldn't clear caches: " + response.status);
        });
    });
}

function toggleTheme() {
    const next = document.documentElement.dataset.theme === "dark" ? "light" : "dark";
    document.documentElement.dataset.theme = next;
    localStorage.setItem("theme", next);
}

// Rejects with the problem detail on errors; a 401 sends the person to sign in
function sendJson(method, url, body) {
    return fetch(url, {
        method: method,
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body)
    }).then(function (response) {
        if (response.status === 401) {
            window.location.href = "/login.html";
            return new Promise(function () {});
        }
        return response.text().then(function (text) {
            const data = parseJson(text);
            if (!response.ok) {
                throw data || { title: response.statusText };
            }
            return data;
        });
    });
}

function splitList(text) {
    return String(text || "").split(/[,\n]/).map(function (v) { return v.trim(); }).filter(Boolean);
}

// datetime-local has no offset: show instants in local time and send them back as UTC
function toLocalDateTime(value) {
    const date = value ? new Date(value) : null;
    if (!date || isNaN(date)) {
        return "";
    }
    return new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
}

function fromLocalDateTime(value) {
    return value ? new Date(value).toISOString() : "";
}

function queryParam(name) {
    return new URLSearchParams(window.location.search).get(name);
}

function toast(message) {
    let container = document.querySelector(".toasts");
    if (!container) {
        container = document.createElement("div");
        container.className = "toasts";
        document.body.appendChild(container);
    }
    const item = document.createElement("div");
    item.className = "toast";
    item.textContent = message;
    container.appendChild(item);
    setTimeout(function () { item.remove(); }, 3200);
}

function copyText(button, text) {
    navigator.clipboard.writeText(text).then(function () {
        toast("Copied to clipboard");
    });
}

function filterRows(input, tableId) {
    const query = input.value.trim().toLowerCase();
    document.querySelectorAll("#" + tableId + " tbody tr[data-search]").forEach(function (row) {
        row.hidden = query !== "" && !row.dataset.search.toLowerCase().includes(query);
    });
}

// Styled replacement for the browser's confirm() behind hx-confirm
document.addEventListener("htmx:confirm", function (event) {
    if (!event.detail.question) {
        return;
    }
    event.preventDefault();
    const elt = event.detail.elt;
    confirmDialog({
        message: event.detail.question,
        confirmLabel: elt.dataset.confirmLabel || "Confirm",
        danger: elt.classList.contains("btn-danger")
    }).then(function (confirmed) {
        if (confirmed) {
            event.detail.issueRequest(true);
        }
    });
});

function confirmDialog(options) {
    const dialog = document.createElement("dialog");
    dialog.className = "dialog";
    dialog.innerHTML =
        '<form method="dialog">' +
        '<div class="card-header"><h2 class="card-title">Are you sure?</h2></div>' +
        '<div class="card-body"><p class="confirm-message"></p></div>' +
        '<div class="card-footer">' +
        '<button type="submit" value="cancel" class="btn">Cancel</button>' +
        '<button type="submit" value="confirm" class="btn ' + (options.danger ? "btn-danger-solid" : "btn-primary") + '"></button>' +
        "</div>" +
        "</form>";
    dialog.querySelector(".confirm-message").textContent = options.message;
    dialog.querySelector('[value="confirm"]').textContent = options.confirmLabel;
    document.body.appendChild(dialog);

    return new Promise(function (resolve) {
        dialog.addEventListener("close", function () {
            resolve(dialog.returnValue === "confirm");
            dialog.remove();
        });
        dialog.showModal();
        dialog.querySelector('[value="cancel"]').focus();
    });
}

// Command palette: ⌘K / Ctrl+K searches pages, actions, toggles and environments
const PALETTE_COMMANDS = [
    { group: "Pages", label: "Feature toggles", href: "/" },
    { group: "Pages", label: "Playground", href: "/playground.html" },
    { group: "Pages", label: "Audit log", href: "/audit.html" },
    { group: "Pages", label: "Archived toggles", href: "/archive.html" },
    { group: "Pages", label: "Permissions", href: "/permissions.html" },
    { group: "Pages", label: "Environments", href: "/environments.html" },
    { group: "Pages", label: "API tokens", href: "/tokens.html" },
    { group: "Pages", label: "API docs", href: "/swagger-ui.html" },
    { group: "Actions", label: "New feature toggle", href: "/?new" },
    { group: "Actions", label: "New environment", href: "/environments.html?new" },
    { group: "Actions", label: "New API token", href: "/tokens.html" },
    { group: "Actions", label: "Switch theme", run: toggleTheme },
    { group: "Actions", label: "Sign out", href: "/auth/sign-out" }
];

const palette = {
    dialog: null,
    input: null,
    list: null,
    items: [],
    matches: [],
    selected: 0
};

document.addEventListener("keydown", function (event) {
    if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === "k") {
        event.preventDefault();
        openCommandPalette();
    }
});

function openCommandPalette() {
    if (!palette.dialog) {
        createPalette();
    }
    if (palette.dialog.open) {
        return;
    }
    palette.items = PALETTE_COMMANDS.slice();
    palette.input.value = "";
    renderPalette();
    palette.dialog.showModal();
    palette.input.focus();
    loadPaletteData();
}

function createPalette() {
    const dialog = document.createElement("dialog");
    dialog.className = "dialog cmdk";
    dialog.innerHTML =
        '<div class="cmdk-search">' +
        '<svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>' +
        '<input class="cmdk-input" placeholder="Search toggles, environments, pages…" aria-label="Search" autocomplete="off" spellcheck="false">' +
        "<kbd>esc</kbd>" +
        "</div>" +
        '<ul class="cmdk-list" role="listbox"></ul>';
    document.body.appendChild(dialog);

    palette.dialog = dialog;
    palette.input = dialog.querySelector(".cmdk-input");
    palette.list = dialog.querySelector(".cmdk-list");

    palette.input.addEventListener("input", function () {
        palette.selected = 0;
        renderPalette();
    });
    palette.input.addEventListener("keydown", function (event) {
        if (event.key === "ArrowDown" || event.key === "ArrowUp") {
            event.preventDefault();
            const step = event.key === "ArrowDown" ? 1 : -1;
            palette.selected = (palette.selected + step + palette.matches.length) % Math.max(palette.matches.length, 1);
            renderPalette();
        } else if (event.key === "Enter") {
            event.preventDefault();
            runPaletteItem(palette.matches[palette.selected]);
        }
    });
    // A click on the backdrop lands on the dialog element itself
    dialog.addEventListener("click", function (event) {
        if (event.target === dialog) {
            dialog.close();
        }
    });
}

function loadPaletteData() {
    fetch("/api/admin/features").then(function (response) {
        return response.ok ? response.json() : null;
    }).then(function (list) {
        if (!list || !palette.dialog.open) {
            return;
        }
        const toggles = list.features.map(function (feature) {
            const on = feature.environments.filter(function (env) { return env.enabled; }).map(function (env) { return env.name; });
            return {
                group: "Toggles",
                label: feature.name,
                hint: on.length ? "on in " + on.join(", ") : "off everywhere",
                mono: true,
                href: "/feature.html?name=" + encodeURIComponent(feature.name)
            };
        });
        const environments = list.environments.map(function (environment) {
            return { group: "Environments", label: environment.name, hint: environment.type, mono: true, href: "/environments.html" };
        });
        palette.items = PALETTE_COMMANDS.concat(toggles, environments);
        renderPalette();
    }).catch(function () {
        // Signed out or offline: pages and actions still work
    });
}

// Characters must appear in order; contiguous and early matches rank higher
function paletteScore(label, query) {
    if (!query) {
        return 1;
    }
    const text = label.toLowerCase();
    const index = text.indexOf(query);
    if (index >= 0) {
        return 100 - index;
    }
    let position = 0;
    for (const char of query) {
        position = text.indexOf(char, position);
        if (position < 0) {
            return 0;
        }
        position++;
    }
    return 10;
}

function renderPalette() {
    const query = palette.input.value.trim().toLowerCase();
    const groups = ["Toggles", "Environments", "Pages", "Actions"];
    palette.matches = palette.items
        .map(function (item) { return { item: item, score: paletteScore(item.label, query) }; })
        .filter(function (match) { return match.score > 0; })
        .sort(function (a, b) {
            return groups.indexOf(a.item.group) - groups.indexOf(b.item.group) || b.score - a.score;
        })
        .map(function (match) { return match.item; })
        // Without a query, keep the list short: everything but individual toggles
        .filter(function (item) { return query || item.group !== "Toggles"; })
        .slice(0, 50);
    palette.selected = Math.min(palette.selected, Math.max(palette.matches.length - 1, 0));

    palette.list.replaceChildren();
    if (!palette.matches.length) {
        const empty = document.createElement("li");
        empty.className = "cmdk-empty";
        empty.textContent = "No results";
        palette.list.appendChild(empty);
        return;
    }
    let currentGroup = null;
    palette.matches.forEach(function (item, index) {
        if (item.group !== currentGroup) {
            currentGroup = item.group;
            const heading = document.createElement("li");
            heading.className = "cmdk-group";
            heading.textContent = item.group;
            palette.list.appendChild(heading);
        }
        const row = document.createElement("li");
        row.className = "cmdk-item";
        row.setAttribute("role", "option");
        row.setAttribute("aria-selected", String(index === palette.selected));
        const label = document.createElement("span");
        label.className = item.mono ? "mono" : "";
        label.textContent = item.label;
        row.appendChild(label);
        if (item.hint) {
            const hint = document.createElement("span");
            hint.className = "faint small";
            hint.textContent = item.hint;
            row.appendChild(hint);
        }
        row.addEventListener("mousemove", function () {
            if (palette.selected !== index) {
                palette.selected = index;
                renderPalette();
            }
        });
        row.addEventListener("click", function () {
            runPaletteItem(item);
        });
        palette.list.appendChild(row);
    });
    const selected = palette.list.querySelector('[aria-selected="true"]');
    if (selected) {
        selected.scrollIntoView({ block: "nearest" });
    }
}

function runPaletteItem(item) {
    if (!item) {
        return;
    }
    palette.dialog.close();
    if (item.run) {
        item.run();
    } else {
        window.location.href = item.href;
    }
}

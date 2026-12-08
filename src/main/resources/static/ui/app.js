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
        "</div>"
};

const TYPE_LABELS = {
    "release": "Release",
    "experiment": "Experiment",
    "operational": "Operational",
    "kill-switch": "Kill switch",
    "permission": "Permission"
};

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
    feature: prepareFeature,
    features: function (list) {
        list.features.forEach(prepareFeature);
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
            if (value !== "") {
                body[key] = value;
            }
        });
        xhr.overrideMimeType("text/json");
        return JSON.stringify(body);
    },
    transformResponse: function (text, xhr, elt) {
        // Signed out or the access token expired: the hosted UI signs the user back in
        if (xhr.status === 401) {
            window.location.href = "/oidc/cognito/login";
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
    content.querySelectorAll("a[data-nav]").forEach(function (link) {
        const href = link.getAttribute("href");
        const path = window.location.pathname;
        if (href === path || (href === "/" && path === "/index.html") || (link.dataset.nav && path.startsWith(link.dataset.nav))) {
            link.classList.add("active");
        }
    });
});

function toggleTheme() {
    const next = document.documentElement.dataset.theme === "dark" ? "light" : "dark";
    document.documentElement.dataset.theme = next;
    localStorage.setItem("theme", next);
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

// Playground: evaluate toggles for a context through POST /api/admin/playground

const PG_STORAGE_KEY = "playground.request";
const PG_STANDARD_FIELDS = ["userId", "sessionId", "remoteAddress", "appName", "currentTime"];
const PG_STRATEGY_LABELS = {
    default: "Everyone",
    flexibleRollout: "Gradual rollout",
    userWithId: "User IDs",
    remoteAddress: "IP addresses",
    applicationHostname: "Host names"
};
const PG_REASONS = {
    ENVIRONMENT_DISABLED: "Off in this environment",
    NO_STRATEGIES: "On: no strategies",
    STRATEGY_MATCHED: "On",
    NO_STRATEGY_MATCHED: "Off: no strategy matched"
};

const pg = {
    form: document.getElementById("pg-form"),
    mode: "form",
    environments: [],
    feature: queryParam("feature"),
    lastRequest: null,
    lastResponse: null
};

// ---- Request <-> form <-> JSON ----

function emptyRequest() {
    return { environments: [], features: pg.feature ? [pg.feature] : [], context: { properties: {} } };
}

function readForm() {
    const form = pg.form;
    const context = {};
    PG_STANDARD_FIELDS.forEach(function (field) {
        const input = form.querySelector('[name="' + field + '"]');
        const value = field === "currentTime" ? fromLocalDateTime(input.value) : input.value.trim();
        if (value) {
            context[field] = value;
        }
    });
    context.properties = {};
    form.querySelectorAll(".pg-property").forEach(function (row) {
        const key = row.querySelector('[name="propertyKey"]').value.trim();
        if (key) {
            context.properties[key] = row.querySelector('[name="propertyValue"]').value;
        }
    });
    const checked = Array.from(form.querySelectorAll('[name="environment"]:checked')).map(function (input) { return input.value; });
    if (!checked.length) {
        throw new Error("Pick at least one environment");
    }
    return {
        // All checked means all, so new environments are picked up without editing the request
        environments: checked.length === pg.environments.length ? [] : checked,
        features: pg.feature ? [pg.feature] : [],
        context: context
    };
}

function writeForm(request) {
    const form = pg.form;
    const context = request.context || {};
    PG_STANDARD_FIELDS.forEach(function (field) {
        const input = form.querySelector('[name="' + field + '"]');
        input.value = field === "currentTime" ? toLocalDateTime(context[field]) : (context[field] || "");
    });
    const properties = document.getElementById("pg-properties");
    properties.replaceChildren();
    Object.keys(context.properties || {}).forEach(function (key) {
        addPropertyRow(key, context.properties[key]);
    });
    const selected = request.environments || [];
    form.querySelectorAll('[name="environment"]').forEach(function (input) {
        input.checked = !selected.length || selected.indexOf(input.value) >= 0;
    });
    setFeature((request.features || [])[0] || null);
}

// Accepts what people paste: numbers and booleans become strings, unknown context fields become properties
function normalizeRequest(raw) {
    if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
        throw new Error("The request must be a JSON object");
    }
    const source = raw.context && typeof raw.context === "object" ? raw.context : {};
    const context = { properties: {} };
    Object.keys(source).forEach(function (key) {
        const value = source[key];
        if (key === "properties" && value && typeof value === "object") {
            Object.keys(value).forEach(function (property) {
                if (value[property] !== null && value[property] !== undefined) {
                    context.properties[property] = String(value[property]);
                }
            });
        } else if (value !== null && value !== undefined && value !== "") {
            if (PG_STANDARD_FIELDS.indexOf(key) >= 0) {
                context[key] = String(value);
            } else if (key !== "environment") {
                context.properties[key] = typeof value === "object" ? JSON.stringify(value) : String(value);
            }
        }
    });
    return {
        environments: toStringList(raw.environments, "environments"),
        features: toStringList(raw.features, "features"),
        context: context
    };
}

function toStringList(value, name) {
    if (value === undefined || value === null) {
        return [];
    }
    if (!Array.isArray(value)) {
        throw new Error(name + " must be an array of names");
    }
    return value.map(String);
}

function currentRequest() {
    if (pg.mode === "json") {
        let raw;
        try {
            raw = JSON.parse(document.getElementById("pg-json").value || "{}");
        } catch (error) {
            throw new Error("Invalid JSON: " + error.message);
        }
        return normalizeRequest(raw);
    }
    return readForm();
}

function setMode(mode) {
    if (mode === pg.mode) {
        return;
    }
    try {
        const request = currentRequest();
        if (mode === "json") {
            document.getElementById("pg-json").value = JSON.stringify(request, null, 2);
        } else {
            writeForm(request);
        }
    } catch (error) {
        showError(error.message);
        return;
    }
    showError("");
    pg.mode = mode;
    pg.form.querySelectorAll("[data-mode]").forEach(function (tab) {
        tab.setAttribute("aria-selected", String(tab.dataset.mode === mode));
    });
    pg.form.querySelectorAll("[data-panel]").forEach(function (panel) {
        panel.hidden = panel.dataset.panel !== mode;
    });
}

function setFeature(name) {
    pg.feature = name;
    document.getElementById("pg-feature-filter").hidden = !name;
    document.getElementById("pg-feature-name").textContent = name || "";
}

// datetime-local has no offset: show instants in local time, send them as UTC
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

function addPropertyRow(key, value) {
    const row = document.createElement("div");
    row.className = "editor-row pg-property";
    row.innerHTML =
        '<input class="input mono" name="propertyKey" placeholder="name" aria-label="Property name" value="' + escapeHtml(key || "") + '">' +
        '<input class="input mono" name="propertyValue" placeholder="value" aria-label="Property value" value="' + escapeHtml(value || "") + '">' +
        '<button type="button" class="btn btn-ghost btn-icon btn-sm" data-action="remove-property" aria-label="Remove property" title="Remove">' +
        '<svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M18 6 6 18M6 6l12 12"/></svg>' +
        "</button>";
    document.getElementById("pg-properties").appendChild(row);
    return row;
}

function showError(message) {
    document.getElementById("pg-error").textContent = message;
}

// ---- Evaluate ----

function evaluate() {
    let request;
    try {
        request = currentRequest();
    } catch (error) {
        showError(error.message);
        return;
    }
    showError("");
    const submit = pg.form.querySelector('button[type="submit"]');
    submit.disabled = true;
    fetch("/api/admin/playground", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(request)
    }).then(function (response) {
        if (response.status === 401) {
            window.location.href = "/login.html";
            return null;
        }
        return response.text().then(function (text) {
            const data = parseJson(text);
            if (!response.ok) {
                showError((data && (data.detail || data.title)) || response.statusText);
                return null;
            }
            pg.lastRequest = request;
            // Kept as received: the table decorates its own copy
            pg.lastResponseText = JSON.stringify(data, null, 2);
            pg.lastResponse = data;
            try {
                localStorage.setItem(PG_STORAGE_KEY, JSON.stringify(request));
            } catch (e) {
                // Private windows may refuse storage; the playground works without it
            }
            renderResults();
            return null;
        });
    }).catch(function () {
        showError("Aether is unreachable");
    }).finally(function () {
        submit.disabled = false;
    });
}

function renderResults() {
    const response = pg.lastResponse;
    const context = pg.lastRequest.context;
    const environments = response.features.length ? response.features[0].environments.map(function (e) { return e.environment; }) : [];
    const features = response.features.map(function (feature) {
        feature.anyOn = feature.environments.some(function (e) { return e.enabled; });
        feature.environments.forEach(function (env) { prepareEvaluation(env, feature.name, context); });
        return feature;
    });
    document.getElementById("pg-table").innerHTML = renderTemplate("tpl-pg-results", { environments: environments, features: features });

    const on = features.filter(function (f) { return f.anyOn; }).length;
    document.getElementById("pg-summary").textContent =
        features.length + (features.length === 1 ? " toggle" : " toggles") + " · " + on + " on somewhere";
    // A single toggle is what the person came for: show why straight away
    if (features.length === 1) {
        document.querySelector(".pg-row").open = true;
    }
    applyFilter();
    renderRaw();
}

function prepareEvaluation(env, featureName, context) {
    env.feature = featureName;
    env.reasonText = PG_REASONS[env.reason] || env.reason;
    env.variantSourceText = env.variantSource === "STRATEGY" ? "from the matching strategy" : env.variantSource === "FEATURE" ? "from the toggle" : "";
    const decisive = env.strategies.find(function (s) { return s.enabled; });
    env.strategies.forEach(function (strategy, index) {
        strategy.label = (index + 1) + ". " + (PG_STRATEGY_LABELS[strategy.name] || strategy.name);
        strategy.decisive = strategy === decisive;
        strategy.parametersText = Object.keys(strategy.parameters).map(function (key) {
            return key + "=" + strategy.parameters[key];
        }).join(" · ");
        strategy.constraints = strategy.constraints.map(function (result) {
            const c = result.constraint;
            const values = c.values && c.values.length ? "[" + c.values.join(", ") + "]" : (c.value || "");
            return {
                matches: result.matches,
                text: c.contextName + " " + (c.inverted ? "NOT " : "") + c.operator + (c.caseInsensitive ? " (i) " : " ") + values,
                contextValue: contextValueOf(c.contextName, context, env.environment)
            };
        });
    });
}

function contextValueOf(field, context, environment) {
    if (field === "environment") {
        return environment;
    }
    if (field === "currentTime") {
        return context.currentTime || "now";
    }
    if (PG_STANDARD_FIELDS.indexOf(field) >= 0) {
        return context[field] || null;
    }
    const value = context.properties ? context.properties[field] : undefined;
    return value === undefined || value === "" ? null : value;
}

function renderRaw() {
    const request = pg.lastRequest;
    const raw = document.getElementById("pg-raw");
    raw.innerHTML =
        rawBlock("Request", "POST /api/admin/playground", JSON.stringify(request, null, 2)) +
        rawBlock("Response", "", pg.lastResponseText) +
        rawBlock("Same context on the frontend API", "Evaluated for the token's environment", frontendCurl(request.context));
}

function rawBlock(title, hint, text) {
    return '<div class="stack-sm">' +
        '<div class="block-head"><span class="label">' + escapeHtml(title) + "</span>" +
        (hint ? '<span class="faint small mono">' + escapeHtml(hint) + "</span>" : "") +
        '<span class="spacer"></span><button type="button" class="btn btn-sm" data-action="copy">Copy</button></div>' +
        '<pre class="code pg-code">' + escapeHtml(text) + "</pre></div>";
}

function frontendCurl(context) {
    const params = [];
    PG_STANDARD_FIELDS.forEach(function (field) {
        if (context[field]) {
            params.push(encodeURIComponent(field) + "=" + encodeURIComponent(context[field]));
        }
    });
    Object.keys(context.properties || {}).forEach(function (key) {
        params.push(encodeURIComponent("properties[" + key + "]") + "=" + encodeURIComponent(context.properties[key]));
    });
    const url = window.location.origin + "/api/frontend" + (params.length ? "?" + params.join("&") : "");
    return "curl -H 'Authorization: <frontend token>' \\\n  '" + url + "'";
}

function applyFilter() {
    const query = document.getElementById("pg-search").value.trim().toLowerCase();
    const onlyOn = document.getElementById("pg-only-on").checked;
    document.querySelectorAll(".pg-row").forEach(function (row) {
        row.hidden = (query && row.dataset.search.toLowerCase().indexOf(query) < 0) || (onlyOn && row.dataset.on !== "true");
    });
}

function setView(view) {
    document.querySelectorAll("[data-view]").forEach(function (tab) {
        tab.setAttribute("aria-selected", String(tab.dataset.view === view));
    });
    document.querySelectorAll("[data-view-panel]").forEach(function (panel) {
        panel.hidden = panel.dataset.viewPanel !== view;
    });
}

// ---- Wiring ----

function loadEnvironments() {
    return fetch("/api/admin/environments").then(function (response) {
        if (response.status === 401) {
            window.location.href = "/login.html";
        }
        return response.ok ? response.json() : [];
    }).then(function (environments) {
        pg.environments = environments.map(function (e) { return e.name; });
        document.getElementById("pg-environments").innerHTML = pg.environments.map(function (name) {
            return '<label class="check pg-env-option"><input type="checkbox" name="environment" value="' + escapeHtml(name) + '" checked> ' +
                '<span class="mono">' + escapeHtml(name) + "</span></label>";
        }).join("");
    });
}

function storedRequest() {
    try {
        const stored = localStorage.getItem(PG_STORAGE_KEY);
        return stored ? normalizeRequest(JSON.parse(stored)) : null;
    } catch (e) {
        return null;
    }
}

pg.form.addEventListener("submit", function (event) {
    event.preventDefault();
    evaluate();
});

pg.form.addEventListener("keydown", function (event) {
    if (event.key === "Enter" && (event.metaKey || event.ctrlKey)) {
        event.preventDefault();
        evaluate();
    }
});

pg.form.addEventListener("click", function (event) {
    const target = event.target.closest("[data-mode], [data-action]");
    if (!target) {
        return;
    }
    if (target.dataset.mode) {
        setMode(target.dataset.mode);
    } else if (target.dataset.action === "add-property") {
        addPropertyRow("", "").querySelector("input").focus();
    } else if (target.dataset.action === "remove-property") {
        target.closest(".pg-property").remove();
    } else if (target.dataset.action === "all-features") {
        setFeature(null);
    } else if (target.dataset.action === "reset") {
        const request = emptyRequest();
        writeForm(request);
        document.getElementById("pg-json").value = JSON.stringify(request, null, 2);
        showError("");
    }
});

document.querySelector(".pg-results").addEventListener("click", function (event) {
    const tab = event.target.closest("[data-view]");
    if (tab) {
        setView(tab.dataset.view);
    }
    const copy = event.target.closest('[data-action="copy"]');
    if (copy) {
        copyText(copy, copy.closest(".stack-sm").querySelector("pre").textContent);
    }
});

document.getElementById("pg-search").addEventListener("input", applyFilter);
document.getElementById("pg-only-on").addEventListener("change", applyFilter);
document.getElementById("pg-shortcut").textContent = /Mac|iPhone|iPad/.test(navigator.userAgent) ? "⌘↵" : "Ctrl ↵";

loadEnvironments().then(function () {
    const feature = pg.feature;
    const request = storedRequest() || emptyRequest();
    // A toggle in the URL wins over the remembered one
    request.features = feature ? [feature] : request.features;
    writeForm(request);
    if (!document.getElementById("pg-properties").children.length) {
        addPropertyRow("", "");
    }
    evaluate();
});

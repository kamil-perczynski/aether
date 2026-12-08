// Playground: evaluate toggles for a context through POST /api/admin/playground

const PG_STORAGE_KEY = "playground.request";
const PG_STANDARD_FIELDS = ["userId", "sessionId", "remoteAddress", "appName", "currentTime"];
const PG_REASONS = {
    ENVIRONMENT_DISABLED: "Off in this environment",
    NO_STRATEGIES: "On: no strategies",
    STRATEGY_MATCHED: "On",
    NO_STRATEGY_MATCHED: "Off: no strategy matched"
};

// Accepts what people paste: numbers and booleans become strings, unknown context fields become properties
function normalizePlaygroundRequest(raw) {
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
        environments: toNameList(raw.environments, "environments"),
        features: toNameList(raw.features, "features"),
        context: context
    };
}

function toNameList(value, name) {
    if (value === undefined || value === null) {
        return [];
    }
    if (!Array.isArray(value)) {
        throw new Error(name + " must be an array of names");
    }
    return value.map(String);
}

function contextValueOf(field, context, environment) {
    if (field === "environment") {
        return environment;
    }
    if (field === "currentTime") {
        return context.currentTime || "now";
    }
    const value = PG_STANDARD_FIELDS.indexOf(field) >= 0 ? context[field] : (context.properties || {})[field];
    return value === undefined || value === "" ? null : value;
}

// Display model for one toggle; the raw response stays untouched for the Raw tab
function toPlaygroundRow(feature, context) {
    return {
        name: feature.name,
        anyOn: feature.environments.some(function (e) { return e.enabled; }),
        environments: feature.environments.map(function (env) {
            const decisive = env.strategies.find(function (s) { return s.enabled; });
            return {
                environment: env.environment,
                enabled: env.enabled,
                reasonText: PG_REASONS[env.reason] || env.reason,
                variant: env.variant,
                variantSourceText: env.variantSource === "STRATEGY" ? "from the matching strategy" : env.variantSource === "FEATURE" ? "from the toggle" : "",
                strategies: env.strategies.map(function (strategy, index) {
                    return {
                        id: strategy.id,
                        label: (index + 1) + ". " + strategyLabel(strategy.name),
                        title: strategy.title,
                        enabled: strategy.enabled,
                        disabled: strategy.disabled,
                        decisive: strategy === decisive,
                        parametersMatch: strategy.parametersMatch,
                        parametersText: Object.keys(strategy.parameters).map(function (key) {
                            return key + "=" + strategy.parameters[key];
                        }).join(" · "),
                        constraints: strategy.constraints.map(function (result) {
                            const c = result.constraint;
                            const values = c.values && c.values.length ? "[" + c.values.join(", ") + "]" : (c.value || "");
                            return {
                                matches: result.matches,
                                text: c.contextName + " " + (c.inverted ? "NOT " : "") + c.operator + (c.caseInsensitive ? " (i) " : " ") + values,
                                contextValue: contextValueOf(c.contextName, context, env.environment)
                            };
                        })
                    };
                })
            };
        })
    };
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

document.addEventListener("alpine:init", function () {
    Alpine.data("playground", function () {
        return {
            mode: "form",
            view: "table",
            allEnvironments: [],
            selected: [],
            feature: null,
            fields: { userId: "", sessionId: "", remoteAddress: "", appName: "", currentTime: "" },
            properties: [],
            json: "",
            error: "",
            loading: false,
            search: "",
            onlyOn: false,
            lastRequest: null,
            responseText: "",
            rows: [],
            shortcut: /Mac|iPhone|iPad/.test(navigator.userAgent) ? "⌘↵" : "Ctrl ↵",

            init() {
                fetch("/api/admin/environments").then((response) => {
                    if (response.status === 401) {
                        window.location.href = "/login.html";
                    }
                    return response.ok ? response.json() : [];
                }).then((environments) => {
                    this.allEnvironments = environments.map(function (e) { return e.name; });
                    const request = this.storedRequest() || this.emptyRequest();
                    // A toggle in the URL wins over the remembered one
                    request.features = queryParam("feature") ? [queryParam("feature")] : request.features;
                    this.writeForm(request);
                    if (!this.properties.length) {
                        this.properties.push({ key: "", value: "" });
                    }
                    this.evaluate();
                });
            },

            emptyRequest() {
                return { environments: [], features: this.feature ? [this.feature] : [], context: { properties: {} } };
            },

            storedRequest() {
                try {
                    const stored = localStorage.getItem(PG_STORAGE_KEY);
                    return stored ? normalizePlaygroundRequest(JSON.parse(stored)) : null;
                } catch (e) {
                    return null;
                }
            },

            readForm() {
                if (!this.selected.length) {
                    throw new Error("Pick at least one environment");
                }
                const context = { properties: {} };
                PG_STANDARD_FIELDS.forEach((field) => {
                    const value = field === "currentTime" ? fromLocalDateTime(this.fields.currentTime) : this.fields[field].trim();
                    if (value) {
                        context[field] = value;
                    }
                });
                this.properties.forEach(function (property) {
                    if (property.key.trim()) {
                        context.properties[property.key.trim()] = property.value;
                    }
                });
                return {
                    // All selected means all, so new environments are picked up without editing the request
                    environments: this.selected.length === this.allEnvironments.length ? [] : this.selected.slice(),
                    features: this.feature ? [this.feature] : [],
                    context: context
                };
            },

            writeForm(request) {
                const context = request.context || {};
                PG_STANDARD_FIELDS.forEach((field) => {
                    this.fields[field] = field === "currentTime" ? toLocalDateTime(context[field]) : (context[field] || "");
                });
                const properties = context.properties || {};
                this.properties = Object.keys(properties).map(function (key) { return { key: key, value: properties[key] }; });
                this.selected = request.environments && request.environments.length ? request.environments.slice() : this.allEnvironments.slice();
                this.feature = (request.features || [])[0] || null;
            },

            currentRequest() {
                if (this.mode === "form") {
                    return this.readForm();
                }
                let raw;
                try {
                    raw = JSON.parse(this.json || "{}");
                } catch (error) {
                    throw new Error("Invalid JSON: " + error.message);
                }
                return normalizePlaygroundRequest(raw);
            },

            setMode(mode) {
                if (mode === this.mode) {
                    return;
                }
                try {
                    const request = this.currentRequest();
                    if (mode === "json") {
                        this.json = JSON.stringify(request, null, 2);
                    } else {
                        this.writeForm(request);
                    }
                } catch (error) {
                    this.error = error.message;
                    return;
                }
                this.error = "";
                this.mode = mode;
            },

            reset() {
                const request = this.emptyRequest();
                this.writeForm(request);
                this.properties.push({ key: "", value: "" });
                this.json = JSON.stringify(request, null, 2);
                this.error = "";
            },

            evaluate() {
                let request;
                try {
                    request = this.currentRequest();
                } catch (error) {
                    this.error = error.message;
                    return;
                }
                this.error = "";
                this.loading = true;
                sendJson("POST", "/api/admin/playground", request).then((response) => {
                    this.lastRequest = request;
                    this.responseText = JSON.stringify(response, null, 2);
                    this.rows = response.features.map(function (feature) { return toPlaygroundRow(feature, request.context); });
                    try {
                        localStorage.setItem(PG_STORAGE_KEY, JSON.stringify(request));
                    } catch (e) {
                        // Private windows may refuse storage; the playground works without it
                    }
                }).catch((problem) => {
                    this.error = (problem && (problem.detail || problem.title)) || "Aether is unreachable";
                }).finally(() => {
                    this.loading = false;
                });
            },

            columns() {
                return this.rows.length ? this.rows[0].environments.map(function (e) { return e.environment; }) : [];
            },

            visibleRows() {
                const query = this.search.trim().toLowerCase();
                return this.rows.filter((row) => (!query || row.name.toLowerCase().indexOf(query) >= 0) && (!this.onlyOn || row.anyOn));
            },

            summary() {
                if (!this.lastRequest) {
                    return "";
                }
                const on = this.rows.filter(function (r) { return r.anyOn; }).length;
                return this.rows.length + (this.rows.length === 1 ? " toggle" : " toggles") + " · " + on + " on somewhere";
            },

            raw() {
                if (!this.lastRequest) {
                    return [];
                }
                return [
                    { title: "Request", hint: "POST /api/admin/playground", text: JSON.stringify(this.lastRequest, null, 2) },
                    { title: "Response", hint: "", text: this.responseText },
                    { title: "Same context on the frontend API", hint: "Evaluated for the token's environment", text: frontendCurl(this.lastRequest.context) }
                ];
            }
        };
    });
});

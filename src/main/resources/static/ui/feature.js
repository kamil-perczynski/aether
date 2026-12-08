// Feature page: strategies and variants per environment. The page renders with Mustache; the editors are Alpine components.

const LIST_PARAMETERS = {
    userWithId: { key: "userIds", label: "User IDs", placeholder: "alice, bob" },
    remoteAddress: { key: "IPs", label: "IP addresses", placeholder: "10.0.0.1, 192.168.0.0/16" },
    applicationHostname: { key: "hostNames", label: "Host names", placeholder: "web-1, web-2" }
};

const OPERATOR_LABELS = {
    IN: "is one of",
    NOT_IN: "is not one of",
    STR_CONTAINS: "contains",
    STR_STARTS_WITH: "starts with",
    STR_ENDS_WITH: "ends with",
    NUM_EQ: "=",
    NUM_GT: ">",
    NUM_GTE: "≥",
    NUM_LT: "<",
    NUM_LTE: "≤",
    DATE_AFTER: "is after",
    DATE_BEFORE: "is before",
    SEMVER_EQ: "version =",
    SEMVER_GT: "version >",
    SEMVER_LT: "version <"
};

const VARIANT_COLORS = 6;
const TOTAL_WEIGHT = 1000;

let currentFeature = null;
let currentMe = { permissions: [] };

// The page loads once permissions are known, so read-only environments render read-only from the start.
// htmx attaches its triggers on DOMContentLoaded, so the event must not fire before that.
const domReady = new Promise(function (resolve) {
    if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", resolve);
    } else {
        resolve();
    }
});

Promise.all([loadMe(), domReady]).then(function (results) {
    currentMe = results[0];
    htmx.trigger(document.body, "permissions-ready");
});

preparers.feature = function (feature) {
    currentFeature = JSON.parse(JSON.stringify(feature));
    prepareFeature(feature);
    feature.canWriteAny = canWriteAny(currentMe);
    feature.canArchive = hasPermission(currentMe, "feature:write");
    feature.canReadAudit = hasPermission(currentMe, "audit:read");
    feature.unused = isUnused(feature);
    feature.lastEvaluated = timeAgo(feature.lastEvaluatedAt);
    feature.encodedName = encodeURIComponent(feature.name);
    feature.environments.forEach(function (env) {
        env.canWrite = canWriteIn(currentMe, env.name);
        env.strategies.forEach(function (strategy, index) {
            strategy.env = env.name;
            strategy.feature = feature.name;
            strategy.canWrite = env.canWrite;
            strategy.label = strategyLabel(strategy.name);
            strategy.detail = strategyDetail(strategy, feature.name);
            strategy.rollout = strategy.name === "flexibleRollout" ? strategy.parameters.rollout : null;
            strategy.constraintItems = strategy.constraints.map(constraintItem);
            strategy.variantItems = decorateVariants(strategy.variants);
        });
        env.variantItems = decorateVariants(env.variants);
        env.hasVariants = env.variants.length > 0;
        env.hasStrategies = env.strategies.length > 0;
        env.stickiness = env.variants.length ? env.variants[0].stickiness : null;
        Object.assign(env, environmentState(env));
    });
    return feature;
};

function strategyDetail(strategy, featureName) {
    const p = strategy.parameters;
    if (strategy.name === "flexibleRollout") {
        const parts = [];
        if (p.stickiness && p.stickiness !== "default") {
            parts.push("sticky on " + p.stickiness);
        }
        if (p.groupId && p.groupId !== featureName) {
            parts.push("group " + p.groupId);
        }
        return parts.join(" · ");
    }
    const list = LIST_PARAMETERS[strategy.name];
    return list ? splitList(p[list.key]).join(", ") : "";
}

function constraintItem(constraint) {
    let values;
    if (isMultiValue(constraint.operator)) {
        values = constraint.values || [];
    } else if (isDate(constraint.operator)) {
        values = [formatDateTime(constraint.value)];
    } else {
        values = [constraint.value];
    }
    return {
        field: constraint.contextName,
        operator: (constraint.inverted ? "not " : "") + OPERATOR_LABELS[constraint.operator] + (constraint.caseInsensitive ? " (any case)" : ""),
        values: values
    };
}

function environmentState(env) {
    if (!env.enabled) {
        return { stateLabel: "Off", stateClass: "" };
    }
    if (env.strategies.length && !env.strategies.some(function (s) { return !s.disabled; })) {
        return { stateLabel: "Off: all strategies inactive", stateClass: "badge-warning" };
    }
    return { stateLabel: "On", stateClass: "badge-success" };
}

function decorateVariants(variants) {
    return variants.map(function (variant, index) {
        return {
            name: variant.name,
            weight: variant.weight,
            percent: formatPercent(variant.weight),
            fixed: variant.weightType === "fix",
            color: "v" + (index % VARIANT_COLORS),
            payloadType: variant.payload ? variant.payload.type : null,
            payloadValue: variant.payload ? variant.payload.value : null,
            overrideTexts: (variant.overrides || []).map(function (o) { return o.contextName + " = " + o.values.join(", "); })
        };
    });
}

function formatPercent(weight) {
    return (Math.round(weight) / 10).toString() + "%";
}

function formatDateTime(value) {
    const date = new Date(value);
    return isNaN(date) ? value : date.toLocaleString(undefined, { year: "numeric", month: "short", day: "numeric", hour: "2-digit", minute: "2-digit" });
}

function isMultiValue(operator) {
    return operator === "IN" || operator === "NOT_IN" || operator.indexOf("STR_") === 0;
}

function isDate(operator) {
    return operator.indexOf("DATE_") === 0;
}

function renderFeature(feature) {
    const target = document.getElementById("feature");
    target.innerHTML = renderTemplate("tpl-feature", preparers.feature(feature));
    htmx.process(target);
}

function featureUrl(env) {
    return "/api/admin/features/" + encodeURIComponent(currentFeature.name) + "/environments/" + encodeURIComponent(env);
}

function environmentOf(env) {
    return currentFeature.environments.find(function (e) { return e.name === env; });
}

preparers.usage = function (usage) {
    usage.environments.forEach(function (env) {
        env.total24h = formatCount(env.last24h.yes + env.last24h.no);
        env.yes24h = formatCount(env.last24h.yes);
        env.total7d = formatCount(env.last7d.yes + env.last7d.no);
        env.yesShare7d = env.last7d.yes + env.last7d.no ? Math.round(100 * env.last7d.yes / (env.last7d.yes + env.last7d.no)) + "% on" : "";
        env.variants = Object.keys(env.variants7d).map(function (name) { return { name: name, count: formatCount(env.variants7d[name]) }; });
        env.lastEvaluated = timeAgo(env.lastEvaluatedAt);
    });
    usage.apps.forEach(function (app) { app.lastSeenText = timeAgo(app.lastSeen); });
    usage.hasApps = usage.apps.length > 0;
    return usage;
};

preparers.history = function (page) {
    page.events.forEach(prepareAuditEvent);
    page.empty = page.events.length === 0;
    page.auditUrl = "/audit.html?targetType=FEATURE&target=" + encodeURIComponent(currentFeature.name);
    return page;
};

function formatCount(value) {
    return value >= 1000000 ? (value / 1000000).toFixed(1) + "M" : value >= 1000 ? (value / 1000).toFixed(1) + "k" : String(value);
}

function openFeatureEditor() {
    window.dispatchEvent(new CustomEvent("feature-editor"));
}

// Called from the Mustache-rendered page; the Alpine dialogs listen for these
function openStrategyEditor(env, strategyId) {
    window.dispatchEvent(new CustomEvent("strategy-editor", { detail: { env: env, strategyId: strategyId || null } }));
}

function openVariantsEditor(env) {
    window.dispatchEvent(new CustomEvent("variants-editor", { detail: { env: env } }));
}

// ---- Form rows <-> API ----

function toConstraintRow(constraint) {
    return {
        contextName: constraint.contextName,
        operator: constraint.operator,
        valuesText: (constraint.values || []).join(", "),
        value: isDate(constraint.operator) ? "" : (constraint.value || ""),
        dateTime: isDate(constraint.operator) ? toLocalDateTime(constraint.value) : "",
        inverted: !!constraint.inverted,
        caseInsensitive: !!constraint.caseInsensitive
    };
}

function fromConstraintRow(row) {
    const constraint = {
        contextName: row.contextName.trim(),
        operator: row.operator,
        inverted: row.inverted,
        caseInsensitive: row.operator.indexOf("STR_") === 0 && row.caseInsensitive
    };
    if (isMultiValue(row.operator)) {
        constraint.values = splitList(row.valuesText);
    } else if (isDate(row.operator)) {
        constraint.value = fromLocalDateTime(row.dateTime);
    } else {
        constraint.value = row.value.trim();
    }
    return constraint;
}

function toVariantRow(variant) {
    return {
        name: variant.name,
        weightType: variant.weightType,
        percent: variant.weightType === "fix" ? variant.weight / 10 : "",
        payloadType: variant.payload ? variant.payload.type : "",
        payloadValue: variant.payload ? variant.payload.value : "",
        overrides: (variant.overrides || []).map(function (o) {
            return { contextName: o.contextName, valuesText: o.values.join(", ") };
        })
    };
}

function fromVariantRow(row, stickiness) {
    const variant = { name: row.name.trim(), weightType: row.weightType, stickiness: stickiness.trim() || "default" };
    if (row.weightType === "fix") {
        variant.weight = Math.round(Number(row.percent || 0) * 10);
    }
    if (row.payloadType) {
        variant.payload = { type: row.payloadType, value: row.payloadValue };
    }
    const overrides = row.overrides
        .map(function (o) { return { contextName: o.contextName.trim(), values: splitList(o.valuesText) }; })
        .filter(function (o) { return o.contextName && o.values.length; });
    if (overrides.length) {
        variant.overrides = overrides;
    }
    return variant;
}

// Mirrors the server: fixed weights stay, the first variable variants take the remainder
function previewWeights(rows) {
    const fixed = rows.reduce(function (sum, r) { return sum + (r.weightType === "fix" ? Math.round(Number(r.percent || 0) * 10) : 0); }, 0);
    const variable = rows.filter(function (r) { return r.weightType !== "fix"; }).length;
    const share = variable ? Math.floor((TOTAL_WEIGHT - fixed) / variable) : 0;
    let remainder = variable ? (TOTAL_WEIGHT - fixed) % variable : 0;
    return {
        valid: variable ? fixed <= TOTAL_WEIGHT : fixed === TOTAL_WEIGHT,
        fixed: fixed,
        variable: variable,
        weights: rows.map(function (r) {
            return r.weightType === "fix" ? Math.round(Number(r.percent || 0) * 10) : share + (remainder-- > 0 ? 1 : 0);
        })
    };
}

// ---- Alpine components ----

// Shared by both editors: the variant rows, their weights and the save plumbing
function variantEditing() {
    return {
        variants: [],
        variantStickiness: "default",
        // Unleash supports overrides on toggle variants only
        withOverrides: false,
        saving: false,
        problem: null,

        addVariant() {
            this.variants.push({ name: "", weightType: "variable", percent: "", payloadType: "", payloadValue: "", overrides: [] });
            this.$nextTick(() => {
                const inputs = this.$root.querySelectorAll('[data-variant-name]');
                inputs[inputs.length - 1].focus();
            });
        },

        weightPlaceholder(index) {
            return Math.max(previewWeights(this.variants).weights[index], 0) / 10;
        },

        weightSummary() {
            const preview = previewWeights(this.variants);
            if (preview.valid) {
                return { valid: true, text: "Total 100%" };
            }
            return {
                valid: false,
                text: "Fixed weights add up to " + preview.fixed / 10 + "%" +
                    (preview.variable ? ": more than 100%" : ": they must add up to 100%")
            };
        },

        submit(request) {
            this.saving = true;
            this.problem = null;
            request().then((feature) => {
                this.$root.close();
                renderFeature(feature);
            }).catch((problem) => {
                this.problem = problem || { title: "Request failed" };
            }).finally(() => {
                this.saving = false;
            });
        },

        validationText() {
            return this.problem && this.problem.validation ? JSON.stringify(this.problem.validation, null, 2) : "";
        }
    };
}

document.addEventListener("alpine:init", function () {
    // Both dialogs share the variant rows markup; copy it in before Alpine walks the page
    document.querySelectorAll("[data-include]").forEach(function (slot) {
        slot.replaceWith(document.getElementById(slot.dataset.include).content.cloneNode(true));
    });

    Alpine.data("strategyEditor", function () {
        return Object.assign(variantEditing(), {
            types: STRATEGY_TYPES,
            env: "",
            strategyId: null,
            name: "flexibleRollout",
            title: "",
            rollout: 50,
            stickiness: "default",
            groupId: "",
            list: "",
            constraints: [],
            active: true,

            open(detail) {
                const existing = detail.strategyId
                    ? environmentOf(detail.env).strategies.find(function (s) { return s.id === detail.strategyId; })
                    : null;
                const p = existing ? existing.parameters : {};
                this.env = detail.env;
                this.strategyId = existing ? existing.id : null;
                this.name = existing ? existing.name : "flexibleRollout";
                this.title = existing ? existing.title || "" : "";
                this.rollout = p.rollout !== undefined ? Number(p.rollout) : 50;
                this.stickiness = p.stickiness || "default";
                this.groupId = p.groupId || "";
                this.list = LIST_PARAMETERS[this.name] ? splitList(p[LIST_PARAMETERS[this.name].key]).join(", ") : "";
                this.constraints = existing ? existing.constraints.map(toConstraintRow) : [];
                this.variants = existing ? existing.variants.map(toVariantRow) : [];
                this.variantStickiness = existing && existing.variants.length ? existing.variants[0].stickiness : "default";
                this.active = existing ? !existing.disabled : true;
                this.problem = null;
                this.$root.showModal();
            },

            listParameter() {
                return LIST_PARAMETERS[this.name] || null;
            },

            addConstraint() {
                this.constraints.push({ contextName: "", operator: "IN", valuesText: "", value: "", dateTime: "", inverted: false, caseInsensitive: false });
            },

            valuePlaceholder(operator) {
                return operator.indexOf("SEMVER_") === 0 ? "1.2.3" : "42";
            },

            save() {
                const parameters = {};
                if (this.name === "flexibleRollout") {
                    parameters.rollout = String(this.rollout);
                    parameters.stickiness = this.stickiness.trim() || "default";
                    parameters.groupId = this.groupId.trim() || currentFeature.name;
                } else if (this.listParameter()) {
                    parameters[this.listParameter().key] = splitList(this.list).join(",");
                }
                const body = {
                    name: this.name,
                    title: this.title.trim() || undefined,
                    parameters: parameters,
                    constraints: this.constraints.map(fromConstraintRow),
                    variants: this.variants.map((row) => fromVariantRow(row, this.variantStickiness)),
                    disabled: !this.active
                };
                const url = featureUrl(this.env) + "/strategies";
                this.submit(() => this.strategyId
                    ? sendJson("PUT", url + "/" + this.strategyId, body)
                    : sendJson("POST", url, body));
            }
        });
    });

    Alpine.data("featureEditor", function () {
        return {
            types: TYPE_LABELS,
            description: "",
            type: "release",
            stale: false,
            impressionData: false,
            saving: false,
            problem: null,

            open() {
                this.description = currentFeature.description || "";
                this.type = currentFeature.type;
                this.stale = currentFeature.stale;
                this.impressionData = currentFeature.impressionData;
                this.problem = null;
                this.$root.showModal();
            },

            save() {
                this.saving = true;
                this.problem = null;
                const body = { description: this.description, type: this.type, stale: this.stale, impressionData: this.impressionData };
                sendJson("PATCH", "/api/admin/features/" + encodeURIComponent(currentFeature.name), body).then((feature) => {
                    this.$root.close();
                    renderFeature(feature);
                }).catch((problem) => {
                    this.problem = problem || { title: "Request failed" };
                }).finally(() => {
                    this.saving = false;
                });
            },

            validationText() {
                return this.problem && this.problem.validation ? JSON.stringify(this.problem.validation, null, 2) : "";
            }
        };
    });

    Alpine.data("variantsEditor", function () {
        return Object.assign(variantEditing(), {
            env: "",
            withOverrides: true,

            open(detail) {
                const state = environmentOf(detail.env);
                this.env = detail.env;
                this.variants = state.variants.map(toVariantRow);
                this.variantStickiness = state.variants.length ? state.variants[0].stickiness : "default";
                this.problem = null;
                this.$root.showModal();
                if (!this.variants.length) {
                    this.addVariant();
                }
            },

            save() {
                const variants = this.variants.map((row) => fromVariantRow(row, this.variantStickiness));
                this.submit(() => sendJson("PUT", featureUrl(this.env) + "/variants", { variants: variants }));
            }
        });
    });
});

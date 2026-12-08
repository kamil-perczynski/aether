// Feature page: strategies and variants per environment, with their editors

const STRATEGY_TYPES = [
    { name: "flexibleRollout", label: "Gradual rollout", description: "A share of users, sticky per user or session" },
    { name: "default", label: "Everyone", description: "Everyone who passes the constraints" },
    { name: "userWithId", label: "User IDs", description: "Only the listed users" },
    { name: "remoteAddress", label: "IP addresses", description: "Callers from listed IPs or CIDR ranges" },
    { name: "applicationHostname", label: "Host names", description: "SDKs running on the listed hosts" }
];

const LIST_PARAMETERS = {
    userWithId: { key: "userIds", label: "User IDs", placeholder: "alice, bob" },
    remoteAddress: { key: "IPs", label: "IP addresses", placeholder: "10.0.0.1, 192.168.0.0/16" },
    applicationHostname: { key: "hostNames", label: "Host names", placeholder: "web-1, web-2" }
};

const OPERATORS = [
    { group: "Lists", items: [["IN", "is one of"], ["NOT_IN", "is not one of"]] },
    { group: "Text", items: [["STR_CONTAINS", "contains"], ["STR_STARTS_WITH", "starts with"], ["STR_ENDS_WITH", "ends with"]] },
    { group: "Numbers", items: [["NUM_EQ", "="], ["NUM_GT", ">"], ["NUM_GTE", "≥"], ["NUM_LT", "<"], ["NUM_LTE", "≤"]] },
    { group: "Dates", items: [["DATE_AFTER", "is after"], ["DATE_BEFORE", "is before"]] },
    { group: "Versions", items: [["SEMVER_EQ", "version ="], ["SEMVER_GT", "version >"], ["SEMVER_LT", "version <"]] }
];

const OPERATOR_LABELS = {};
OPERATORS.forEach(function (group) {
    group.items.forEach(function (item) { OPERATOR_LABELS[item[0]] = item[1]; });
});

const CONTEXT_FIELDS = ["userId", "sessionId", "remoteAddress", "appName", "environment", "currentTime"];
const STICKINESS_OPTIONS = ["default", "userId", "sessionId", "random"];
const PAYLOAD_TYPES = ["string", "json", "csv", "number"];
const VARIANT_COLORS = 6;
const TOTAL_WEIGHT = 1000;

let currentFeature = null;

preparers.feature = function (feature) {
    currentFeature = JSON.parse(JSON.stringify(feature));
    prepareFeature(feature);
    feature.environments.forEach(function (env) {
        env.strategies.forEach(function (strategy, index) {
            strategy.env = env.name;
            strategy.feature = feature.name;
            strategy.position = index + 1;
            strategy.notFirst = index > 0;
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

function strategyLabel(name) {
    const type = STRATEGY_TYPES.find(function (t) { return t.name === name; });
    return type ? type.label : name;
}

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
    } else if (constraint.operator.indexOf("DATE_") === 0) {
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
            stickiness: variant.stickiness,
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

function splitList(text) {
    return String(text || "").split(/[,\n]/).map(function (v) { return v.trim(); }).filter(Boolean);
}

function isMultiValue(operator) {
    return operator === "IN" || operator === "NOT_IN" || operator.indexOf("STR_") === 0;
}

function renderFeature(feature) {
    const target = document.getElementById("feature");
    target.innerHTML = renderTemplate("tpl-feature", preparers.feature(feature));
    htmx.process(target);
}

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

function featureUrl(env) {
    return "/api/admin/features/" + encodeURIComponent(currentFeature.name) + "/environments/" + encodeURIComponent(env);
}

function environmentOf(env) {
    return currentFeature.environments.find(function (e) { return e.name === env; });
}

// ---- Dialog scaffolding ----

function openEditorDialog(title, bodyHtml, saveLabel, onSave) {
    const dialog = document.createElement("dialog");
    dialog.className = "dialog dialog-wide";
    dialog.innerHTML =
        '<form method="dialog" novalidate>' +
        '<div class="card-header"><h2 class="card-title">' + title + '</h2><span class="spacer"></span>' +
        '<button type="button" class="btn btn-ghost btn-icon btn-sm" data-action="close" aria-label="Close">' +
        '<svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M18 6 6 18M6 6l12 12"/></svg>' +
        "</button></div>" +
        '<div class="card-body editor-body">' + bodyHtml + '<div class="editor-error"></div></div>' +
        '<div class="card-footer">' +
        '<button type="button" class="btn" data-action="close">Cancel</button>' +
        '<button type="submit" class="btn btn-primary">' + escapeHtml(saveLabel) + "</button>" +
        "</div></form>";
    document.body.appendChild(dialog);

    const form = dialog.querySelector("form");
    dialog.addEventListener("click", function (event) {
        if (event.target.closest('[data-action="close"]')) {
            dialog.close();
        }
    });
    dialog.addEventListener("close", function () { dialog.remove(); });
    form.addEventListener("submit", function (event) {
        event.preventDefault();
        const submit = form.querySelector('button[type="submit"]');
        const error = dialog.querySelector(".editor-error");
        error.replaceChildren();
        submit.disabled = true;
        submit.insertAdjacentHTML("afterbegin", '<span class="spinner"></span>');
        onSave(form).then(function (feature) {
            dialog.close();
            renderFeature(feature);
        }).catch(function (problem) {
            error.innerHTML = renderTemplate("tpl-error", Object.assign({}, problem, problem && problem.validation
                ? { validationJson: JSON.stringify(problem.validation, null, 2) }
                : {}));
        }).finally(function () {
            submit.disabled = false;
            submit.querySelectorAll(".spinner").forEach(function (s) { s.remove(); });
        });
    });
    dialog.showModal();
    return dialog;
}

function options(values, selected, labels) {
    return values.map(function (value) {
        return '<option value="' + escapeHtml(value) + '"' + (value === selected ? " selected" : "") + ">" +
            escapeHtml(labels ? labels[value] || value : value) + "</option>";
    }).join("");
}

function contextFieldList() {
    return '<datalist id="context-fields">' + CONTEXT_FIELDS.map(function (f) { return '<option value="' + f + '">'; }).join("") + "</datalist>" +
        '<datalist id="stickiness-fields">' + STICKINESS_OPTIONS.map(function (f) { return '<option value="' + f + '">'; }).join("") + "</datalist>";
}

// ---- Strategy editor ----

function openStrategyEditor(env, strategyId) {
    const existing = strategyId ? environmentOf(env).strategies.find(function (s) { return s.id === strategyId; }) : null;
    const strategy = existing || {
        name: "flexibleRollout",
        title: "",
        parameters: { rollout: "50", stickiness: "default", groupId: currentFeature.name },
        constraints: [],
        variants: [],
        disabled: false
    };

    const typePicker = STRATEGY_TYPES.map(function (type) {
        return '<label class="type-option" title="' + escapeHtml(type.description) + '">' +
            '<input type="radio" name="strategy" value="' + type.name + '"' + (type.name === strategy.name ? " checked" : "") + ">" +
            "<span>" + type.label + "</span>" +
            "</label>";
    }).join("");

    const body =
        contextFieldList() +
        '<div class="type-picker">' + typePicker + "</div>" +
        '<div class="strategy-parameters"></div>' +
        '<label class="field"><span class="label">Title <span class="faint">(optional)</span></span>' +
        '<input class="input" name="title" maxlength="200" value="' + escapeHtml(strategy.title || "") + '"></label>' +
        '<section class="editor-section">' +
        '<div class="section-head"><p class="label">Constraints</p>' + tip("All must match for the strategy to apply.") +
        '<span class="spacer"></span><button type="button" class="btn btn-sm" data-action="add-constraint">Add</button></div>' +
        '<div class="constraint-rows"></div></section>' +
        '<section class="editor-section">' +
        '<div class="section-head"><p class="label">Variants</p>' + tip("Used instead of the toggle's variants when this strategy matches.") +
        '<span class="spacer"></span><button type="button" class="btn btn-sm" data-action="add-variant">Add</button></div>' +
        '<div class="variant-editor"></div></section>' +
        '<label class="check"><input type="checkbox" name="active"' + (strategy.disabled ? "" : " checked") + "> Active</label>";

    const dialog = openEditorDialog(
        (existing ? "Edit strategy" : "Add strategy") + ' <span class="faint">in</span> <span class="mono">' + escapeHtml(env) + "</span>",
        body,
        existing ? "Save strategy" : "Add strategy",
        function (form) {
            const payload = readStrategy(form);
            return existing
                ? sendJson("PUT", featureUrl(env) + "/strategies/" + existing.id, payload)
                : sendJson("POST", featureUrl(env) + "/strategies", payload);
        }
    );

    const parameters = dialog.querySelector(".strategy-parameters");
    function renderParameters(name) {
        parameters.innerHTML = strategyParametersHtml(name, name === strategy.name ? strategy.parameters : {});
        wireRollout(parameters);
    }
    renderParameters(strategy.name);
    dialog.querySelectorAll('input[name="strategy"]').forEach(function (radio) {
        radio.addEventListener("change", function () { renderParameters(radio.value); });
    });

    const constraintRows = dialog.querySelector(".constraint-rows");
    strategy.constraints.forEach(function (c) { addConstraintRow(constraintRows, c); });
    dialog.querySelector('[data-action="add-constraint"]').addEventListener("click", function () {
        addConstraintRow(constraintRows, { contextName: "", operator: "IN", values: [], inverted: false, caseInsensitive: false });
    });

    mountVariantEditor(dialog.querySelector(".variant-editor"), dialog.querySelector('[data-action="add-variant"]'), strategy.variants, false);
}

function strategyParametersHtml(name, params) {
    if (name === "flexibleRollout") {
        const rollout = params.rollout !== undefined ? params.rollout : "50";
        return '<div class="field"><span class="label">Rollout</span>' +
            '<div class="rollout-input"><input type="range" name="rollout" min="0" max="100" step="1" value="' + escapeHtml(rollout) + '">' +
            '<output class="rollout-value mono">' + escapeHtml(rollout) + "%</output></div></div>" +
            '<div class="form-grid">' +
            '<label class="field"><span class="label">Stickiness ' + tip("Context field that keeps a user in or out. default: userId, then sessionId, then random.") + "</span>" +
            '<input class="input mono" name="stickiness" list="stickiness-fields" value="' + escapeHtml(params.stickiness || "default") + '"></label>' +
            '<label class="field"><span class="label">Group ID ' + tip("Toggles with the same group and rollout reach the same users.") + "</span>" +
            '<input class="input mono" name="groupId" placeholder="' + escapeHtml(currentFeature.name) + '" value="' + escapeHtml(params.groupId || "") + '"></label>' +
            "</div>";
    }
    const list = LIST_PARAMETERS[name];
    if (list) {
        return '<label class="field"><span class="label">' + list.label + " " + tip("Comma or newline separated.") + "</span>" +
            '<textarea class="input textarea mono" name="list" rows="3" placeholder="' + list.placeholder + '">' +
            escapeHtml(splitList(params[list.key]).join(", ")) + "</textarea></label>";
    }
    return "";
}

function wireRollout(container) {
    const range = container.querySelector('input[name="rollout"]');
    if (range) {
        range.addEventListener("input", function () {
            container.querySelector(".rollout-value").textContent = range.value + "%";
        });
    }
}

function readStrategy(form) {
    const name = form.querySelector('input[name="strategy"]:checked').value;
    const parameters = {};
    if (name === "flexibleRollout") {
        parameters.rollout = form.querySelector('input[name="rollout"]').value;
        parameters.stickiness = form.querySelector('input[name="stickiness"]').value.trim() || "default";
        parameters.groupId = form.querySelector('input[name="groupId"]').value.trim() || currentFeature.name;
    } else if (LIST_PARAMETERS[name]) {
        parameters[LIST_PARAMETERS[name].key] = splitList(form.querySelector('textarea[name="list"]').value).join(",");
    }
    return {
        name: name,
        title: form.querySelector('input[name="title"]').value.trim() || undefined,
        parameters: parameters,
        constraints: readConstraints(form.querySelector(".constraint-rows")),
        variants: readVariants(form.querySelector(".variant-editor")),
        disabled: !form.querySelector('input[name="active"]').checked
    };
}

// ---- Constraints ----

function addConstraintRow(container, constraint) {
    const operatorOptions = OPERATORS.map(function (group) {
        return '<optgroup label="' + group.group + '">' + group.items.map(function (item) {
            return '<option value="' + item[0] + '"' + (item[0] === constraint.operator ? " selected" : "") + ">" + item[1] + "</option>";
        }).join("") + "</optgroup>";
    }).join("");

    const row = document.createElement("div");
    row.className = "editor-row constraint-row";
    row.innerHTML =
        '<input class="input mono" name="contextName" list="context-fields" placeholder="field, e.g. country" value="' + escapeHtml(constraint.contextName) + '" aria-label="Context field">' +
        '<select class="input select" name="operator" aria-label="Operator">' + operatorOptions + "</select>" +
        '<span class="constraint-value"></span>' +
        '<label class="check check-sm" title="Negate the result"><input type="checkbox" name="inverted"' + (constraint.inverted ? " checked" : "") + "> NOT</label>" +
        '<label class="check check-sm case-toggle" title="Ignore case"><input type="checkbox" name="caseInsensitive"' + (constraint.caseInsensitive ? " checked" : "") + "> Aa</label>" +
        removeButton("Remove constraint");
    container.appendChild(row);

    const operator = row.querySelector('[name="operator"]');
    function renderValue(initial) {
        const op = operator.value;
        const slot = row.querySelector(".constraint-value");
        row.querySelector(".case-toggle").hidden = op.indexOf("STR_") !== 0;
        if (isMultiValue(op)) {
            slot.innerHTML = '<input class="input mono" name="values" placeholder="values, comma separated" aria-label="Values" value="' +
                escapeHtml((initial.values || []).join(", ")) + '">';
        } else if (op.indexOf("DATE_") === 0) {
            slot.innerHTML = '<input class="input" type="datetime-local" name="value" aria-label="Date and time" value="' + escapeHtml(toLocalInput(initial.value)) + '">';
        } else {
            const placeholder = op.indexOf("SEMVER_") === 0 ? "1.2.3" : "42";
            slot.innerHTML = '<input class="input mono" name="value" placeholder="' + placeholder + '" aria-label="Value" value="' + escapeHtml(initial.value || "") + '">';
        }
    }
    renderValue(constraint);
    operator.addEventListener("change", function () { renderValue({}); });
    row.querySelector('[data-action="remove"]').addEventListener("click", function () {
        row.remove();
    });
}

function readConstraints(container) {
    return Array.from(container.querySelectorAll(".constraint-row")).map(function (row) {
        const operator = row.querySelector('[name="operator"]').value;
        const constraint = {
            contextName: row.querySelector('[name="contextName"]').value.trim(),
            operator: operator,
            inverted: row.querySelector('[name="inverted"]').checked,
            caseInsensitive: operator.indexOf("STR_") === 0 && row.querySelector('[name="caseInsensitive"]').checked
        };
        if (isMultiValue(operator)) {
            constraint.values = splitList(row.querySelector('[name="values"]').value);
        } else {
            const input = row.querySelector('[name="value"]');
            constraint.value = input.type === "datetime-local" ? fromLocalInput(input.value) : input.value.trim();
        }
        return constraint;
    });
}

// datetime-local has no offset: show stored instants in local time and send them back as UTC
function toLocalInput(value) {
    const date = value ? new Date(value) : null;
    if (!date || isNaN(date)) {
        return "";
    }
    const local = new Date(date.getTime() - date.getTimezoneOffset() * 60000);
    return local.toISOString().slice(0, 16);
}

function fromLocalInput(value) {
    return value ? new Date(value).toISOString() : "";
}

// ---- Variants ----

function mountVariantEditor(container, addButton, variants, withOverrides) {
    const stickiness = variants.length ? variants[0].stickiness : "default";
    container.innerHTML =
        '<div class="variant-rows"></div>' +
        '<div class="variant-footer">' +
        '<label class="field variant-stickiness"><span class="label">Stickiness ' + tip("Context field that keeps a user on the same variant. default: userId, sessionId, then remoteAddress.") + "</span>" +
        '<input class="input input-sm mono" name="variantStickiness" list="stickiness-fields" value="' + escapeHtml(stickiness) + '"></label>' +
        '<div class="variant-total hint"></div>' +
        "</div>";
    const rows = container.querySelector(".variant-rows");
    variants.forEach(function (v) { addVariantRow(container, v, withOverrides); });
    addButton.addEventListener("click", function () {
        addVariantRow(container, { name: "", weightType: "variable", overrides: [] }, withOverrides);
        rows.lastElementChild.querySelector('[name="name"]').focus();
    });
    container.addEventListener("input", function () { updateVariantPreview(container); });
    container.addEventListener("change", function () { updateVariantPreview(container); });
    updateVariantPreview(container);
}

function addVariantRow(container, variant, withOverrides) {
    const rows = container.querySelector(".variant-rows");
    const fixed = variant.weightType === "fix";
    const row = document.createElement("div");
    row.className = "variant-row";
    row.innerHTML =
        '<div class="editor-row variant-main">' +
        '<span class="swatch"></span>' +
        '<input class="input mono" name="name" placeholder="name, e.g. blue" maxlength="100" value="' + escapeHtml(variant.name) + '" aria-label="Variant name">' +
        '<select class="input select" name="weightType" aria-label="Weight">' +
        '<option value="variable"' + (fixed ? "" : " selected") + ">Auto</option>" +
        '<option value="fix"' + (fixed ? " selected" : "") + ">Fixed</option></select>" +
        '<span class="weight-input"><input class="input mono" name="weight" type="number" min="0" max="100" step="0.1" aria-label="Weight percent" value="' +
        (fixed ? variant.weight / 10 : "") + '"><span class="faint">%</span></span>' +
        '<select class="input select" name="payloadType" aria-label="Payload type">' +
        '<option value="">No payload</option>' + options(PAYLOAD_TYPES, variant.payload ? variant.payload.type : "") + "</select>" +
        removeButton("Remove variant") +
        "</div>" +
        '<textarea class="input textarea mono payload-value" name="payloadValue" rows="2" placeholder="payload" aria-label="Payload">' +
        escapeHtml(variant.payload ? variant.payload.value : "") + "</textarea>" +
        (withOverrides
            ? '<div class="override-rows"></div><button type="button" class="link small add-override">Pin users to this variant</button>'
            : "");
    rows.appendChild(row);

    if (withOverrides) {
        const overrides = row.querySelector(".override-rows");
        (variant.overrides || []).forEach(function (o) { addOverrideRow(overrides, o); });
        row.querySelector(".add-override").addEventListener("click", function () {
            addOverrideRow(overrides, { contextName: "userId", values: [] });
        });
    }
    row.querySelector('[data-action="remove"]').addEventListener("click", function () {
        row.remove();
        updateVariantPreview(container);
    });
    updateVariantPreview(container);
}

function addOverrideRow(container, override) {
    const row = document.createElement("div");
    row.className = "editor-row override-row";
    row.innerHTML =
        '<input class="input input-sm mono" name="overrideField" list="context-fields" value="' + escapeHtml(override.contextName) + '" aria-label="Override field">' +
        '<span class="faint small">in</span>' +
        '<input class="input input-sm mono" name="overrideValues" placeholder="values, comma separated" value="' + escapeHtml(override.values.join(", ")) + '" aria-label="Override values">' +
        removeButton("Remove override");
    container.appendChild(row);
    row.querySelector('[data-action="remove"]').addEventListener("click", function () { row.remove(); });
}

// Mirrors the server: fixed weights stay, the first variable variants take the remainder
function previewWeights(rows) {
    const fixedTotal = rows.reduce(function (sum, r) { return sum + (r.weightType === "fix" ? r.weight : 0); }, 0);
    const variable = rows.filter(function (r) { return r.weightType !== "fix"; }).length;
    const share = variable ? Math.floor((TOTAL_WEIGHT - fixedTotal) / variable) : 0;
    let remainder = variable ? (TOTAL_WEIGHT - fixedTotal) % variable : 0;
    return {
        fixedTotal: fixedTotal,
        variable: variable,
        weights: rows.map(function (r) {
            if (r.weightType === "fix") {
                return r.weight;
            }
            return share + (remainder-- > 0 ? 1 : 0);
        })
    };
}

function readVariantRows(container) {
    return Array.from(container.querySelectorAll(".variant-row")).map(function (row) {
        const weightType = row.querySelector('[name="weightType"]').value;
        return {
            row: row,
            weightType: weightType,
            weight: weightType === "fix" ? Math.round(Number(row.querySelector('[name="weight"]').value || 0) * 10) : 0
        };
    });
}

function updateVariantPreview(container) {
    const rows = readVariantRows(container);
    const preview = previewWeights(rows);
    rows.forEach(function (r, index) {
        r.row.querySelector(".swatch").className = "swatch v" + (index % VARIANT_COLORS);
        const weight = r.row.querySelector('[name="weight"]');
        weight.disabled = r.weightType !== "fix";
        if (r.weightType !== "fix") {
            weight.value = "";
            weight.placeholder = (Math.max(preview.weights[index], 0) / 10).toString();
        }
        r.row.querySelector(".payload-value").hidden = !r.row.querySelector('[name="payloadType"]').value;
    });
    container.querySelector(".variant-footer").hidden = rows.length === 0;
    const total = container.querySelector(".variant-total");
    if (!rows.length) {
        return;
    }
    const valid = preview.variable ? preview.fixedTotal < TOTAL_WEIGHT : preview.fixedTotal === TOTAL_WEIGHT;
    total.textContent = valid ? "Total 100%" : "Fixed weights add up to " + (preview.fixedTotal / 10) + "%" +
        (preview.variable ? ": nothing left for the even split" : ": they must add up to 100%");
    total.classList.toggle("text-danger", !valid);
}

function readVariants(container) {
    const stickiness = container.querySelector('[name="variantStickiness"]');
    return readVariantRows(container).map(function (r) {
        const row = r.row;
        const payloadType = row.querySelector('[name="payloadType"]').value;
        const variant = {
            name: row.querySelector('[name="name"]').value.trim(),
            weightType: r.weightType,
            stickiness: (stickiness && stickiness.value.trim()) || "default"
        };
        if (r.weightType === "fix") {
            variant.weight = r.weight;
        }
        if (payloadType) {
            variant.payload = { type: payloadType, value: row.querySelector('[name="payloadValue"]').value };
        }
        const overrides = Array.from(row.querySelectorAll(".override-row")).map(function (o) {
            return {
                contextName: o.querySelector('[name="overrideField"]').value.trim(),
                values: splitList(o.querySelector('[name="overrideValues"]').value)
            };
        }).filter(function (o) { return o.contextName && o.values.length; });
        if (overrides.length) {
            variant.overrides = overrides;
        }
        return variant;
    });
}

function openVariantsEditor(env) {
    const state = environmentOf(env);
    const body =
        contextFieldList() +
        '<div class="section-head"><p class="label">Variants</p>' +
        tip("Which version a user gets: picked by weight, sticky per user. A matching strategy's own variants take precedence.") +
        '<span class="spacer"></span><button type="button" class="btn btn-sm" data-action="add-variant">Add</button></div>' +
        '<div class="variant-editor"></div>';
    const dialog = openEditorDialog(
        'Variants <span class="faint">in</span> <span class="mono">' + escapeHtml(env) + "</span>",
        body,
        "Save variants",
        function (form) {
            return sendJson("PUT", featureUrl(env) + "/variants", { variants: readVariants(form.querySelector(".variant-editor")) });
        }
    );
    mountVariantEditor(dialog.querySelector(".variant-editor"), dialog.querySelector('[data-action="add-variant"]'), state.variants, true);
    if (!state.variants.length) {
        dialog.querySelector('[data-action="add-variant"]').click();
    }
}

// ---- Small helpers ----

function removeButton(label) {
    return '<button type="button" class="btn btn-ghost btn-icon btn-sm" data-action="remove" aria-label="' + label + '" title="' + label + '">' +
        '<svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M18 6 6 18M6 6l12 12"/></svg>' +
        "</button>";
}

function tip(text) {
    return '<span class="info" tabindex="0" data-tip="' + escapeHtml(text) + '">?</span>';
}

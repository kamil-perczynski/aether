// Audit log page: filters live in the URL so a filtered view can be shared

document.addEventListener("alpine:init", function () {
    Alpine.data("auditLog", function () {
        return {
            filters: { targetType: "", target: "", environment: "", actor: "" },
            events: [],
            nextBefore: null,
            loading: false,
            selected: null,

            init() {
                const params = new URLSearchParams(window.location.search);
                Object.keys(this.filters).forEach((key) => { this.filters[key] = params.get(key) || ""; });
                this.load(null);
            },

            search() {
                const params = new URLSearchParams();
                Object.keys(this.filters).forEach((key) => {
                    if (this.filters[key].trim()) {
                        params.set(key, this.filters[key].trim());
                    }
                });
                history.replaceState(null, "", "/audit.html" + (params.toString() ? "?" + params : ""));
                this.events = [];
                this.selected = null;
                this.load(null);
            },

            clear() {
                this.filters = { targetType: "", target: "", environment: "", actor: "" };
                this.search();
            },

            loadMore() {
                this.load(this.nextBefore);
            },

            load(before) {
                const params = new URLSearchParams({ limit: "50" });
                Object.keys(this.filters).forEach((key) => {
                    if (this.filters[key].trim()) {
                        params.set(key, this.filters[key].trim());
                    }
                });
                if (before) {
                    params.set("before", before);
                }
                this.loading = true;
                fetch("/api/admin/audit?" + params).then((response) => {
                    if (response.status === 401) {
                        window.location.href = "/login.html";
                    }
                    return response.text().then((text) => ({ ok: response.ok, data: parseJson(text) }));
                }).then((result) => {
                    if (!result.ok) {
                        toast((result.data && (result.data.detail || result.data.title)) || "Couldn't load the audit log");
                        return;
                    }
                    this.events = this.events.concat(result.data.events.map(prepareAuditEvent));
                    this.nextBefore = result.data.nextBefore || null;
                }).finally(() => {
                    this.loading = false;
                });
            }
        };
    });
});

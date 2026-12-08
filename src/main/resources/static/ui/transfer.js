// Export and import in Unleash's format, from the toggles page

document.addEventListener("alpine:init", function () {
    Alpine.data("featureTransfer", function () {
        return {
            environments: [],
            importable: [],
            canExport: false,
            canImport: false,
            exportEnvironment: "",
            importEnvironment: "",
            fileName: "",
            text: "",
            report: null,
            problem: null,
            busy: false,

            init() {
                Promise.all([
                    fetch("/api/admin/environments").then((r) => (r.ok ? r.json() : [])),
                    loadMe()
                ]).then(([environments, me]) => {
                    this.environments = environments.map((e) => e.name);
                    // feature:import covers every environment; feature:import:<environment> one of them
                    this.importable = this.environments.filter((name) =>
                        hasPermission(me, "feature:import") || hasPermission(me, "feature:import:" + name));
                    this.canExport = hasPermission(me, "feature:export");
                    this.canImport = this.importable.length > 0;
                    this.exportEnvironment = this.environments[0] || "";
                    this.importEnvironment = this.importable[0] || "";
                });
            },

            openExport() {
                this.$refs.exportDialog.showModal();
            },

            openImport() {
                this.fileName = "";
                this.text = "";
                this.report = null;
                this.problem = null;
                this.$refs.importDialog.showModal();
            },

            download() {
                this.busy = true;
                fetch("/api/admin/features-batch/export", {
                    method: "POST",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify({ environment: this.exportEnvironment, downloadFile: true })
                }).then((response) => {
                    if (!response.ok) {
                        throw new Error("Export failed: " + response.status);
                    }
                    const disposition = response.headers.get("Content-Disposition") || "";
                    const match = disposition.match(/filename="?([^";]+)"?/);
                    return response.blob().then((blob) => ({ blob: blob, name: match ? match[1] : "export.json" }));
                }).then((file) => {
                    const link = document.createElement("a");
                    link.href = URL.createObjectURL(file.blob);
                    link.download = file.name;
                    link.click();
                    URL.revokeObjectURL(link.href);
                    this.$refs.exportDialog.close();
                }).catch((error) => toast(error.message)).finally(() => { this.busy = false; });
            },

            readFile(event) {
                const file = event.target.files[0];
                if (!file) {
                    return;
                }
                this.fileName = file.name;
                file.text().then((text) => {
                    this.text = text;
                    this.report = null;
                });
            },

            body() {
                return { project: "default", environment: this.importEnvironment, data: JSON.parse(this.text) };
            },

            check() {
                this.send("/api/admin/features-batch/validate", (report) => { this.report = report; });
            },

            apply() {
                this.send("/api/admin/features-batch/import", (report) => {
                    this.$refs.importDialog.close();
                    toast("Imported " + (report.created.length + report.updated.length) + " toggles into " + this.importEnvironment);
                    htmx.trigger(document.body, "flags-created");
                    htmx.trigger(document.body, "flags-changed");
                });
            },

            send(url, onSuccess) {
                let body;
                try {
                    body = this.body();
                } catch (error) {
                    this.problem = { title: "Not valid JSON", detail: error.message };
                    return;
                }
                this.busy = true;
                this.problem = null;
                sendJson("POST", url, body).then(onSuccess).catch((problem) => {
                    this.problem = problem || { title: "Request failed" };
                }).finally(() => { this.busy = false; });
            },

            canApply() {
                return this.report && !this.report.errors.length && !this.busy;
            },

            validationText() {
                return this.problem && this.problem.validation ? JSON.stringify(this.problem.validation, null, 2) : "";
            }
        };
    });
});

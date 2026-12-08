// Permissions playground: evaluates a comma-separated list of OIDC groups against the configured permissions

document.addEventListener("alpine:init", function () {
    Alpine.data("permissionsPlayground", function () {
        return {
            groupsText: "",
            myGroups: "",
            matrix: null,
            error: "",

            init() {
                loadMe().then((me) => {
                    this.myGroups = (me.groups || []).join(", ");
                    this.groupsText = this.myGroups;
                    this.evaluate();
                });
            },

            selected() {
                return this.groupsText.split(",").map((g) => g.trim()).filter(Boolean);
            },

            useMine() {
                this.groupsText = this.myGroups;
                this.evaluate();
            },

            toggleGroup(group) {
                const groups = this.selected();
                const next = groups.includes(group) ? groups.filter((g) => g !== group) : groups.concat(group);
                this.groupsText = next.join(", ");
                this.evaluate();
            },

            unknownGroups() {
                return this.matrix ? this.matrix.groups.filter((g) => !g.configured).map((g) => g.name) : [];
            },

            cellFor(action, environment) {
                return action.cells.find((cell) => cell.environment === environment);
            },

            allowedCount(environment) {
                return this.matrix.environmentActions.filter((action) => this.cellFor(action, environment).allowed).length;
            },

            viaText(cell) {
                return cell.via + (cell.viaGroups.length ? " · " + cell.viaGroups.join(", ") : "");
            },

            describe(cell) {
                return cell.allowed ? this.viaText(cell) : cell.requires;
            },

            explain(cell) {
                return cell.allowed
                    ? "Allowed by " + cell.via + " from " + cell.viaGroups.join(", ")
                    : "Needs " + cell.requires;
            },

            evaluate() {
                sendJson("POST", "/api/admin/permissions/evaluate", { groups: this.selected() }).then((matrix) => {
                    this.matrix = matrix;
                    this.error = "";
                }).catch((problem) => {
                    this.error = (problem && (problem.detail || problem.title)) || "Couldn't evaluate the groups";
                });
            }
        };
    });
});

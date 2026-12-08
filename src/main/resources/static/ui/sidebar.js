// Sidebar, rendered while the page parses so it is there on the first paint instead of popping in after a fetch

const SIDEBAR_HTML = `
<aside class="sidebar">
    <a href="/" class="brand">
        <svg class="brand-mark" viewBox="113 112 286 213" aria-hidden="true"><use href="/ui/img/logo-mark.svg#mark"/></svg>
        <svg class="brand-text" viewBox="129 338 252 65" role="img" aria-label="Aether"><use href="/ui/img/logo-text.svg#text"/></svg>
    </a>

    <button type="button" class="btn cmdk-trigger" onclick="openCommandPalette()" aria-label="Search">
        <span class="row" style="gap: 8px">
            <svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
            <span class="cmdk-trigger-label">Search…</span>
        </span>
        <kbd>⌘K</kbd>
    </button>

    <nav class="nav">
        <div class="nav-section">
            <p class="nav-section-title">Toggles</p>
            <a data-nav="/feature" href="/">
                <svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="6" width="20" height="12" rx="6"/><circle cx="16" cy="12" r="2.5"/></svg>
                Feature toggles
            </a>
            <a data-nav href="/playground.html">
                <svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M10 2v7.5L4.5 19A2 2 0 0 0 6.2 22h11.6a2 2 0 0 0 1.7-3L14 9.5V2"/><path d="M8.5 2h7M7 16h10"/></svg>
                Playground
            </a>
            <a data-nav href="/audit.html">
                <svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 8v4l3 2"/><circle cx="12" cy="12" r="9"/></svg>
                Audit log
            </a>
            <a href="/swagger-ui.html">
                <svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M4 4.5A2.5 2.5 0 0 1 6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5z"/><path d="M8 7h8M8 11h6"/></svg>
                API docs
            </a>
        </div>
        <!-- Shown per link to users holding its permission; the API enforces the same checks -->
        <div class="nav-section nav-admin" hidden>
            <p class="nav-section-title">Admin</p>
            <a data-permission="environment:write" hidden data-nav href="/environments.html">
                <svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="m12 2 10 5-10 5L2 7z"/><path d="m2 17 10 5 10-5"/><path d="m2 12 10 5 10-5"/></svg>
                Environments
            </a>
            <a data-permission="api-token:read" hidden data-nav href="/tokens.html">
                <svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="7.5" cy="15.5" r="5.5"/><path d="m21 2-9.6 9.6M15.5 7.5l3 3L22 7l-3-3"/></svg>
                API tokens
            </a>
            <a data-permission="permission:read" hidden data-nav href="/permissions.html">
                <svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/><path d="m9 12 2 2 4-4"/></svg>
                Permissions
            </a>
        </div>
    </nav>

    <div class="sidebar-footer">
        <button type="button" class="nav-button" onclick="toggleTheme()">
            <svg class="icon icon-sun" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41"/></svg>
            <svg class="icon icon-moon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z"/></svg>
            <span class="nav-button-label">Switch theme</span>
        </button>
        <div class="user-menu-slot"></div>
    </div>
</aside>
`;

const ME_STORAGE_KEY = "aether.me";

// Called from an inline script where the sidebar belongs; the cached user lets the menu and admin links render at once
function renderSidebar() {
    const script = document.currentScript;
    script.insertAdjacentHTML("beforebegin", SIDEBAR_HTML);
    const sidebar = script.previousElementSibling;
    const cached = cachedMe();
    decorateSidebar(sidebar, cached);
    loadMe().then(function (me) {
        if (!me.id || JSON.stringify(me) === JSON.stringify(cached)) {
            return;
        }
        storeMe(me);
        decorateSidebar(sidebar, me);
    });
}

function decorateSidebar(sidebar, me) {
    const mac = /Mac|iPhone|iPad/.test(navigator.userAgent);
    sidebar.querySelectorAll(".cmdk-trigger kbd").forEach(function (kbd) {
        kbd.textContent = mac ? "⌘K" : "Ctrl K";
    });
    const path = window.location.pathname;
    sidebar.querySelectorAll("a[data-nav]").forEach(function (link) {
        const href = link.getAttribute("href");
        const active = href === path || (href === "/" && path === "/index.html") || (link.dataset.nav && path.startsWith(link.dataset.nav));
        link.classList.toggle("active", Boolean(active));
    });
    if (!me) {
        return;
    }
    sidebar.querySelectorAll("a[data-permission]").forEach(function (link) {
        link.hidden = !hasPermission(me, link.dataset.permission);
    });
    sidebar.querySelectorAll(".nav-admin").forEach(function (section) {
        section.hidden = !section.querySelector("a[data-permission]:not([hidden])");
    });
    sidebar.querySelector(".user-menu-slot").innerHTML = renderTemplate("tpl-user-menu", preparers.me(Object.assign({}, me)));
}

function cachedMe() {
    try {
        const stored = sessionStorage.getItem(ME_STORAGE_KEY);
        return stored ? JSON.parse(stored) : null;
    } catch (e) {
        return null;
    }
}

function storeMe(me) {
    try {
        sessionStorage.setItem(ME_STORAGE_KEY, JSON.stringify(me));
    } catch (e) {
        // Private windows may refuse storage; the sidebar then waits for /api/me on every page
    }
}

function forgetMe() {
    try {
        sessionStorage.removeItem(ME_STORAGE_KEY);
    } catch (e) {
        // Nothing stored
    }
}

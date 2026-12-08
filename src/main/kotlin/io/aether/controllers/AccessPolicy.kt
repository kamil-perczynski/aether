package io.aether.controllers

/** How a granted permission satisfies an action; the API checks and the permissions playground both read these. */
sealed interface Requirement {
    /** The granted permission that satisfies this, or null when none does. */
    fun grantedBy(permissions: Set<String>, environment: String?): String?
}

data class Exact(val permission: String) : Requirement {
    override fun grantedBy(permissions: Set<String>, environment: String?): String? {
        return permission.takeIf { it in permissions }
    }
}

/** The permission for all environments, or `<permission>:<environment>` for the one in question. */
data class InEnvironment(val permission: String) : Requirement {
    override fun grantedBy(permissions: Set<String>, environment: String?): String? {
        return permission.takeIf { it in permissions }
            ?: environment?.let { "$permission:$it" }?.takeIf { it in permissions }
    }
}

/** The permission for all environments, or for any single one. */
data class InAnyEnvironment(val permission: String) : Requirement {
    override fun grantedBy(permissions: Set<String>, environment: String?): String? {
        return permission.takeIf { it in permissions }
            ?: permissions.sorted().firstOrNull { it.startsWith("$permission:") }
    }
}

enum class AccessAction(val label: String, val requirement: Requirement, val perEnvironment: Boolean) {
    SWITCH_TOGGLES("Turn toggles on and off", InEnvironment(FEATURE_WRITE), true),
    EDIT_STRATEGIES("Change strategies and variants", InEnvironment(FEATURE_WRITE), true),
    IMPORT("Import Unleash exports", InEnvironment(FEATURE_IMPORT), true),
    READ_TOGGLES("See toggles, usage and the playground", Exact(FEATURE_READ), false),
    CREATE_TOGGLES("Create toggles and edit their details", InAnyEnvironment(FEATURE_WRITE), false),
    ARCHIVE_TOGGLES("Archive, restore and delete toggles", Exact(FEATURE_WRITE), false),
    EXPORT("Export toggles", Exact(FEATURE_EXPORT), false),
    READ_AUDIT("Read the audit log", Exact(AUDIT_READ), false),
    READ_ENVIRONMENTS("See environments", Exact(ENVIRONMENT_READ), false),
    WRITE_ENVIRONMENTS("Create, change and delete environments", Exact(ENVIRONMENT_WRITE), false),
    READ_API_TOKENS("See API tokens", Exact(API_TOKEN_READ), false),
    WRITE_API_TOKENS("Create and revoke API tokens", Exact(API_TOKEN_WRITE), false),
    READ_PERMISSIONS("Use the permissions playground", Exact(PERMISSION_READ), false),
    CLEAR_CACHES("Clear caches", Exact(CACHE_CLEAR), false),
}

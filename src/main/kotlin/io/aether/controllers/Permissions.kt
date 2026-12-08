package io.aether.controllers

const val FEATURE_READ = "feature:read"

/** All environments; `feature:write:<environment>` grants a single one. */
const val FEATURE_WRITE = "feature:write"
const val ENVIRONMENT_READ = "environment:read"
const val ENVIRONMENT_WRITE = "environment:write"
const val API_TOKEN_READ = "api-token:read"
const val API_TOKEN_WRITE = "api-token:write"
const val AUDIT_READ = "audit:read"
const val CACHE_CLEAR = "cache:clear"
const val FEATURE_EXPORT = "feature:export"
const val PERMISSION_READ = "permission:read"

/** All environments; `feature:import:<environment>` grants a single one. */
const val FEATURE_IMPORT = "feature:import"

fun featureWriteIn(environment: String): String {
    return "$FEATURE_WRITE:$environment"
}

fun featureImportIn(environment: String): String {
    return "$FEATURE_IMPORT:$environment"
}

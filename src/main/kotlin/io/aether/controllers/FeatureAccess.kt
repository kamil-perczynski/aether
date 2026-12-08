package io.aether.controllers

import io.github.ktor_batterypack.authz.Auth
import io.github.ktor_batterypack.authz.PermissionChecker
import io.github.ktor_batterypack.authz.PermissionDeniedException
import org.koin.core.annotation.Singleton

/** Checks for toggle changes, where write and import permissions can be scoped to one environment. */
@Singleton
class FeatureAccess(private val permissionChecker: PermissionChecker) {

    fun canWriteIn(auth: Auth, environment: String): Boolean {
        return permissionChecker.hasPermission(auth, FEATURE_WRITE) || permissionChecker.hasPermission(auth, featureWriteIn(environment))
    }

    fun checkWriteIn(auth: Auth, environment: String) {
        if (!canWriteIn(auth, environment)) {
            throw PermissionDeniedException(featureWriteIn(environment))
        }
    }

    // Importing is its own permission: an import rewrites many toggles at once, unlike everyday edits
    fun checkImportIn(auth: Auth, environment: String) {
        if (!permissionChecker.hasPermission(auth, FEATURE_IMPORT) && !permissionChecker.hasPermission(auth, featureImportIn(environment))) {
            throw PermissionDeniedException(featureImportIn(environment))
        }
    }

    // Creating and describing a toggle changes no environment, so any write permission is enough
    fun checkWriteAny(auth: Auth) {
        val granted = permissionChecker.findPermissions(auth)
        if (granted.none { it == FEATURE_WRITE || it.startsWith("$FEATURE_WRITE:") }) {
            throw PermissionDeniedException(FEATURE_WRITE)
        }
    }
}

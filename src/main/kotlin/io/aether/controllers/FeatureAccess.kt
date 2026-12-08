package io.aether.controllers

import io.github.ktor_batterypack.authz.Auth
import io.github.ktor_batterypack.authz.PermissionChecker
import io.github.ktor_batterypack.authz.PermissionDeniedException
import org.koin.core.annotation.Singleton

/** Checks for toggle changes, where write and import permissions can be scoped to one environment. */
@Singleton
class FeatureAccess(private val permissionChecker: PermissionChecker) {

    fun canWriteIn(auth: Auth, environment: String): Boolean {
        return allows(auth, AccessAction.SWITCH_TOGGLES, environment)
    }

    fun checkWriteIn(auth: Auth, environment: String) {
        if (!canWriteIn(auth, environment)) {
            throw PermissionDeniedException(featureWriteIn(environment))
        }
    }

    // Importing is its own permission: an import rewrites many toggles at once, unlike everyday edits
    fun checkImportIn(auth: Auth, environment: String) {
        if (!allows(auth, AccessAction.IMPORT, environment)) {
            throw PermissionDeniedException(featureImportIn(environment))
        }
    }

    // Creating and describing a toggle changes no environment, so any write permission is enough
    fun checkWriteAny(auth: Auth) {
        if (!allows(auth, AccessAction.CREATE_TOGGLES, null)) {
            throw PermissionDeniedException(FEATURE_WRITE)
        }
    }

    private fun allows(auth: Auth, action: AccessAction, environment: String?): Boolean {
        return action.requirement.grantedBy(permissionChecker.findPermissions(auth), environment) != null
    }
}

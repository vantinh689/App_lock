package com.kidguard.app.core.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Protects VaultGuard's own Dashboard, Settings, and Intruder Gallery from unauthorized access
 * when someone else is holding an unlocked phone. Automatically revokes admin access when
 * VaultGuard moves to background or the screen turns off.
 */
@Singleton
class VaultAdminSessionManager @Inject constructor() {

    private val _isAdminVerified = MutableStateFlow(false)
    val isAdminVerified: StateFlow<Boolean> = _isAdminVerified.asStateFlow()

    fun markAdminAuthenticated() {
        _isAdminVerified.value = true
    }

    fun revokeAdminAuthentication() {
        _isAdminVerified.value = false
    }
}

package com.kidguard.app.data

object ParentAuthSession {
    @Volatile
    var isAuthenticated: Boolean = false
        private set

    fun grant() {
        isAuthenticated = true
    }

    fun revoke() {
        isAuthenticated = false
    }
}

package com.kidguard.app.domain.model

enum class AuthMethod {
    NONE,
    PIN,
    PATTERN
}

enum class RelockPolicy {
    /** Re-lock immediately as soon as the user switches away from the unlocked app. */
    IMMEDIATELY,

    /** Keep unlocked apps accessible until the screen turns off or device keyguard locks. */
    ON_SCREEN_OFF,

    /** Re-lock after a configurable timeout (in minutes) or when the screen turns off. */
    AFTER_TIMEOUT
}

enum class AppCategory {
    SYSTEM_CRITICAL,
    SUGGESTED_SENSITIVE,
    SOCIAL_MESSAGING,
    FINANCE,
    MEDIA_GALLERY,
    GAMES,
    OTHER
}

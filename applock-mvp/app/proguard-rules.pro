# Tink & AndroidX Security Crypto
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**

# Room entities & DAOs
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *

# System components registered in AndroidManifest
-keep class com.kidguard.app.core.system.accessibility.AppLockAccessibilityService { *; }
-keep class com.kidguard.app.core.system.admin.AppLockDeviceAdminReceiver { *; }
-keep class com.kidguard.app.core.system.receiver.BootCompletedReceiver { *; }
-keep class com.kidguard.app.ui.lockoverlay.ManageSpaceProtectionActivity { *; }

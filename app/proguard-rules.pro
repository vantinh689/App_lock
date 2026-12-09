# KidGuard Commercial Release R8 / ProGuard Rules
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep Android entrypoints & system services/receivers
-keep class com.kidguard.app.MainActivity { *; }
-keep class com.kidguard.app.ui.AppPickerActivity { *; }
-keep class com.kidguard.app.ui.BiometricUnlockActivity { *; }
-keep class com.kidguard.app.service.GuardAccessibilityService { *; }
-keep class com.kidguard.app.admin.GuardDeviceAdminReceiver { *; }
-keep class com.kidguard.app.receiver.BootCompletedReceiver { *; }

# Keep generated ViewBinding classes safe
-keep class * implements androidx.viewbinding.ViewBinding { *; }

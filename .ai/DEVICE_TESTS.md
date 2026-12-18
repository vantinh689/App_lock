# Device acceptance checklist

Use an authorized Android 26+ test device with a PIN, an installed debug APK and disposable test data. Record OS/API, build commit and local change status, expected and observed results for every step. Never record PINs, recovery keys or raw device logs.

## APP-001

1. Enable protection and confirm a selected test app shows the lock overlay.
2. Reboot. Before first unlock, inspect only relevant process errors locally. Expect no BootCompletedReceiver access to credential-protected storage.
3. Unlock the device. Confirm BOOT_COMPLETED initialization and protection restoration, with saved settings intact.
4. Replace the APK in place using adb install -r on the same signed build. Confirm initialization and saved settings.
5. Verify package replacement while locked if the device supports the scenario. Expect the unlock guard to avoid storage access.

## APP-002

1. Save a manual app lock. Enable timed Kid Mode, replace its deadline and confirm the old deadline does not disable the new timer.
2. Cancel the timer and confirm no stale expiry disables Kid Mode.
3. Restart the process and then reboot across expiry. Confirm expired Kid Mode is off while saved manual locks remain intact.
4. Rotate while a protected app is visible, enter split-screen and open recents. Check overlay coverage and authorized unlock behavior without trapping system navigation.
5. Exercise permissions revoked and restored, plus OEM background restrictions. Record unsupported cases explicitly.

Current environment has no attached adb device, emulator binary, system image or /dev/kvm. These acceptance cases have not been executed. JVM results cannot substitute for device evidence.

## Emulator feasibility check · 2026-12-18

Host uname reports aarch64 Linux. SDK has no emulator or system images, /dev/kvm is absent, and adb devices lists no targets. Google documents Linux ARM hosts as unsupported for distributed Android Studio/Emulator tools (https://developer.android.com/studio/install). Emulator execution was not possible in this environment. APP-001 and APP-002 remain BLOCKED; no emulator acceptance results are claimed. A supported emulator host or an attached test device is required.

During a later adb check a target appeared at localhost:5555 identifying as SM_N975F. This supersedes the earlier no-target observation. Emulator status was inspected separately. No installation, reboot or device configuration changes were performed.

## Physical device run · 2026-12-18

Samsung SM-N975F, API 31, ro.kernel.qemu=0. Authorized in-place install of current debug APK returned Success. MainActivity opened to the existing Master PIN gate. Accessibility service rebound with a running app process. AppOps reports SYSTEM_ALERT_WINDOW and GET_USAGE_STATS allow. Package resolver includes BOOT_COMPLETED and MY_PACKAGE_REPLACED with directBootAware=false and no LOCKED_BOOT_COMPLETED action. The replacement broadcast was observed queued and later no longer active; receiver completion itself was not instrumented. Crash history includes an older 14:03 event before installation and is not attributed to this run. Latest recorded process stop was installPackageLI.

APK SHA256: 931a0b20e27fcbb4de3ee4298e44f96f67f3cb0193662b8d3839c116bac058a9. This APK was built during APP-001, before APP-004 cancellation changes. No claim of device coverage for APP-004.

Timer/overlay checks await owner unlocking the existing Master PIN gate locally. No credentials requested in chat or bypass attempted. Reboot not performed because the target has the active Termux session and may host the workspace. First-unlock reboot acceptance remains unverified.

Latest follow-up: assembleDebug with incremental disabled completed successfully. Updated debug APK including APP-004 installed in place successfully. SHA256 ba4243b192e012d21691b6a8eaa1561a3514ccb4ead377f0c1d6e8dfe0da372e. MainActivity launch succeeded. Valid on-screen UI still shows existing Master PIN gate. One earlier stale Security-tab hierarchy had zero bounds and was not counted as unlocked evidence. Timer/overlay testing remains pending local owner unlock.

Retest requested by owner: Samsung remained connected and app process was running. Initial UI dump while Termux was foreground failed to reach idle; after bringing MainActivity forward, a fresh valid hierarchy confirmed the Master PIN screen with real bounds. No timer/overlay actions executed. Owner must unlock locally and leave VaultGuard foreground during UI checks.

# Independent local development

Develop and build YourIPTV in this repository on the owner's Windows computer. GitHub is the owner's manual source and release destination. There is no source export, repository synchronization or automatic release/deployment workflow.

## Normal work

1. Inspect the current branch and local changes. Preserve owner work and confirm the scope before editing.
2. Make requested application changes here, retaining the package and signing identities.
3. Run the appropriate local unit/lint checks and build the requested APK with the Gradle wrapper.
4. Inspect available devices with `adb devices -l`. Perform authorized physical checks on an eligible device, preserving its application data.
5. Correct actual failures and run the affected checks again. Keep device/build evidence private and record limitations accurately.
6. The owner reviews the finished branch and manually commits/pushes approved changes, unless a particular local commit was expressly authorized.
7. The owner manually creates a GitHub release and attaches the verified APK and matching updater metadata.

## Toolchain and outputs

Use JDK 21, Android SDK Platform 36 and Build-Tools 36.0.0 with the checked-in Gradle wrapper. Configure the SDK through an environment variable or private `local.properties`. No additional repository is required.

```powershell
.\gradlew.bat testReleaseUnitTest lintRelease assembleDebug assembleRelease
```

This project configures host unit tests against the release source variant. `testReleaseUnitTest` is the complete configured host suite; `testDebugUnitTest` is not an available task. Debug assembly does not establish a physical-device or instrumentation test pass.

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. A configured release build produces `app/build/outputs/apk/release/app-release.apk`; an unsigned release is not a distributable update. Unit and lint reports are under `app/build/reports/`. These are ordinary local tasks, without a distribution selector.

The restored candidate uses the independent defaults `1.1.2` / code `55` in `app/build.gradle.kts`. Do not introduce a shared version file or derive the customer version from another checkout. Diagnostic version overrides are test inputs, not authority to publish a different release identity.

## ADB without data loss

```powershell
adb devices -l
adb -s SERIAL shell dumpsys package com.youriptv.app
adb -s SERIAL shell pm path com.youriptv.app
```

Replace `SERIAL` with an actually connected, authorized device. Check the installed version and signing compatibility before installing. A standard debug certificate cannot update an officially signed production installation. Preserve that installation when Android reports a signature conflict; do not uninstall it, clear its data, change the package, or change signing policy to bypass the conflict.

Only after the owner authorizes installation on a compatible device:

```powershell
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s SERIAL shell am start -n com.youriptv.app/.ui.MainActivity
adb -s SERIAL logcat --pid=PID
```

Obtain `PID` from `adb -s SERIAL shell pidof com.youriptv.app`. Capture only relevant logs and keep provider URLs, credentials and personal data out of public reports. A device marked read-only permits observation only. Uninstall/reinstall or data removal requires separate explicit authorization; it is not a routine troubleshooting step.

## Independent manual releases

Confirm a new versionCode against the retained customer history and installed versions, update `app/build.gradle.kts`, and update `CHANGELOG.md` and `docs/RELEASE_NOTES.md`. Preserve prior APKs and metadata before preparing a new versioned local folder. A version label alone does not authorize overwriting an older artifact.

Use the existing private release signing configuration, either the ignored root `keystore.properties` or an existing external properties file selected by `YOURIPTV_CUSTOMER_SIGNING_PROPERTIES`. Keep actual paths, passwords and key material private. Never create or substitute a production key; preserve the existing official certificate. Verify the built APK's package, name/code, certificate, permissions, hash and size before preparing metadata. `scripts/make_update_json.py` hashes the actual APK and writes metadata locally; it does not upload anything.

For an already-created, new upload folder, replace the capitalized placeholders with verified local values:

```powershell
py scripts/make_update_json.py --apk SIGNED_APK_PATH --previous PREVIOUS_PUBLISHED_CODE --out NEW_UPDATE_JSON_PATH
```

The owner manually publishes the APK as `YourIPTV.apk` with its matching `update.json` at the versioned GitHub release address. The restoration's local folder should distinguish code55 from older artifacts bearing the same `1.1.2` version name. Do not claim that a metadata URL is live before owner publication.

`previousVersionCode` determines optional versus required update prompts. It is not a minimum supported installed version and must not require intermediate releases. Existing clients without a reachable known update address or Android installation support still require appropriate manual intervention.

## Retired external writers

This repository contains no automatic source synchronization or release/deployment pipeline. Removing local integration does not verify the state of an external hosted job. The following checks are performed manually by the owner; local development tools must not contact GitHub or claim that these remote actions have been completed.

1. In `youriptvus/YourIPTV-GooglePlay`, inspect **Actions** for the obsolete **Synchronize approved customer source** workflow, identified by `.github/workflows/sync-youriptv.yml`. If it exists, disable that synchronization workflow and cancel only its obsolete queued or in-progress runs. Disabling future triggers alone does not establish that an already queued run has stopped.
2. Confirm whether that writer has a dedicated GitHub App installation or personal access token with write access to destination `youriptvus/YourIPTV`. The former configuration used `SYNC_APP_CLIENT_ID` / `SYNC_APP_PRIVATE_KEY` or `SYNC_DESTINATION_TOKEN`. Revoke only the obsolete writer's dedicated credential or destination access grant; preserve credentials and permissions used for unrelated work.
3. Record which workflow was disabled, which obsolete runs were canceled and which dedicated destination write access was removed. If any item cannot be confirmed, keep it explicitly pending rather than declaring remote synchronization disabled.

These are source-service administration checks, not application deployment or store-console steps. They do not require modifying the protected local release checkout or its application. Repository/test-copy locations recorded in restoration policy and provenance are boundaries and evidence only, not script or build dependencies.

The restoration inventory and recoverable backup are recorded in the private local restoration report. Historical branches and commits remain recovery records; they are not instructions to resume the retired workflow.

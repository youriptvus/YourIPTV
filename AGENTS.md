# YourIPTV independent development rules

- This repository is an independent Android application project. Develop, build and test locally here. Do not synchronize it with another repository or introduce a shared development or release pipeline.
- The owner manually reviews and pushes approved source and publishes GitHub releases. Do not contact GitHub, change remote configuration, push, upload or publish without a new explicit owner instruction. Local inspection and requested development do not require a remote connection.
- Preserve owner work, Git history, branches, tags, package identity `com.youriptv.app` and the official release signing identity. Do not use destructive reset/clean commands or overwrite a newer change with an older snapshot.
- Version defaults are in `app/build.gradle.kts`. The independent restoration candidate is `1.1.2` / code `55`. Future version codes must exceed the relevant retained/customer installation history; do not reuse a code for different release bytes.
- Use the checked-in Gradle wrapper with JDK 21 and Android SDK 36. Normal APK outputs remain under `app/build/outputs/apk/`. No distribution selector or second project checkout is needed.
- Keep one application for Android phones and Android TV. Preserve playlists, guide data, playback, history/resume/autoplay, remote/touch navigation, customer updater behavior and existing saved settings.
- Settings Lock defaults off when no prior protection requires it. Preserve explicit saved choices and existing Settings PIN protection; parental authorization remains independent.
- Keep keys outside source control. Never publish signing properties, provider credentials, tokens, device identifiers, private test records, databases or personal data. Existing untracked local configuration must remain private.
- Device access requires owner authorization. Check ADB state and the installed package/signing/version before installation. Do not uninstall, clear data, replace a differently signed installation, change application IDs or signing policy just to make testing succeed.
- Preserve the existing installation on any device designated read-only. Generate a local debug APK without implying it was installed or tested on a physical device.
- A release is prepared only after the requested checks pass. Generate updater hashes and sizes from the actual signed APK. `previousVersionCode` controls optional/required prompts, not sequential-upgrade eligibility.
- Keep local development, release preparation and owner publication separate. No automatic repository synchronization, release upload or deployment is part of this project.
- Follow `docs/DEVELOPMENT_WORKFLOW.md` and `docs/SECURITY_AND_SIGNING.md`. Report actual test results and limitations; historical passes do not certify a new build.

## Repository boundaries

- `D:\APK\Repository\YourIPTV` is the regular independent development and customer release repository. All work on this application happens here.
- `D:\APK\Repository\YourIPTV-GOOGLEPLAY` is a separate application release repository for Google Play testing and distribution. It is not this repository's source of truth. Do not open, inspect, build, change or otherwise access it without new explicit owner authorization.
- `D:\YourIPTV-GooglePlay-test` was authorized only as a temporary read-only restoration reference. It is not a development location or a build dependency; future tasks must not access it automatically.
- Do not merge, mirror, synchronize or automatically update either production repository from the other. Future changes here must not affect the separate Play project or its testing installations.

# Security and signing

Signing properties, private keys, passwords, tokens, provider/customer credentials, device identifiers and confidential test records stay outside public source, exports and archives. The source exporter reads pinned Git objects through a controlled allowlist and validates the entire resulting public tree before writes. A missing private restricted-term list fails closed. Historic confidential reports remain on disk and in existing history but are removed from the current public source tree; history is not rewritten.

Both source selections preserve package com.youriptv.app. Customer production requires minSdk23; protected Play delivery requires minSdk24, both targeting36. Existing upload and customer signing configurations are independent inputs, never debug fallbacks. The release tool checks each actual artifact against its separately pinned public certificate. No key is created, replaced or automatically uploaded.

The existing customer 1.1.1 APK and Play upload AAB were inspected read-only. Their public signer SHA-256 is:

```text
4aef8798d4038bb8b20486b96b50af0870bca9d9b244a541a8973f76cecd0539
```

Read-only Play Console inspection on November22,2026 confirmed that its current app-signing certificate has the same fingerprint. This separately verifies the Play-delivered signing identity; matching an AAB upload certificate alone would not establish that compatibility.

The common package/certificate permits a future compatible Play update over an official customer installation, provided the Play versionCode is higher, the device meets API24 and other delivery requirements, and Google Play offers the app to that account/device. Equal code52 is not a new upgrade. API23 customer devices cannot receive this Play build. Availability, distribution/protection checks and Play eligibility still apply; this is not a guarantee for every device. No installation/uninstall or customer data modification was performed for this inspection.

User-selected HTTP and HTTPS sources are accepted. HTTP sends source credentials/content without TLS. HTTPS uses platform certificate/hostname validation; downgrade redirects are blocked. No permissive verifier or protection disabling is needed. Customer APK update transport remains its existing validated HTTPS contract; Play delivery contains no customer updater implementation/installation permission.

Settings Lock defaults off unless an existing explicit setting or prior private protection is saved. Both delivery selections use a per-install Admin PIN. Parental controls and optional custom Settings PINs remain independent. First local Admin enrollment uses two matching entries, after authenticating an existing private Settings PIN or an older parental-backed Settings restriction where present. It does not ask for a shared setup PIN or change the saved lock choice. Existing local Admin hashes are imported without changing their PIN.

Admin authority is stored as one transactional record in a separate device-local SQLite database, excluded from the app's portable backup. Its one-time initialization imports only a valid existing local credential. Historic shared-authorization flags confer no authority, including flags in the compatible database schema. A completed transaction is the success boundary; failed initialization or reads never grant first-install setup. Failed replacement does not publish the candidate credential, and the UI does not continue the protected action or display a saved message. Ordinary parental/custom PIN storage and the saved Settings Lock choice are preserved.

Customer delivery accepts owner-authorized recovery only on enrolled devices with a device-bound signed policy provisioned through authenticated Android device/profile-owner application restrictions. Recovery uses the existing Settings, Admin or parental PIN field only when the relevant local credential already exists. It adds no recovery button and embeds no universal override. Public Play delivery rejects managed recovery. The local owner tool and provisioning contract are documented in [managed recovery](../tools/managed_recovery/README.md); the tool does not enroll devices or deploy a management server.

Policies validate the separately trusted public key, device identity, scope, expiry and signature. One-time codes are durably consumed; reusable owner credentials expire. Offline authorization needs an already provisioned, unexpired policy; offline revocation is not immediate. Recovery preserves saved private credentials and application data, honors persisted failed-attempt limits, and excludes management state from portable backups. Admin storage errors still fail protected operations closed. Provider authentication is unaffected.

Automated guards supplement review. They detect forbidden/private files, high-confidence credentials, unsafe paths and privately supplied restricted terms; they cannot prove that every possible unknown credential or text within raster images is absent. Public screenshots/assets and external listings require separate review. Do not alter old commits or delete historic releases merely to remove old wording; document historical findings privately.

Official references: [Play App Signing](https://developer.android.com/studio/publish/app-signing), [Android app updates](https://developer.android.com/studio/publish/versioning), [GitHub Actions security](https://docs.github.com/en/actions/reference/security/secure-use), [scoped installation token action](https://github.com/actions/create-github-app-token).

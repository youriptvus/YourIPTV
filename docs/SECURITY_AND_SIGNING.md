# Customer application security and signing

YourIPTV keeps package `com.youriptv.app` and its existing official release signing identity. The independent customer application supports Android API 23 and later and targets API 36. Phone and TV use the same application.

Release signing uses either the ignored root `keystore.properties` or an existing external properties file selected by the `YOURIPTV_CUSTOMER_SIGNING_PROPERTIES` environment variable. Keep real configuration paths and passwords private. Keep the keystore outside tracked source and retain its existing certificate; do not create, export, replace or publish a production key as part of repository restoration. Never commit real signing properties, private keys, passwords, tokens, provider accounts or personal test data. The example properties file contains field names only.

A valid in-place Android update needs a compatible package and signer and a higher versionCode. A locally debug-signed APK cannot replace an official release with a different signer. Do not uninstall an owner's production app or clear its data to make a debug test pass. Devices designated read-only must keep their installed applications unchanged.

Customer APK updates retain their existing HTTPS download validation, expected package/certificate checks and manual owner publication. Hash and size metadata must come from the actual APK bytes. Release files are not synchronized, uploaded or deployed automatically.

Playlist sources support user-selected HTTP and HTTPS. HTTP does not encrypt credentials or media; HTTPS keeps Android certificate and hostname validation, and HTTPS-to-HTTP redirects are blocked. Preserve the existing transport checks rather than installing permissive verifiers.

Settings Lock defaults off where no saved choice or existing protection requires otherwise. Saved choices and existing Settings PIN protection remain effective; parental controls and provider limits are independent. Neither restoration nor artwork changes should erase credentials, playlists, watch progress or PINs.

Private build/device evidence stays outside public source. Automated checks supplement source and artifact review; passing them does not establish compatibility with every provider or device. Record fresh checks separately from historical results.

The owner must separately verify retirement of any obsolete external source writer: disable `.github/workflows/sync-youriptv.yml` if still present on its source service, cancel its obsolete queued/in-progress runs, and remove only its dedicated App/PAT write access to this destination. See the owner-only checklist in `DEVELOPMENT_WORKFLOW.md`. Local file restoration does not prove those remote actions occurred. Local development tools must not perform that remote administration or claim it was completed without evidence. Policy/provenance paths are not shared build dependencies.

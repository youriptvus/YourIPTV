# YourIPTV

One Android player for phones and Android TV. The current local source candidate is **1.1.4 / code57**. It adds persistent previous-live-channel recall with Right during full-screen Live TV, TV category/row and preview restoration, U.S. English wording, and optional YourIPTV Support installation/open instructions. It retains the earlier catch-up, full-screen return, playlist-error and guide-time fixes. Source changes do not update an installed app or publish a release; current checks and remaining limits are recorded in [1.1.4 validation](docs/RELEASE_VALIDATION_1_1_4.md).

YourIPTV-GooglePlay and the customer YourIPTV repository are prepared independently for this release. Matching changes are reviewed and built separately; this work does not run repository mirroring or source synchronization. The owner reviews source and publishes releases manually.

This is local release preparation, not a published or approved release. Existing closed-test releases, testers, groups and opt-in links remain protected. Earlier immutable release files and the [1.1.3 candidate record](docs/PRODUCTION_CANDIDATE_1_1_3.md) remain historical evidence, not validation of the new source. About provides an optional Support entry without the YourIPTV Settings PIN; companion installation, Android permissions and every support session remain under the user's control.

Customer delivery includes [owner-managed PIN recovery](tools/managed_recovery/README.md) for authenticated, enrolled devices through existing PIN fields. It preserves user PINs and data and requires device-specific signed authorization; no universal override is embedded. Play delivery does not accept managed recovery credentials.

Shared features include Live TV, EPG, user-selected M3U/Xtream sources, movies and series, resume/history/progress, optional next-episode autoplay and touch/remote navigation. Settings Lock defaults off; an existing saved choice remains in effect. A per-install Admin PIN controls protection changes, independently of parental and custom Settings PINs. First local enrollment verifies existing private protection where present and asks for the new PIN twice, without a shared setup prerequisite. Admin authority is saved transactionally, and failed storage cannot authorize a change. Supply content you have permission to use. HTTP and HTTPS sources are supported; HTTP is unencrypted, HTTPS retains certificate validation and HTTPS-to-HTTP redirects are blocked.

Use JDK21 and the Gradle wrapper with the Play distribution selected. The customer APK is prepared from its independent repository and retains its APK updater; this distribution receives player updates through Google Play. Both use com.youriptv.app.

```text
./gradlew -Pdistribution=play testReleaseUnitTest lintRelease
```

These checks compile and test source without publishing a release. Preserve previous release artifacts and record fresh verification for the new candidate.

See [Development workflow](docs/DEVELOPMENT_WORKFLOW.md), [Signing and security](docs/SECURITY_AND_SIGNING.md) and [release notes](docs/RELEASE_NOTES.md). Authorized Play releases are prepared locally with scripts/prepare_release.py using `--distribution play`, into immutable version folders with a signed AAB and matching metadata. The customer release is prepared separately. No repository workflow publishes these releases or changes Play testers.

# Independent repository restoration — 1.1.2 / code55

This project is the regular, independent YourIPTV development repository. Version defaults remain in `app/build.gradle.kts`; application source and tests use the ordinary `app/src/main` and `app/src/test` layout.

The prior export-based development model was not adopted as the regular main branch's operating workflow. Its local review commits are retained as history and as a source of individually reviewed application changes. The restoration recovers legitimate fixes and owner artwork while retaining the existing customer updater, customer configuration, package, signing identity and local build layout. It does not merge the former development architecture wholesale.

The active project does not require a distribution selector, centralized cross-project version file, managed-export marker, synchronization writer, hosted source-copy job or paired release builder. The former manual cross-repository parity helper and its active documentation are retired. Application development is performed directly here; the owner handles approved GitHub pushes and releases manually.

## Recovery inventory

Before edits, the original repository was backed up and its file hashes and Git integrity were verified. The private restoration report records the exact backup location, original refs and recovery details. Existing branches, commits and historical release records are preserved; do not delete them or overwrite newer work with an older snapshot.

Recovered application source and artwork are reviewed separately from operational files. Historical validation counts in the changelog and documentation are retained as historical evidence and do not certify code55. Fresh build, signature, updater and authorized-device results belong in the final restoration report.

The restoration target is `1.1.2` / code `55`, chosen above the retained local code54 history. The local candidate must be distinguished from earlier `1.1.2` artifacts by its versionCode, hash and source revision. No release becomes available merely because its local source or metadata exists.

## Owner publication checklist

1. Review the finished local `main`, retained restoration branch and actual validation results before publication.
2. Confirm that any obsolete external writer with access to this repository is disabled or has its dedicated write credential revoked. Its remote state cannot be established by local source removal alone.
3. Manually push the approved regular repository source. Keep old branches/tags and existing releases unless separately reviewed.
4. Create the intended GitHub release manually, ensuring its tag identifies the tested source rather than an older candidate with the same version name.
5. Attach the verified code55 APK as `YourIPTV.apk` and the matching `update.json` from the newly prepared code55 upload folder. Verify the published bytes before marking the release current.

No automatic repository synchronization, release upload or deployment is part of this workflow. Read-only devices and unrelated release projects remain protected throughout restoration.

## Detailed application recovery comparison

The source comparison used three distinct inputs:

- **A — original regular main:** the standalone application and customer behavior already retained in this repository before restoration, with version defaults `1.1.0` / code `51`.
- **B — retained local customer review branch:** the repository's own individually recoverable application work, owner artwork and `1.1.2` / code `54` candidate, mixed with the former distribution architecture.
- **C — owner-supplied read-only test copy:** a comparison source only. Its scripts were not executed, and it was not used as a development or output destination.

The inspected B and C trees contained the same files and the same contents: text was compared after normalizing Windows line endings, while image/binary contents were compared byte for byte. There were no additional copy-only or review-only files in these four trees.

| Compared tree | B files | C files | Content differences | Files present on only one side |
|---|---:|---:|---:|---:|
| `app/src/main` | 172 | 172 | 0 | 0 |
| `app/src/customer` | 11 | 11 | 0 | 0 |
| `app/src/customerTest` | 6 | 6 | 0 | 0 |
| `app/src/test` | 63 | 63 | 0 | 0 |

All recovered application fixes and artwork were read from this repository's own retained Git objects. The test copy contributed no separate fix or foreign history. This was a selective recovery onto the standalone project, not a complete branch merge: distribution selectors, delivery hooks, managed-export ownership and paired-release architecture were not adopted.

| Feature | A: existing standalone behavior | B/C: recoverable work | Independent restoration |
|---|---|---|---|
| Live buffering, reconnect and recovery | Existing buffer settings, live recovery policies, clean-ended/buffering recovery and provider guards. | Later shared-player adjustments coexisted with the existing recovery implementation. | Preserve the existing buffer/recovery policies and recovered player adjustments; do not introduce a decoder replacement or reset provider settings. |
| Fullscreen playback controls | Existing live, movie and episode player with touch/remote controls. | `PlayerActivity` and `PlayerControlsVisibility` correct a playback-options button that remained visible. | Recover the auto-hide policy and controller/banner integration. Keep controls available on input and retain TV/PiP/overlay handling. |
| VOD resume, history and show progress | Existing movie/series browser and `WatchProgressStore`/`WatchPolicy`. | `HistoryPolicy`, `EpisodePlaybackPolicy`, `PlaybackSessionPolicy`, `SeriesWatchSummary` and related repository/UI changes retain exact episode state, show-level progress and resume/history behavior. | Recover the newer application policies, storage and UI together; retain existing data and provider/source identities. |
| Next-episode autoplay | Existing configurable autoplay, previously defaulting Off. | Newer behavior defaults On only when no preference was saved; an explicitly saved Off remains Off. | Keep that newer preference behavior and cancellable series continuation, including its Settings control. |
| Guide, long Back and last-live return | Existing guide navigation, Back-hold handling and remembered-channel settings. | Guide/current-slot corrections, Back-return handling, `StartupPlaybackPolicy`, `MainLaunchTracker` and remembered live playlist/channel provenance. | Recover the guide and startup corrections, retaining the direct customer update-screen exclusion in `RemoteBack` and excluding catch-up/local items from remembered live-channel updates. |
| Playlist/EPG manual and background refresh | Existing refresh coordinator, queue, scheduling, retention, progress and customer menu actions. | Updated repository/main UI integrates the newer playback and history work with those mechanisms. | Keep manual refresh, scheduled/background refresh and existing data safeguards; do not replace them with cross-repository automation. |
| HTTP/HTTPS sources and playlist editing | Existing customer M3U/Xtream import and adding-only provider shortcut. | `SecureTransport`, `SecureDataSourceFactory`, editor and HTTP/Xtream changes validate chosen addresses and retain certificate validation and downgrade-redirect protection. | Recover transport fixes and explicit HTTP/HTTPS support. Use `YourIptvLogin` directly; the adding-only shortcut remains last after M3U and Xtream and is hidden when editing an existing connection. |
| Settings PIN, master and parental protection | Existing independent parental/custom Settings PIN policies, master authorization, lockout and Settings visits. | Distribution-specific Admin initialization and customer compatibility were mixed into shared code. | Retain original customer PIN/dialog/authorization semantics directly. Settings Lock defaults Off unless an existing saved choice or prior protected installation requires otherwise. Do not add per-distribution Admin setup. |
| Customer updater and provider configuration | Existing updater, official update addresses, package checks, provider preset and installation/restart permission UI were directly in `src/main`. | Eight existing updater/provider files were moved intact into a selected customer source set; delivery hooks replaced direct calls. | Keep those existing files in ordinary `src/main`, restore direct updater lifecycle/menu calls and preserve provider configuration. There is no delivery-source selector. |
| Owner artwork and rebranding | Existing centralized `Branding`, resource names, phone/TV launcher support and customizable brand fields. | Owner-approved replacement icons, TV banners, television resources and retained artwork masters. | Recover the owner artwork with proportional fitting and existing resource names. Preserve configurable display-name use, including update notices, so rebranding does not hardcode the original name into that text. |

The code `55` version references and new `InstalledChangelog` entry describe this independent release candidate. The corresponding receipt case checks the normal installed-release acknowledgement behavior. These are ordinary release/version updates; they do not replace the updater's network, download, certificate/permission verification or installation logic.

Fresh code55 validation passed 520 release unit tests in 68 classes, release lint with no errors (314 warnings), debug/release assembly and official customer signing checks. An earlier customer code55 APK upgraded an authorized TV from code51, preserving its original installation time without an uninstall or data clear. That earlier upgrade is separate from final corrected-APK device verification. The Play-installed phone remains read-only and was not used for a code55 installation. The validation record distinguishes device results, exact artifact hashes and remaining limits. This inventory alone does not establish publication or Google Play status.

Later verification corrected the playlist manager's unwritten legacy guide timestamp, held-Back continuation after Android window cancellation, finite playback return after leaving the player or an activity interruption, and M3U Xtream-style archive URLs with query tokens. Finite return state stays in memory, validates the current source/category and parental policy, and preserves position and paused/playing choice. A current live preview takes priority; cold startup's remembered-live behavior is unchanged. The corrected guide-status row was checked after a real refresh, and the complete host suite ran again after all current corrections. [Current code55 validation](RELEASE_VALIDATION_1_1_2.md) separates final device verification from the original restoration candidate and earlier playback/persistence evidence. Owner publication remains manual.

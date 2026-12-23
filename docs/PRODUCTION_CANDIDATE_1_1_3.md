# YourIPTV 1.1.3 / code56 local production candidate

The owner authorized a separate local Play production-candidate branch on December 12, 2026. The highest uploaded Play version was confirmed as 1.1.2/code54. Candidate code56 also exceeds the existing customer code55. This document describes preparation, not approval or publication.

## Scope

- Consume a held Back sequence across Android window changes without immediately returning from fullscreen to the guide on release.
- Restore the same movie, episode or catch-up stream, position and paused/playing state after a guide visit or temporary interruption. Prefer the current live preview; revalidate source identity, current category and parental restrictions.
- Preserve query parameters in compatible M3U catch-up URLs. Show the actual committed EPG success time in playlist status.
- Distinguish account rejection/status, invalid provider responses and connection failures. Public messages and logs contain fixed categories, not provider bodies or credentials.
- Retry the same saved playlist entry, preserve prior committed data and active source, clear stale errors on edits and block inferred guide work after authoritative account rejection. Explicit independent guide URLs remain eligible.
- Follow the current guide time on ordinary refresh/resume, preserving intentional past/future browsing until explicit reopening or Jump to now.

Play retains the existing package, external signing policy, transport validation, automatic-protection compatibility, per-install Admin policy, saved Settings Lock choices and absence of a customer APK updater/provider preset. The remote-support secure video surface is excluded from this candidate.

## Validation status

| Gate | Current result |
| --- | --- |
| Combined Play unit suite | Passed: 543 tests in 71 classes, no failures/errors/skips |
| Play release lint | Passed with no errors; 302 warnings remain |
| Isolated device APK and test harness | Built successfully; package/signature/version guards passed; phone and Android TV behavior checks recorded below |
| Customer-source selection regression | Passed: 593 tests in 75 classes, no failures/errors/skips; lint no errors, 313 warnings. Separate customer checkout remains read-only |
| Local release-tool tests | Passed: 60 tests, including explicit Play-only preparation/verification and offline build commands |
| Phone and Android TV behavior | December 19 phone checks and December 21 TV checks recorded below; TV coverage remains incomplete |
| Signed AAB/APK identity, signature and payload audit | Passed: preparation and separate verification of final Play-only artifacts |
| Customer checkout and previous release preservation | December 19 comparison passed: 304 customer files and eight archived release files unchanged |
| Upload, production review and publication | Owner-managed; not performed |

Earlier customer and Play results establish the origin of the fixes; they do not certify this combined binary. The phone and TV checks below supplement the host results. TV testing resumed on December 21 after the earlier waiver. Signed local packaging is complete; the limitations below remain. No entire-provider, exhaustive hardware or uninterrupted-playback guarantee is claimed.

Phone checks on December 19 verified actual provider import through bare-domain Xtream login, rejected-login retry and cached-data preservation across restart, sustained Back to live fullscreen, and paused/playing movie and episode returns with saved positions. Movie and episode Resume and Beginning actions worked. Episode completion after seeking near the end automatically started the next episode; the previous episode showed Watched and series history grouped the episodes. The guide followed the clock, preserved deliberate past browsing across resume, and returned to the current slot through Jump to now.

On the phone, current and past programme catch-up decoded video, and the owner confirmed audible movie, episode and catch-up sound. After restoring the tested diagnostic build, movie and episode video continued playing with controls hidden, saved progress remained available, and the restored source passed all 543 unit tests again. Phone saved-position catch-up return showed a long startup delay, including a measured first-frame delay of approximately 49 seconds; this remains an acceptance limitation.

On the phone, the two HEVC Main10 provider movies were compared in normal and preferred-software modes. Normal mode selected the hardware HEVC decoder; one file reported a decoding failure and the other attempted software fallback after hardware initialization failed. Preferred-software mode actually allocated Android's software HEVC decoder. Neither file produced usable video or advancing progress during the observations: at least 50 seconds for each software case. A compatible AVC movie played in normal mode and produced video with the software AVC decoder in the control test. The owner later identified an expired trial account as the cause of these unsuccessful HEVC attempts. They are not classified as confirmed application decoder defects or successful HEVC tests. Decoder selection code and its default have not changed in this candidate. The temporary software preference was restored to its original effective Off setting through normal Settings.

Android TV checks on December 21 passed the same 14 native Settings checks and 38 progress checks. Actual provider testing verified bare-domain Xtream login, an explicit rejected-login error preserving the active source, correction of the same saved entry, and import of live, movie, series and guide data. Live channel switching showed moving video. Sustained Back with real key release restored the active preview despite a different highlighted channel, or the last fullscreen stream when no preview was active. Current Play from start and an ended programme selected after browsing earlier listings both decoded catch-up video. Catch-up fullscreen return decoded video after buffering, but its precise first-frame delay was not measured.

An AVC movie decoded on TV; details-screen Continue and paused held-Back return restored its saved position, followed by resumed playback. An episode completed after an actual near-end seek and automatically started the next episode without manual Next selection. The completed episode showed Watched, the next showed Continue, and paused held-Back return preserved the next episode's position. The owner confirmed audible live, catch-up, movie and episode sound. TV movie/episode Beginning, grouped history, Settings/Admin UI and final restoration/preservation checks remained unverified at this update. These TV results do not resolve the phone HEVC findings.

Applicable query-token provider archives remain runtime-unverified. The injected TV Guide key during archive playback reached the launcher; source inspection confirms archive items use the finite movie key path without an application Guide handler, but does not establish the device's cause. Signed release verification passed, but the observed playback limitations remain unresolved; this is not an all-tests-passed or publication-readiness declaration.

## Device acceptance required

Use only the owner-authorized phone and TV. Inspect installed package/version/signing read-only before any test installation. Preserve the original application, data, settings, tester enrollment and existing isolated packages. Do not uninstall or replace a protected production installation. Use a distinct diagnostic application after checking package ownership; test accounts stay outside source and artifacts.

Exercise fresh and cached failed authentication, same-entry retry and correction, account-dependent guide suppression across restart, actual provider import and playback, guide clock following/manual browsing/Jump to now, sustained Back across guide/fullscreen, archive/movie/episode position and play/pause restoration, parental/source-change guards and ordinary short Back. Query-token archive handling has automated coverage but needs an applicable actual provider source for runtime acceptance.

Complete final automated checks after any correction, then verify the signed artifact and matching release metadata from actual bytes. Preserve old release directories. Final publication and all Console/GitHub actions remain with the owner.

## Final local artifacts

Built from source commit `4c7f400422f4edc69edc26917a90f91d78904a5b`. A later documentation-only commit records these results without changing the compiled source or immutable artifacts. The Play-only output is `D:\APK\Releases\YourIPTV\1.1.3\GooglePlay\YourIPTV-GooglePlay-1.1.3.aab` with `release.json`. The companion APK and verification records are under `_verification` in the same version directory. No customer release or updater metadata was generated. See [test report](TEST_REPORT_1_1_3.md) for the checksum, coverage and limitations.

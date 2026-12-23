# YourIPTV 1.1.3 / code56 test report

Recorded December 19, 2026, with additional Android TV verification on December 21. This report covers the local Play candidate and isolated phone and TV test installations. TV verification remains incomplete. It does not establish publication readiness or Google Play approval.

## Automated verification

| Check | Verified result |
| --- | --- |
| Play unit suite | 543 tests in 71 classes; zero failures, errors or skips |
| Customer source selection in the candidate checkout | 593 tests in 75 classes; zero failures, errors or skips |
| Play release lint | Zero errors; 302 warnings remain |
| Customer release lint | Zero errors; 313 warnings remain |
| Python release tooling | 60 tests passed |
| Native Settings defaults | 14 checks passed on the phone and separately on Android TV |
| Native playback progress | 38 checks passed on the phone and separately on Android TV |
| Authentication, cache and retry checks | Seven measured checks passed |

These results apply to the recorded source and diagnostic builds. Any subsequent code correction requires appropriate revalidation. The separate customer checkout was not developed or built independently.

## Verified phone behavior

- Actual provider import accepted a bare-domain Xtream server address. Rejected credentials produced an authentication error; retry updated the same saved playlist entry. Previously committed data and the active source survived failed refreshes and application restart.
- Live video played and continued after a sustained Back hold returned from the guide to fullscreen, without an immediate return to the guide on release.
- Compatible movies and episodes displayed moving video. Resume and Beginning worked; fullscreen return preserved the saved position and paused or playing state. Playback progress remained available across diagnostic build restoration.
- Completing an episode after a near-end seek automatically started the next episode. The completed episode showed Watched, episode history was grouped by series, and autoplay was enabled by default. This was an actual end-of-media transition, not a full uninterrupted episode-length test.
- The guide followed a current half-hour boundary, preserved deliberate past-time browsing across resume, and returned to the current slot through Jump to now.
- Current and past catch-up programmes displayed video. The owner confirmed audible movie, episode and catch-up sound from the phone.
- Sampled application logs contained no fatal exceptions during the recorded successful playback checks. This is bounded observation, not a long-duration stability result.

## Verified Android TV behavior

- Actual provider import accepted a bare-domain Xtream server address. Rejected credentials produced an explicit authentication error and preserved the active source. Correction retried the same saved entry and loaded live channels, movies, series and guide programmes.
- Live channel switching displayed moving video. Sustained Back with actual key-down, repeat and key-up events restored the active preview despite another highlighted guide channel, or the last fullscreen stream when no preview was active. Moving video continued without an immediate return to the guide on release.
- Play from start on a current programme and selection of an ended programme after holding Left to browse earlier listings both displayed catch-up video. Held-Back return to the finite catch-up stream produced video after buffering; precise first-frame latency was not measured.
- An AVC movie displayed moving video. Details-screen Continue restored saved progress. Held Back restored the paused movie at 00:30, and playback resumed afterward. Movie Beginning was invoked, but its video result was not yet verified.
- An actual episode completion after seeking to 44:59 of 45:22 automatically started the next episode without a manual Next action. The next episode displayed video; the first showed Watched and the next showed Continue. Held Back restored the paused next episode at the same 00:30 position. This was an actual end-of-media transition, not a full uninterrupted episode-length test.
- The owner confirmed audible live, catch-up, movie and episode sound from the TV.

## Failed or limited observations

- On the phone, saved-position catch-up return took approximately 23–49 seconds to produce video in the measured cases. Functional return was observed; acceptable startup latency was not established. TV catch-up return also buffered before video resumed, but its precise delay was not measured.
- On the phone, two HEVC Main10 provider files were compared in normal and preferred-software modes. Hardware initialization or decoding errors occurred in normal mode, including a software fallback attempt. Preferred-software mode actually allocated a software HEVC decoder, but both files remained black or stalled during the recorded observations. The owner later identified an expired trial account as the cause; these attempts are not classified as confirmed application decoder defects or successful HEVC tests. Both software cases were observed for at least 50 seconds. A compatible AVC movie passed earlier normal-mode playback and produced video using the software AVC decoder during the control check. The original effective software-preference setting was restored to Off. Successful TV AVC playback does not add HEVC verification.
- An injected TV Guide key during archive playback reached the launcher. Archive items use the finite movie key path, which has no application Guide handler. No fatal application exception was observed during this incident; source inspection alone cannot establish the device's cause.

## Skipped or unverified coverage

| Check | Status |
| --- | --- |
| Android TV device acceptance | Partial verification recorded above; remaining TV cases are listed below |
| TV movie and episode Beginning | Not yet verified |
| TV grouped history and Settings/Admin UI | Not yet verified |
| TV guide clock-boundary and deliberate-browsing resume checks | Not yet verified |
| Final TV test-state restoration and production installation comparison | Not yet completed |
| Provider catch-up URLs requiring preserved query tokens | Runtime unverified; automated coverage exists |
| Navigation across multiple seasons | Runtime unverified; the exercised series had one season |
| Repeated network interruption and automatic recovery | Unverified |
| Long playback or memory soak | Unverified |
| Source-change and parental guard scenarios | Runtime unverified; applicable logic has automated coverage |
| Final signed AAB, companion APK and release metadata | Passed preparation and independent verification |
| In-place update through Google Play | Not performed; device tests used an isolated package |

## Preservation and release state

The December 19 comparison found all 304 recorded customer source files and eight archived release files unchanged. Existing production installations, closed-testing configuration and remote repositories were not changed by that local verification work. At this December 21 update, final TV test-state restoration and the closing production-installation comparison remained pending.

No release was uploaded or published. Final artifact identity, signatures, payload audit and matching metadata passed. The final build again passed all 543 Play unit tests with no failures/errors/skips and lint with zero errors and 302 warnings. Do not interpret this report as an all-tests-passed declaration.

## Verified local release files

- Bundle: `GooglePlay/YourIPTV-GooglePlay-1.1.3.aab` (5245739 bytes).
- SHA-256: `dde48dcd6aa628bd4144673d3d66d915aeb9695462e61cb615b616b4aebe5c85`.
- Identity: `com.youriptv.app`, version `1.1.3`, versionCode `56`, minSdk `24`, targetSdk `36`.
- Upload signing certificate SHA-256: `4aef8798d4038bb8b20486b96b50af0870bca9d9b244a541a8973f76cecd0539`.
- Compiled source commit: `4c7f400422f4edc69edc26917a90f91d78904a5b`; subsequent changes record documentation only.
- Matching metadata: `GooglePlay/release.json`. Private local checks: `_verification/play-companion.apk`, `verification.json` and `build.json`.

Paths are relative to `D:\APK\Releases\YourIPTV\1.1.3`. The existing signing key was reused. No customer release, customer updater JSON, source sync, upload, tester change or Console action was performed. Before any future manual upload, the owner must confirm the version code is still unused and review the unresolved playback findings.

# YourIPTV 1.1.2 / code55 customer release validation

This records local verification of the independent customer application. The final signed candidate is `YourIPTV-code55-final-52828e521583.apk`, SHA-256 `52828e521583cdbd9267d3a5333d83dba0c262eb29310b2114c1ecff8fff3fed` (3,525,477 bytes). Its host and installed-byte checks passed; final playback and cleanup results are recorded separately below. Earlier passes apply to their named APK only. They do not certify a later build or remote publication.

Testing used an authorized Android TV running API 34 while preserving the existing installation and application data. No fresh phone installation or modification of a Google Play testing installation is claimed. Work on this release must remain confined to the independent customer project; no Play repository, Console, testing track, tester, link or remote publication change belongs to this verification.

## Final-candidate gates

| Gate | Required result | Recorded final result |
|---|---|---|
| Runtime identity | Package `com.youriptv.app`, version `1.1.2`, versionCode `55` | PASS: signed APK and installed package match `com.youriptv.app`, `1.1.2` / code55 |
| Android configuration | Minimum SDK 23, target SDK 36; one phone/TV application | PASS: compiled minimum23/target36 and phone/TV launchers verified |
| Exact artifact | Record signed APK filename, size and full SHA-256 | PASS: exact filename/hash/3,525,477-byte size above |
| Official customer signer | Match the existing official customer certificate and installed upgrade identity | PASS: existing certificate below; compatible in-place installation |
| Archive and disclosure checks | APK archive integrity; no private credentials, signing material or prohibited public references | PASS: all508ZIP members intact; both private test accounts and prohibited public references absent |
| Complete automated suite | Record actual tests/classes, failures, errors and skipped results | PASS: 520 tests / 68 classes, 0 failures, errors or skips |
| Lint and assembly | Record actual final lint findings and debug/signed release assembly outcome | PASS: 0 fatal/errors,314 warnings; debug and signed release assembled in7m52s (94tasks:23executed/71up-to-date) |
| In-place installation | Exact final APK installed compatibly without uninstall or data clear; installation/data preservation checked | PASS: installed APK bytes match; original installation times retained, no uninstall/data clear |
| Clean M3U archive guide return | Automatic playing-state guide/held-Back return with reliable input provenance | INCONCLUSIVE: physical remote events contaminated the first run; the clean repeat was aborted before held Back after four physical SELECT events |
| Original provider EPG and cold startup | Refresh the original provider guide, verify committed timestamp and cold Last-Live/settings/history persistence | ROOT PENDING: ORIGINAL_PROVIDER_EPG_COLD |
| Source/reference/helper cleanup | Clean up only session-owned diagnostic/source/mapping and authorized reference-test state; restore the original source/settings | ROOT PENDING: SOURCE_REFERENCE_HELPER_CLEANUP ? both session diagnostic packages, the exact key-helper JAR, bounded fixture server and owned reverse mapping are removed/absent; original and temporary playlist/reference-source cleanup still needs a quiet TV window |
| Metadata and local commit | Verify final JSON/checksums/layout and final source/documentation commit; owner handles publication manually | ROOT PENDING: LOCAL_METADATA_COMMIT |

Expected historical official customer certificate SHA-256: `4aef8798d4038bb8b20486b96b50af0870bca9d9b244a541a8973f76cecd0539`. This is the verified final APK signing identity; the installed final APK bytes match it. No private signing key is part of this record.

## Evidence boundaries between code55 builds

All rows below are historical candidate results, not interchangeable release artifacts. Preserve the private evidence and earlier bytes when finalizing a later candidate.

| Candidate | Actual host result | Device result and known limitation |
|---|---|---|
| Initial candidate, SHA-256 `161a036e78c92f2ebfbc34e41cdbd2ce53c07b21e83f020aa90e401f1f3f3e69` | 499 tests / 66 classes passed; initial full verification executed 94 tasks successfully in 11m 42s; lint had 0 fatal/errors and 314 warnings | Earlier playback, refresh, persistence, Settings and 17 additional normal-UI cases passed as scoped below. Playlist guide-status label defect was then discovered. HEVC software diagnostic belongs to this candidate only |
| Guide-label candidate, SHA-256 `bf0504c2aec90521d5a9b25414eaffc5dfb49aabe3ecce7ada3ba7f10a76f65f` | Complete 499-test / 66-class suite passed again; 0 fatal/errors and 314 lint warnings; build succeeded in 6m 57s | Guide label, sampled VOD/series smoke and eight controlled live faults passed. A later sustained three-second Back sequence **FAILED**: the real release sent fullscreen playback back to the guide. A shorter standard ADB long-press had missed this defect |
| Back-guard candidate, SHA-256 `1082a0320c5f60764b235bcb84ae12318b2d5953dbc15c93357f4c30dd46a765` | 504 tests / 67 classes passed; 0 fatal/errors and 314 lint warnings | Sustained Back with repeats, without repeats, repeated cycles and a subsequent fresh short Back passed. Current and past archive video/audio passed, but archive position and return-to-fullscreen **FAILED** as described below |
| Final finite-return/query candidate, SHA-256 `52828e521583cdbd9267d3a5333d83dba0c262eb29310b2114c1ecff8fff3fed` | 520 tests /68 classes passed; 0fatal/errors and314lint warnings; build succeeded in7m52s | Exact signed bytes installed in place. Final device findings below belong to this candidate |

The guide-label APK was 3,522,548 bytes. Any updater JSON previously generated for those bytes is historical and must not be attached to a different candidate.

## Confirmed defects and corrections

| Issue | Reproduced behavior | Source correction and verification boundary |
|---|---|---|
| Playlist guide-status label | The playlist row said guide not downloaded despite a successful committed guide import | The row now reads authoritative `Playlist.epgLastUpdated` instead of an unwritten legacy Settings timestamp. Actual corrected rows displayed their committed success time on the guide-label and Back-guard candidates. Final original-provider refresh/timestamp verification is the named ORIGINAL_PROVIDER_EPG_COLD completion gate |
| Held Back across a window change | A three-second hold opened fullscreen; Android sent a canceled release to the old guide window, clearing the guard; the later real release then finished the new player | The continuation guard retains the held-key state through the old window's canceled release and consumes the eventual real release. Five focused regression tests passed in the final520-test suite. Actual final-byte repeat-bearing/no-repeat holds and later fresh short Back passed; the M3U playing-state guide-return run with unrelated physical input is separately inconclusive pending its clean repeat |
| Catch-up position and fullscreen return | With an archive paused at 00:29, normal Back returned to a guide with no active preview. Held Back then opened ordinary Live instead of the last fullscreen archive and position. A temporary opaque activity also appeared to restart archive position | The final source adds a RAM-only finite-stream return record with position and play/pause state, current source/group validation, active-preview priority, same-instance and recreated-player handling, consumed one-shot Next/Beginning actions and ended-state handling. Thirteen focused policy cases passed in the final520-test suite. Real-device return/position retests are recorded below; the earlier failure remains tied to its intermediate APK |
| M3U Xtream archive query preservation | Archive URI construction needed to retain the existing query contract of a user-selected source | The final source preserves the relevant query in the Xtream-compatible M3U archive path. Three focused regression cases passed in the final520-test suite. Actual M3U runtime coverage is recorded separately below |

Holding Back must return the **currently playing preview or last fullscreen stream**. Highlighting an earlier guide programme must not make Back launch that archive. Playing a selected past programme remains the normal OK/archive action. A valid active Live preview takes precedence over an older finite-stream return record. Process restart must continue to preserve the existing last-Live startup behavior; the finite return record is intentionally not a new persisted startup selection.

## Earlier normal-UI and persistence evidence

These cases were actually exercised on the initial candidate before the guide-label, held-Back and finite-return corrections. They remain useful scoped evidence, with later regression checks required where changed behavior overlaps.

| Area | Recorded result |
|---|---|
| Live navigation and guide | Sampled channel loading/switching, current guide selection and decoded preview were observed; the app's own guide action was used |
| Movies | Changing decoded picture, fullscreen presentation and Resume near a saved position were observed |
| Episodes | Actual decoded episode playback, season/episode navigation and saved progress were observed |
| Digital app-output audio | Separate 12-second movie and episode playback-only PCM captures contained nonzero samples; this does not establish physical-speaker output |
| Natural episode end/autoplay | After a normal near-end seek, the remaining tail played to actual media end; countdown appeared and the adjacent successor automatically decoded. A synthetic ended event or manual Next was not used as autoplay proof |
| Progress and history | Completed episode retained Watched/full green rail; partial progress persisted; episodes remained grouped under their parent-series cards |
| Beginning and manual Next | Episode Play from beginning restarted near zero. Details Next and playback-menu Next each selected and decoded the actual successor |
| Cold restart | Controlled process stop/relaunch produced a new PID, restored remembered Live and retained saved watch state; no uninstall/data clear |
| Automatic EPG | Startup and controlled cold restart showed background processing/completion while cached guide/preview remained available, before manual refresh |
| Manual catalog and EPG | Full catalog/guide work and a separate EPG refresh completed with committed success times |
| State after refresh | Completed/resumable episode state and grouped history survived cold restart and full catalog refresh |
| Settings and parental separation | Ordinary Settings opened with saved Lock Off. Settings PIN management required its master prompt; parental management had a separate prompt. Prompts were canceled without entering/changing PINs |
| Preserved preferences | Saved Autoplay On and existing playback/refresh choices survived restart and refresh |
| Bounded memory | Three comparable settled navigation samples were 112323, 111601 and 111573 KB PSS; no rising trend in that short sequence |
| Crash/error snapshot | Captured app-UID observations had 0 fatal exceptions, 0 OOM and 0 app-ANR findings; planned stops/package updates were distinguished from crashes |

Autoplay defaults **On** when no value is saved; a saved Off choice remains Off. Fresh executable preference tests and the preserved device's saved On/actual autoplay observations are separate evidence. No fresh-data device-default test was performed because application data was protected. Settings Lock defaults Off unless a saved choice or existing protection requires otherwise. Parental authorization remains independent.

## Guide-label candidate playback and fault evidence

The following passes apply to the `bf0504...` APK. They do not erase its subsequently reproduced held-Back failure or certify the final candidate.

| Case | Historical result |
|---|---|
| Movie beginning/resume | From a saved 1:29, explicit Play from beginning produced decoded picture at 0:11. Subsequent normal Resume restored saved playback |
| Movie app-output PCM | A 12-second 48 kHz/16-bit stereo capture contained 504496 nonzero samples at -30.03 dBFS RMS. An earlier all-zero capture is preserved as inconclusive, not a pass |
| Episode actual completion/autoplay | Normal scrub to 23:38/23:58, then no input during a 48-second observation: actual 23:58 end, countdown, automatic decoded successor and checked successor identity. Previously completed progress in the other test series remained intact |
| Episode app-output PCM | Separate successor capture contained 827997 nonzero samples, peak 12413 and -24.92 dBFS RMS. Movie/episode WAV statistics were independently recomputed |
| Controls and saved state | Sampled Live/movie/episode fullscreen frames showed idle controls/options hidden; normal input reopened them. Completed/partial rails, grouped history, Autoplay On, software decoding Off and Settings Lock Off were observed |
| Connection close/reset/stall | Real Live playback automatically reconnected after close, reset and a 35-second stall; fault-to-next-HTTP200 intervals were 7.91, 9.40 and 20.82 seconds. Recovery logs and changing decoded pictures were checked without UI input during faults |
| Repeated interruptions | Five additional alternating closes/resets on successive connections recovered without UI input. Final healthy connection arrived after 107.85 seconds; retries increased to 30 seconds as designed. Eight total injected faults produced nine HTTP200 connections, with no upstream errors |
| Fault-monitor limits | No captured fatal exception, OutOfMemoryError or app-ANR; expected injected recovery warnings were accounted for. Post-fault PSS was 60079 KB on a different screen, so it is not comparable to the earlier navigation samples as a leak trend |
| Sustained held Back | **FAILED on these bytes.** The brief standard ADB long-press pass is insufficient and was superseded by the consistent three-second DOWN/repeats/real-UP reproduction |

## Back-guard candidate archive evidence

These results apply to `1082a...`, before the final finite-return changes.

| Case | Historical result |
|---|---|
| Sustained Back and fresh short Back | Repeat-bearing three-second hold twice and no-repeat three-second hold retained moving fullscreen video after real release. A separate fresh short Back returned to the guide with moving preview. Lifecycle capture confirmed the earlier canceled-release failure no longer finished the player |
| Current archive restart | Normal current-programme Play from start produced changing decoded video near the available archive start; sampled controller was 01:05 / 50:04 |
| Current archive PCM | Twelve-second playback-only capture contained 973319 nonzero samples at -28.82 dBFS RMS |
| Completed programme archive | Normal browse to a completed programme and OK produced changing archive video; sampled controller was 00:22 / 1:03:06 |
| Completed archive PCM | Twelve-second playback-only capture contained 972646 nonzero samples at -30.02 dBFS RMS |
| Live-preview priority and nested dialogs | With a moving Live preview and a different past programme highlighted, holding Back from the archive context dialog resumed Live. Holding Back from fullscreen playback options also retained moving Live |
| Archive return/position | **FAILED on these intermediate bytes.** Archive to guide with no preview, then held Back, substituted Live. Position also decreased across a temporary opaque-activity interruption. Corrected final-byte paused-return and automatic-playback results are recorded below |

Normal external-player chooser captures established that YourIPTV and a reference player emitted **byte-identical archive URIs** for the same selected completed 60-minute programme: the request used the same 60-minute duration, UTC start, stream and format. Private request values are excluded from this public document. The provider-reported media time bar was 1:03:06 despite that nominal 60-minute request; this difference is a provider duration/boundary observation, not evidence that the two apps requested different archive URLs. Exact request alignment is verified; complete programme-boundary correctness for every archive is not.

The reference player's current-programme restart also produced actual archive video. Neither app's complete current airing was watched through to its end, and no whole-airing completion pass is claimed.

## Final-byte device results

These observations belong to the final signed bytes identified above. Playing-state automatic returns are distinguished from paused-position returns and later explicit Play. Successful rows do not certify the unresolved completion gates above, every provider, or a later APK.

| Case | Status | Observed boundary |
|---|---|---|
| Current programme Play from start | PASS | Normal guide action started an archive with decoded picture and a clock near its available beginning |
| Completed programme archive selection | PASS | Normal guide selection started the actual completed programme with decoded picture and finite duration |
| Paused archive position/state after opaque activity | PASS | Sampled current and completed archives retained their before/after positions and Play icon; moving video while paused is not claimed |
| Paused archive guide/held-Back return | PASS | With no active preview, the same archive and paused position returned instead of the earlier incorrect ordinary-Live substitution |
| Movie Beginning and paused return | PASS | Beginning restarted near zero; later opaque/guide returns preserved the movie's sampled current position instead of replaying Beginning |
| Movie playing → opaque activity → automatic playback | PASS | Actual changing decoded video was confirmed during the36.37-second post-return capture; no Play input was sent after departure |
| Movie playing → guide without preview → held Back → automatic playback | PASS | Actual changing decoded video was confirmed during the36.52-second post-return capture after the repeat-bearing three-second hold; no Play input was sent after departure |
| Episode Beginning and paused return | PASS | Selected episode restarted near zero and returned to its sampled paused position without replaying an earlier navigation action |
| Episode playing → opaque activity → automatic playback | PASS | Actual moving video before departure and changing decoded scenes during the36.61-second post-return capture were confirmed; no Play input was sent after departure |
| Episode playing → guide without preview → held Back → automatic playback | PASS | Actual changing decoded video was confirmed during the33.09-second post-return capture after the three-second hold; no Play input was sent after departure |
| Actual M3U past archive playing → opaque activity → automatic playback | PASS | Actual upstream archive video was playing before departure; different decoded scenes were observed afterward over36.9seconds without Play/Pause/OK playback-toggle input |
| Actual M3U past archive playing → guide → held Back → automatic playback | INCONCLUSIVE | Unsolicited physical remote events contaminated the first run. The clean repeat was aborted before held Back after four physical SELECT events were observed. Neither run establishes an app defect or a clean pass |
| Manual episode Next/Previous | PASS | Actual successor/predecessor identities and decoded playback were observed |
| Actual episode END and autoplay | PASS | Normal seeking left a short real tail; with no input during the observation, the clock reached actual media end, a countdown appeared, and the actual adjacent successor decoded. It resumed its existing saved progress; a zero-start successor is not claimed |
| Progress, completion and grouped history | PASS | Completed episode indicators/full green rails, partial successor progress and parent-series History cards were retained. The unrelated primary completed episode was preserved |
| Active preview priority | PASS | A real moving Live preview took priority over an older finite return record and a separately highlighted past programme/dialog |
| Sustained Back and later fresh short Back | PASS, injected-key scope | Consistent three-second DOWN/repeat/real-UP and no-repeat holds were exercised; later separate short Back returned a decoded guide preview. This does not certify every hand-operated remote |
| Saved settings | PASS | Settings Lock Off, autoplay On, software-video preference Off, buffer3000ms, Fit and seek10s retained; no PIN/protection/preference change was made |
| Physical TV speaker output | PASS, owner-confirmed | Owner explicitly confirmed audible movie, episode and catch-up sound during verification |
| Final digital playback-audio captures | INCONCLUSIVE | Both final12-second captures contained1,152,000samples and zero nonzero PCM samples each. They are not digital-audio passes or proof of a silent app; independent owner speaker confirmation is separate. Earlier nonzero captures belong to earlier candidate bytes |
| Final bounded memory observation | PASS, short observation | Three same-page settled samples were124498,110831,108667KB PSS. This is not a long-duration leak test or a repeated-navigation stress result |
| Captured app error markers | PASS, captured interval only | The recorded app-UID snapshot contained0fatal/OOM/app-ANR markers. The real M3U import failure remains separately recorded; absence of crash markers does not make that operation successful |


Final sampled movie/episode fullscreen screenshots also showed idle playback controls and the options button hidden. These are sampled final-byte observations, not a universal device/route claim.

## M3U attempt, ordinary retry and guide boundary

| Case | Status | Observed boundary |
|---|---|---|
| Actual full provider M3U catalog import | PASS on ordinary retry; initial failure retained | The correctly entered Keep as M3U import first failed. A later normal Save/retry of the unchanged actual upstream catalog URL loaded5578Live channels,33258movies and109511episodes. No new code build, transport/security bypass or URL replacement was used. The reason for the earlier failure/recovery is undetermined |
| M3U guide boundary | LOCAL REAL-PROGRAMME GUIDE VERIFIED | This M3U playback phase used previously obtained authorized provider programme rows served as local XMLTV. It does not prove a full upstream M3U-source guide download/import |
| Actual upstream M3U Live and past archive | PASS | Normal selections produced different decoded Live and completed-programme archive scenes from actual upstream media. The guide boundary remains the local real-programme XMLTV above |
| Same-TV independent catalog transport probes | HISTORICAL FAILED attempts before HTTP response | Three bounded shell probes covered two authorized accounts and both supplied TS output spellings. Each catalog request raised `java.io.IOException` before a status/body. Later ordinary catalog success does not erase those attempts or establish their cause; there is no claim of a persistent endpoint failure |
| Same-TV XMLTV prefix probes | PREFIX VERIFIED ONLY | Each returned HTTP200, `application/xml`, declared67,318,318bytes, with262,144bytes inspected and an XML prefix. The read was deliberately bounded; full download, parsing and guide import are not certified by these probes |
| Small local-catalog fixture | NOT USED as import/playback proof | Fixture preparation was stopped when the actual upstream catalog succeeded. Do not label the upstream catalog as a successful small local-list import or claim the local guide was the full provider feed |
| Extra M3U query-token runtime edge case | UNVERIFIED | Three focused query-preservation unit cases passed; no corresponding live provider-token fixture was exercised |

The refresh queue can attempt EPG after a catalog failure. With no imported channel associations, a valid feed can still yield no matching programmes. The obfuscated exception name alone does not identify the cause; it must not be treated as proof of a Media3 seek defect. No transport security, DNS, VPN/proxy, certificate validation, strict parsing or cached-data protections were bypassed as a diagnosis.



The automatic M3U guide-return run is INCONCLUSIVE. The first run had independently observed unsolicited physical remote navigation. A clean repeat was aborted before sending held Back after four physical SELECT events were observed. Actual decoded video after a contaminated run cannot establish a clean automatic return or a product defect. Opaque-activity automatic return and the four movie/episode automatic paths passed separately.

Final verification remains incomplete: original-provider EPG/cold-start checks, source/reference cleanup and local commit/release packaging are the named outstanding gates. No final source commit, new finalized release folder or publication-ready approval is claimed by this record.

## Unverified items and practical limits

| Item | Status and limit |
|---|---|
| Physical speaker audibility | PASS by owner listening confirmation: sound was audible for movies, episodes and catch-up. This is separate from both final12-second digital captures, each with1,152,000samples and zero nonzero samples; both captures remain INCONCLUSIVE and are not digital-audio passes |
| Hardware HEVC picture | UNVERIFIED. The hardware decoder reported rendered frames but ADB screenshots were black. No physical-display confirmation or proven cause was received; do not classify a codec/product fix from that alone |
| Software HEVC diagnostic | PASS only on the initial `161a...` candidate: clear decoded 1080p picture, 1252 rendered frames over 52 seconds. Software decoding was restored Off. This is neither a new default nor a final-byte HEVC certification |
| Fresh-data defaults and phone | UNVERIFIED on a fresh-data/fresh-phone installation in this phase. Device data was preserved. Source/executable preference checks cover unsaved defaults; no uninstall/data clear was used to fabricate a fresh-device pass |
| Configuration destruction/recreation | UNVERIFIED. Opaque onStop/onStart and ordinary guide-to-new-player transitions were exercised, not a forced Android configuration destroy/recreate. RAM-token/index policy tests are separate |
| Device negative source/group branch | UNVERIFIED on device. Current source/category validation and focused policy tests passed; no owner account, category or PIN was deliberately changed to manufacture a negative-device case |
| M3U catch-up runtime | PASS for actual upstream catalog retry, Live, completed-programme archive and playing-state opaque return, using local XMLTV of real cached provider programmes. Guide/held-Back automatic return is INCONCLUSIVE due external input. Full provider EPG for that M3U test was not established; extra query-token runtime coverage is UNVERIFIED |
| System hardware Guide key | Intercepted by the tested system. The app's own guide action is the verified entry route; no universal remote-key claim |
| Duration, providers and devices | Bounded sample coverage only. No sixteen-hour scheduled-refresh run, whole-catalog/provider certification, fresh phone run or long-duration leak-free claim |

## Local release metadata and publication

The customer updater retains its existing schema and canonical URL contract. `previousVersionCode` controls optional/required prompts, not a requirement to install intermediate versions. The previously retained value was 52; record the final verified metadata rather than inferring a different value from a Play installation.

Final metadata status: the staged six-field `update.json` matches the exact signed APK hash and size above. LOCAL_METADATA_COMMIT remains unresolved: no final release folder, checksum inventory or local commit is claimed until verification/cleanup can finish. Preserve the existing release layout containing `YourIPTV.apk`, `update.json`, `RELEASE-NOTES.txt`, `SHA256SUMS.txt` and `BUILD-AND-TEST-REPORT.txt`, together with prior releases and intermediate evidence. Record final source provenance and local commit separately from historical candidate commits.

Preparation remains local. The owner reviews and performs pushes, uploads and publication manually. No repository synchronization, Play release/track/tester change, new remote updater download/install or live-update availability is established by this report. Remote service/account facts require the owner's separate verification.

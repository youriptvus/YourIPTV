# YourIPTV 1.1.4 / code57 validation

This candidate keeps the existing application identity and Play delivery policy. The customer APK is developed and built independently. Neither source changes nor local verification establish remote publication or Google approval.

## Changes

- Full-screen Live TV Right recalls the previous distinct live channel across application restarts and intervening movies, episodes or catch-up. Duplicate preview/full-screen callbacks do not replace that history. Fresh catalog, source and parental checks still apply.
- Returning to Live TV remembers its category, selected channel row and separately playing preview. Category/channel reordering is resolved by identity. An explicit guide request or changed playlist takes priority; missing, hidden or locked content is not automatically replayed.
- App-visible wording uses U.S. English. XMLTV protocol tags retain their required spelling.
- About offers optional YourIPTV Support installation and opening instructions. Installation, Android permissions, screen sharing and remote control require the user's own actions. Play delivery retains no APK self-updater or package-install permission.
- Both delivery selections use a per-install Admin PIN. Transactional initialization and replacement preserve prior authority on failed writes; unavailable Admin storage never enables setup. Historic shared-authorization flags grant no authority. First local enrollment no longer asks for a shared setup PIN; existing private Settings protection is verified first where present. Owner-approved hidden recovery remains in existing local PIN fields with their rate limits. Ordinary Settings defaults and parental/custom PINs remain separate.

## Recorded checks

The resumed customer resource correction completed successfully: Android resource linking, 69 affected tests in seven classes, and release lint with zero errors and 317 warnings. The tests cover the new device-bound authorization protocol, PIN-field integration, persistent one-time consumption, failed writes, existing Admin migration and Settings policy. The separate owner-tool run passed 14 tests. The Play-specific test verifies that managed recovery is rejected in every local PIN route; Play release lint also completed successfully. These are targeted results, not a repeated complete application suite or managed-device provisioning test. Final signed-artifact preparation remains pending.

Completed full suites are preserved rather than repeated. Navigation and Admin changes are checked separately; these results must not be described as a new complete suite on the final source revision.

Preserved earlier affected host runs passed 59 Play checks, a separate three selected-source customer-flavor cases, and 65 customer checks. Their lint had zero errors, with 303 Play and 317 customer warnings. Twelve native cases passed for each frozen QA APK at its original execution and source scope. Earlier native/UI results retain their preceding source scope; they do not certify the newly integrated managed policy. The new affected host checks above cover that integration without repeating unchanged playback or enrollment UI checks. None of these results alone establishes signed-artifact acceptance or remote publication.

| Check | Result |
| --- | --- |
| Initial Play release unit suite | 557 tests in72 classes; no failures, errors or skipped tests |
| Initial customer release unit suite | 587 tests in74 classes; no failures, errors or skipped tests |
| Initial release lint | No errors;303 Play and316 customer warnings |
| Preserved Live TV listing-return tests | 6 tests; no failures, errors or skipped tests |
| Preserved category-focus correction tests | 4 tests; no failures, errors or skipped tests |
| New touch-mode focus correction tests | 2 tests; no failures, errors or skipped tests |
| Latest release lint after touch-mode correction | No errors;303 warnings |
| Focused Admin policy and persistence host checks | 30 tests in 3 classes; no failures, errors or skipped tests; preserved before the final cross-update correction |
| Final cross-update host checks | 17 tests in 2 classes; no failures, errors or skipped tests; includes 7 real Settings startup/reconstruction regressions |
| Preserved customer-flavor Admin cases in this Play checkout before recovery | 3 tests; no failures, errors or skipped tests; selected-source coverage, not independent customer APK validation |
| Latest Play release lint after the Admin cross-update correction | No errors;303 warnings |
| Preserved native Admin persistence checks before the recovery correction | 10 actual isolated-device cases passed; zero failures and successful instrumentation completion |
| Preserved Admin UI checks before the recovery correction | 8 observed checks passed: ordinary Settings off, canceled enrollment, confirmed enrollment, persistence after restart, wrong-PIN denial, correct-PIN access, fresh Admin authorization for policy changes, and restoration of the lock-off choice |
| Recovery correction host checks | 59 tests in7 classes; zero failures, errors or skipped tests; covers changed local PIN/recovery policy, parental behavior, actual Settings upgrades, durable failure behavior and the backup boundary |
| Recovery correction current release lint | Zero errors;303 warnings |
| Changed customer-flavor recovery cases in this Play checkout | 3 tests passed; zero failures, errors or skipped tests; selected-source coverage only, separate from independent customer APK validation |
| Current frozen QA native checks | 12 cases passed for each delivery; zero failures and successful instrumentation completion, bound to each original QA APK/source and execution scope |
| Current Admin UI verification | Partial actual observations only; remaining PIN-policy verification is held and is not certified by native or ordinary playback results |
| Ordinary domain-only Xtream import and guide refresh | Both isolated deliveries saved a domain-only login through the real UI, loaded the catalog, completed guide refresh and displayed the current program slot |
| Ordinary held-Back and full-screen Right recall | Both isolated deliveries returned from a selected live preview to the actual full-screen player, swapped West to East to West, retained the saved pair after stop/relaunch and recalled East again with Right |
| Owner physical Live AV observations | Moving video and audible sound confirmed for customer East/West and Play East only; the extra equivalent Play West observation was omitted at owner request, neither failed nor passed and not a blocker for this ordinary app check |
| Ordinary installation and bounded runtime observations | Existing regular player/Support package and installed-profile identities preserved; no FATAL EXCEPTION entries in the retained isolated-UID log windows, without a whole-history or soak claim |
| Preserved earlier navigation TV checks | Previous-channel toggling, cold restart recall, recall after a movie, category/focus/preview restoration and optional Support entry verified on the preceding isolated APK; original artifact/source scope retained |
| Current customer affected host checks | 65 tests passed; zero failures, errors or skipped tests; current lint has zero errors and317 warnings; actual Admin UI coverage remains partial |
| Final signed artifacts and metadata | Held; no final production-signed 1.1.4 pair, final release/updater metadata or publication is certified by these isolated checks |

The original full-suite XML, lint results and successful invocation records are retained privately. The six listing-return checks, four subsequent category-focus checks and two new touch-mode focus checks are twelve distinct checks across three separate runs per distribution; a fresh twelve-test rerun is not claimed. Targeted checks do not replace the original evidence or certify unexecuted scenarios.

The preserved 17-case Admin run repeats10 persistence cases after the earlier cross-update correction and adds7 actual Settings startup/reconstruction cases. The latest59-case recovery run includes affected portions of that prior coverage plus new recovery policy and changed parental checks. The customer65-case run is separately scoped to its affected behavior. These overlapping runs are not separate complete suites. The broader navigation, earlier native/Admin UI and established-playback recall observations retain their original source/artifact scope. The separate three customer-flavor cases validate this checkout's source selection only; they do not validate an independent customer APK.

The ordinary Live observations above use the existing frozen QA artifacts. Completed host/lint, movies, series, catch-up, autoplay and decoder checks were not restarted. Future verification should target changed app behavior and relevant regressions; passing checks and equivalent provider channels do not need repetition merely because the channel differs.

The first short recall observation occurred during cold-start buffering and did not establish a channel change. It is retained without a passing claim. A later input after actual video playback was inspected swapped the current and previous channel identities and played actual video. This does not establish response timing during startup or provider/background-import delays. Guarded UI helper attempts that selected an unavailable label or had no navigation focus stopped safely; they are not counted as passing application checks.

## Limits

Earlier phone and TV playback, catch-up, resume/history and episode-completion checks remain prior-candidate evidence. They are not silently repeated or counted as fresh tests of this candidate. The owner subsequently identified an expired trial account as the cause of the previously reported HEVC attempts. Those attempts do not establish an application decoder defect, and no decoder change or successful HEVC retest is claimed. Provider-dependent catch-up startup delays retain their original scope. No universal device/provider compatibility, interruption endurance or long playback soak is claimed.

Earlier TV checks included actual provider Live TV and movie frames at their recorded original APK/source scopes. The later ordinary Live check adds only the three owner-confirmed moving-picture and sound observations listed above. Customer captures were unavailable at several checkpoints, and some Play captures were black after the banners disappeared; no capture protection was disabled and those images alone do not establish a decoder defect. No new phone testing, broad physical AV coverage or playback-stability soak is claimed. Recall after a finite interlude was previously checked after explicitly returning to Live TV; Right inside a movie remains a seek control. The companion launch check opened its existing installation without starting sharing, changing permissions or updating it.

The existing Play closed test, tester membership, groups and opt-in links are preserved. Production access and release review are separate Google decisions.

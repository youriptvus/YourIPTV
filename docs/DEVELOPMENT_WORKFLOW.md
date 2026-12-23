# Independent development and manual releases

Effective December 21, 2026, YourIPTV-GooglePlay and YourIPTV are independent source repositories. Neither is a master/export of the other. Preserve each history and owner work, implement approved changes independently, and build each distribution from its own approved committed source. Both retain the runtime package com.youriptv.app; delivery and updater policies remain distribution-specific.

## Owner's current workflow and authorization

1. Work only in the checkout/branch authorized for the task. Review its local diff and preserve unrelated changes. Do not copy a complete checkout over the other repository or revive synchronization.
2. Validate affected behavior and retain the original passing evidence. Run new targeted checks for material changes and required current lint/device checks; do not restart completed suites merely for documentation or source publication. Never label skipped/unexecuted checks as passed.
3. Commit reviewed source locally in each repository. Prepare independently signed artifacts and actual hash/size metadata only after all applicable release gates pass.
4. Publish source and release files manually with the tools explicitly authorized for the current task. Local validation, source publication, artifact preparation and distribution publication remain separate operations.

The current publication authorization permits GitHub Desktop mouse/keyboard only. GitHub browser, CLI and API access are prohibited; authentication bypasses are prohibited. The public Support repository is named YourIPTV-Remote-Support. Support must be GitHub-live first before player code/source changes, player pushes or promotion. Desktop can publish repository source, but that alone does not establish a GitHub release asset or a working APK download. Report missing hosted controls honestly rather than using another interface without authorization. Hosting and Play operations require their own explicit scope.

## Retired source synchronization

The old .github/workflows/sync-youriptv.yml main-push writer must remain removed/retired. Never activate it, its destination-write credentials, scripts/ci_sync.py or scripts/sync_repository.py plan/apply to update the independent customer repository. Existing manifests, policy files, bootstrap branches and scripts are historical evidence, not standing authority to mirror source. Retain history; no force-push or destructive restoration is permitted.

A deletion retires that workflow only on the branch containing it. A candidate-branch push does not remove a still-active copy on hosted main. Existing queued/running hosted jobs are not canceled by a later deletion. GitHub Desktop does not provide Actions administration/run cancellation; do not assume those states were checked or stopped. Preserve branch protections and required checks. The read-only verify.yml PR workflow is separate and can trigger full checks; do not open an unnecessary PR or request an unneeded rerun merely to publish documentation.

## Local validation and release evidence

Use JDK21, the repository's Gradle wrapper, the approved cached Android toolchain and the repository's own release configuration. Use existing source/privacy and restricted-term audits without invoking a cross-repository export writer. Audit the exact pinned source and final public payload. Guard reports supplement manual review; they do not prove absence of every unknown secret or text inside images.

Preserve previous full-suite XML/logs and record later targeted test runs separately. A set of passing targeted runs is not a fresh full suite on the final revision. Device reports must identify the tested APK and source inputs, actual observations, failed attempts and unverified AV/device coverage. A later functional change needs its own affected checks; earlier navigation proof cannot certify untested authorization changes.

## Current authorized player candidate

The next matched candidate is version 1.1.4/code57 in both independent repositories, subject to final checks. The owner confirmed highest Play upload code54 and last published customer code55. Existing 1.1.3/code56 and older artifacts are preserved; do not overwrite or rebuild them as the new release. The Play branch name release/1.1.3-production-candidate is historical and is not proof of its current product version. Confirm the actual committed version and source before publication.

The owner requires per-install Admin PIN authority in both distributions. Do not finalize the customer release while its implementation or affected verification is pending. Update the security-policy description only when parity is actually implemented and verified. Preserve saved Settings Lock choices and parental controls during the correction.

## Independently signed release preparation

Keep signing properties and keys outside both repositories. Select the existing independent inputs through YOURIPTV_UPLOAD_SIGNING_PROPERTIES and YOURIPTV_CUSTOMER_SIGNING_PROPERTIES. Supply the private restricted-term JSON, JDK21, Android SDK and bundletool as required. Never create/replace a key, use debug signing for release, or assume upload and Play app-signing identity are the same.

Use the maintained release planning/audit/identity/verification tools with an independent build from each repository. The Play scripts/prepare_release.py supports explicit --distribution play plan/prepare/verify with its normal authorization, source/privacy, confirmed-history, artifact and signature checks. Its default paired/shared-source build is not authority to build the independent customer checkout from Play source. Preserve the equivalent gates when composing the reviewed independent customer procedure; generate its updater metadata from the actual final signed customer APK with its maintained scripts/make_update_json.py contract. Do not intercept or disable checks.

Record a proposed unused versionCode above the confirmed Play maximum, actual source commits, release notes, exact customer APK alias/URL and owner-confirmed previous published customer code. A plan does not modify versions, invent URLs or establish a signed artifact. Final checks include compiled package/version/permissions, official signatures, APK/AAB payload audit, checksum/size metadata and upgrade compatibility. A debug diagnostic package is never a release substitute.

Preserve the existing folder contracts and immutable releases. The current independent Play output is D:\APK\Releases\YourIPTV\<version>\GooglePlay with the versioned AAB and release.json; the independent customer output retains its existing GitHub Releases folder, YourIPTV.apk alias, release.json, update.json and checksums. Do not overwrite older folders or silently relocate the customer contract into a shared-source pair.

The customer updater retains the canonical manually published YourIPTV.apk asset or approved versioned website APK. A local versioned filename is not a download URL. Attach the identical signed bytes under the expected alias with matching update.json. previousVersionCode controls optional/required prompts, not a minimum installed version or a sequential-upgrade requirement. Metadata cannot repair an unreachable old updater endpoint by itself.

## Manual publication and protected Play testing

Confirm the correct repository/path/branch in GitHub Desktop before each approved source publication. Do not assume the hosted default branch or workflow state from a cached origin/HEAD. Do not retag an old source commit or replace an existing release asset. If Desktop cannot perform a release-asset or hosted workflow action, report it as pending; no forbidden-interface workaround is authorized.

Play upload/submission is separate from GitHub source publication. Preserve the existing closed-testing track, all testers/groups, opt-in links, signing and protection settings. A new verified release must not reset testing. Source changes, uploads and review submission do not establish Google approval or a live production release.

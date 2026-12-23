# Owner-managed recovery

This local tool signs device-specific policies for private, owner-enrolled
customer installations. It never accesses APK signing keys and has no network
endpoint. Python and `cryptography` must already be available. Public Google Play
delivery does not accept these policies.

There is no recovery button, menu or separate screen. Enter an authorized owner
credential in the app's existing protected PIN field. A policy covers Settings,
parental controls or both. Saved PIN hashes, playlists, provider credentials,
favorites, history and unrelated settings are preserved.

## Private owner identity

Keep state, PIN files, policies and backups outside both repositories and release
archives. Restrict the state directory to the owner account using OS access
controls. On Windows, check its Security permissions: Python file modes do not
replace Windows ACLs. The private PEM is also encrypted with a passphrase. Never
put that passphrase in command arguments, environment variables or source.

Initialize explicitly once, choosing a new absolute private directory whose
parent exists:

```text
py owner_recovery.py --state D:\PrivateRecovery\YourIPTV init
py owner_recovery.py --state D:\PrivateRecovery\YourIPTV public-key
```

This creates a separate RSA-3072 recovery authorization identity. It does not
create, replace or access an application signing key. Initialization refuses an
existing directory. Imports and builds never generate an owner key. Back up the
encrypted key and registry privately, keeping its passphrase separately. No
private key is sent to a device.

## Register an authenticated managed device

First enroll the device in the owner's authenticated Android management system.
Then explicitly register it centrally:

```text
py owner_recovery.py --state D:\PrivateRecovery\YourIPTV register-managed-device --label "Owner TV" --confirm-managed-enrollment
```

The command returns a random device ID. Assign it only to this enrolled device.
Alternatively supply an existing 32-byte base64url management ID with
`--device-id`. Unknown and revoked devices cannot receive policies. This CLI
does not enroll Android devices or attest their hardware identity; the owner's
authenticated management system supplies that authority.

## Issue a policy

Store the owner credential as 6 to 20 ASCII digits in a private file, with an
optional final newline. Do not put it in command arguments. One centrally held
credential can serve an approved cohort; every policy remains separately signed
and bound to one device. No shared override is embedded in an APK or accepted
on an unmanaged device.

```text
py owner_recovery.py --state D:\PrivateRecovery\YourIPTV issue-pin-policy --device DEVICE_ID --scope BOTH --mode CREDENTIAL --pin-file D:\PrivateRecovery\owner-pin.txt --output D:\PrivateRecovery\owner-tv-policy.json
```

`CREDENTIAL` allows repeated authorization until expiry: 30 days by default,
at most 366 days. Set a shorter lifetime with `--ttl SECONDS`. For one-time support
authorization use `--mode ONE_TIME`, at most 900 seconds. Its authorization ID
is durably consumed on successful use.

The private JSON contains these Android application-restriction values:

- `youriptv_recovery_owner_public_key`: public SPKI DER, base64url encoded.
- `youriptv_recovery_device_id`: this enrolled device's ID.
- `youriptv_recovery_authorization`: its signed `YRP1` policy.

Provision these through the enrolled device's authenticated OS management
configuration. Do not paste JSON into the PIN field. Enter the numeric credential
there after the policy is provisioned. An ordinary user file or a public key
inside a token cannot establish management trust.

Local and remote recovery use the same trusted management channel. A provisioned
policy can work offline until expiry, and a one-time policy only once. The device
clock must be reasonably accurate. No management server or vendor integration is
deployed by this tool. Without authenticated Android management, managed recovery
is unavailable; ordinary per-install Admin protection continues to apply.

## Registry and revocation

```text
py owner_recovery.py --state D:\PrivateRecovery\YourIPTV status
py owner_recovery.py --state D:\PrivateRecovery\YourIPTV revoke --device-id DEVICE_ID
```

Registry revocation stops new issuance. Also remove or replace the policy through
authenticated management to revoke a cached policy before expiry. Revocation of
an offline device is not instantaneous. A lost owner key cannot be replaced on
enrolled devices through an unauthenticated request.

Outputs are private and never overwritten. Registry writes use a process lock
and atomic replacement. A failed export may leave an issued-policy record; use a
fresh output name for a new policy. Do not run concurrent owner commands. If an
interruption leaves `.owner.lock`, confirm the process has stopped before
manually removing that stale lock.

## Signature format

`YRP1.base64url(payload).base64url(signature)` uses RSA PKCS#1 v1.5 with SHA-256
through the established library. Keys are RSA-3072 to RSA-8192, exponent 65537.
The UTF-8 payload has exactly 12 newline-separated fields, no final newline:

```text
YRP1
youriptv-managed-pin-v1
com.youriptv.app
deviceId
authorizationId
scope
issuedAtUnixSeconds
expiresAtUnixSeconds
ownerKeyId
salt
codeHash
mode
```

Device ID, authorization ID and salt encode 32 bytes as canonical base64url. Key
ID is lowercase SHA-256 of SPKI DER. Code hash is lowercase SHA-256 of UTF-8
`youriptv-managed-pin-v1:deviceId:salt:numericPIN`. The app checks the separately
trusted management key and device ID, signature, scope, expiry, failed-attempt
limits and one-time consumption before granting protected access.

The lower-level `YRC1`/`YRT1` challenge helpers remain for protocol verification
and future management adapters. They do not add app UI or an enrollment endpoint;
the current integration uses OS-managed `YRP1` policies and the existing PIN field.

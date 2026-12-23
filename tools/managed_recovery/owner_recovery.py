"""Private, offline owner authorization for enrolled YourIPTV installations.

Uses the established RSA/SHA-256 signature primitive through cryptography. It
never reads application-signing keys and has no network or device-control code.
"""

from __future__ import annotations

import argparse
import base64
from contextlib import contextmanager
import getpass
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import sys
import time
import uuid

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa


REQUEST_PREFIX = "YRC1"
TOKEN_PREFIX = "YRT1"
SIGNING_DOMAIN = "youriptv-managed-recovery-v1"
APPLICATION_ID = "com.youriptv.app"
MAX_LIFETIME = 900
PIN_POLICY_DOMAIN = "youriptv-managed-pin-v1"
MAX_CREDENTIAL_LIFETIME = 366 * 24 * 60 * 60
PIN_PATTERN = re.compile(r"[0-9]{6,20}\Z")
SCOPES = frozenset(("ENROLL", "SETTINGS", "PARENTAL", "BOTH"))
RECOVERY_SCOPES = SCOPES - {"ENROLL"}
ID_PATTERN = re.compile(r"[A-Za-z0-9_-]{43}\Z")
KEY_PATTERN = re.compile(r"[0-9a-f]{64}\Z")
NUMBER_PATTERN = re.compile(r"[1-9][0-9]{0,10}\Z")


class RecoveryError(ValueError):
    """An invalid request or owner operation; do not issue authorization."""


def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).decode("ascii").rstrip("=")


def decode_id(value: str) -> bytes:
    if not ID_PATTERN.fullmatch(value):
        raise RecoveryError("Installation ID and nonce must encode 32 bytes.")
    decoded = base64.urlsafe_b64decode(value + "=")
    if len(decoded) != 32 or b64url(decoded) != value:
        raise RecoveryError("Installation ID or nonce has a noncanonical encoding.")
    return decoded


def key_id(public_key: rsa.RSAPublicKey) -> str:
    encoded = public_key.public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo
    )
    return hashlib.sha256(encoded).hexdigest()


def validate_key(key: rsa.RSAPrivateKey) -> None:
    if (not isinstance(key, rsa.RSAPrivateKey) or not 3072 <= key.key_size <= 8192
            or key.public_key().public_numbers().e != 65537):
        raise RecoveryError("Recovery identity must be RSA-3072 to RSA-8192 with exponent 65537.")


def parse_request(value: str, *, now: int, expected_key_id: str) -> dict:
    if len(value) > 512 or value != value.strip():
        raise RecoveryError("Invalid challenge length or whitespace.")
    fields = value.split(".")
    if len(fields) != 7 or fields[0] != REQUEST_PREFIX:
        raise RecoveryError("Expected a YRC1 recovery challenge.")
    _, installation, nonce, scope, created, expires, owner_key_id = fields
    decode_id(installation)
    decode_id(nonce)
    if scope not in SCOPES:
        raise RecoveryError("Unsupported recovery scope.")
    if not NUMBER_PATTERN.fullmatch(created) or not NUMBER_PATTERN.fullmatch(expires):
        raise RecoveryError("Challenge timestamps must be canonical Unix seconds.")
    created_at, expires_at = int(created), int(expires)
    if not (0 < expires_at - created_at <= MAX_LIFETIME):
        raise RecoveryError("Challenge lifetime must be no longer than 15 minutes.")
    if created_at > now + 30 or expires_at <= now:
        raise RecoveryError("Challenge is expired or device clock is ahead; create a new challenge.")
    if not KEY_PATTERN.fullmatch(owner_key_id) or owner_key_id != expected_key_id:
        raise RecoveryError("Challenge does not use this owner's recovery identity.")
    return {
        "installation_id": installation,
        "nonce": nonce,
        "scope": scope,
        "created_at": created_at,
        "expires_at": expires_at,
        "owner_key_id": owner_key_id,
    }


def make_token(request: dict, key: rsa.RSAPrivateKey, *, now: int, lifetime: int) -> str:
    validate_key(key)
    if not 1 <= lifetime <= MAX_LIFETIME:
        raise RecoveryError("Authorization lifetime must be between 1 and 900 seconds.")
    if key_id(key.public_key()) != request["owner_key_id"]:
        raise RecoveryError("Recovery key does not match the challenge.")
    expires_at = min(now + lifetime, request["expires_at"])
    if expires_at <= now or now < request["created_at"] - 30:
        raise RecoveryError("Challenge is expired or device clock is ahead.")
    payload = "\n".join((
        TOKEN_PREFIX, SIGNING_DOMAIN, APPLICATION_ID,
        request["installation_id"], request["nonce"], request["scope"],
        str(now), str(expires_at), request["owner_key_id"],
    )).encode("utf-8")
    signature = key.sign(payload, padding.PKCS1v15(), hashes.SHA256())
    return TOKEN_PREFIX + "." + b64url(payload) + "." + b64url(signature)


def make_pin_policy(device_id: str, scope: str, pin: str, key: rsa.RSAPrivateKey,
                    *, now: int, lifetime: int, mode: str) -> tuple[str, str]:
    validate_key(key)
    decode_id(device_id)
    if scope not in RECOVERY_SCOPES or mode not in ("CREDENTIAL", "ONE_TIME"):
        raise RecoveryError("Invalid managed PIN policy scope or mode.")
    maximum = MAX_LIFETIME if mode == "ONE_TIME" else MAX_CREDENTIAL_LIFETIME
    if not 1 <= lifetime <= maximum:
        raise RecoveryError("Policy lifetime exceeds the permitted limit for its mode.")
    if not PIN_PATTERN.fullmatch(pin):
        raise RecoveryError("Managed owner PIN must contain 6 to 20 ASCII digits.")
    authorization_id = b64url(secrets.token_bytes(32))
    salt = b64url(secrets.token_bytes(32))
    code_hash = hashlib.sha256((
        PIN_POLICY_DOMAIN + ":" + device_id + ":" + salt + ":" + pin
    ).encode("utf-8")).hexdigest()
    payload = "\n".join((
        "YRP1", PIN_POLICY_DOMAIN, APPLICATION_ID, device_id, authorization_id,
        scope, str(now), str(now + lifetime), key_id(key.public_key()), salt,
        code_hash, mode,
    )).encode("utf-8")
    signature = key.sign(payload, padding.PKCS1v15(), hashes.SHA256())
    return "YRP1." + b64url(payload) + "." + b64url(signature), authorization_id


def private_path(value: str) -> Path:
    path = Path(value).expanduser()
    if not path.is_absolute():
        raise RecoveryError("Use an absolute private path outside the source repositories.")
    resolved = path.resolve()
    source = Path(__file__).resolve().parents[2]
    for forbidden in (source, source.parent / "YourIPTV"):
        if resolved == forbidden or forbidden in resolved.parents:
            raise RecoveryError("Recovery state and request/token files must stay outside source repositories.")
    return resolved


def write_new(path: Path, contents: bytes) -> None:
    try:
        with path.open("xb") as output:
            output.write(contents)
    except FileExistsError as error:
        raise RecoveryError("Output already exists; use a new filename.") from error
    os.chmod(path, 0o600)


def save_registry(state: Path, registry: dict) -> None:
    temporary = state / (".registry." + uuid.uuid4().hex + ".new")
    encoded = (json.dumps(registry, indent=2, sort_keys=True) + "\n").encode("utf-8")
    try:
        write_new(temporary, encoded)
        os.replace(temporary, state / "registry.json")
    finally:
        if temporary.exists():
            temporary.unlink()


@contextmanager
def registry_lock(state: Path):
    """Fail closed rather than race two owner registry updates."""
    lock = state / ".owner.lock"
    try:
        descriptor = os.open(lock, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
    except FileExistsError as error:
        raise RecoveryError("Another owner operation holds the registry lock. Do not run operations concurrently.") from error
    try:
        os.write(descriptor, str(os.getpid()).encode("ascii"))
        yield
    finally:
        os.close(descriptor)
        lock.unlink()


def public_identity(state: Path, registry: dict) -> dict:
    try:
        public_key = serialization.load_pem_public_key((state / "owner-public.pem").read_bytes())
    except (OSError, ValueError, TypeError) as error:
        raise RecoveryError("Cannot read the recovery public key.") from error
    if (not isinstance(public_key, rsa.RSAPublicKey) or not 3072 <= public_key.key_size <= 8192
            or public_key.public_numbers().e != 65537
            or key_id(public_key) != registry["owner_key_id"]):
        raise RecoveryError("Public key does not match the owner registry.")
    return {
        "owner_key_id": registry["owner_key_id"],
        "public_key_der_base64": base64.b64encode(public_key.public_bytes(
            serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo
        )).decode("ascii"),
    }


def load_registry(state: Path) -> dict:
    try:
        value = json.loads((state / "registry.json").read_text(encoding="utf-8"))
    except (OSError, ValueError) as error:
        raise RecoveryError("Cannot read the private registry; do not create a replacement identity.") from error
    if (not isinstance(value, dict) or value.get("format") != 1
            or not KEY_PATTERN.fullmatch(str(value.get("owner_key_id", "")))
            or not isinstance(value.get("devices"), dict)
            or not isinstance(value.get("issued_requests"), list)
            or any(not isinstance(item, str) or not KEY_PATTERN.fullmatch(item)
                   for item in value["issued_requests"])):
        raise RecoveryError("Invalid private registry.")
    for device_id, device in value["devices"].items():
        decode_id(device_id)
        if not isinstance(device, dict) or device.get("status") not in ("pending", "active", "revoked"):
            raise RecoveryError("Invalid device registry record.")
        if not isinstance(device.get("label"), str) or not 1 <= len(device["label"]) <= 100:
            raise RecoveryError("Invalid device label in registry.")
    return value


def load_key(state: Path, password: bytes, expected_key_id: str) -> rsa.RSAPrivateKey:
    try:
        encoded = (state / "owner-private.pem").read_bytes()
        key = serialization.load_pem_private_key(encoded, password=password)
    except (OSError, ValueError, TypeError) as error:
        raise RecoveryError("Cannot unlock the recovery identity; key or passphrase is incorrect.") from error
    validate_key(key)
    if key_id(key.public_key()) != expected_key_id:
        raise RecoveryError("Private key does not match the registry.")
    return key


def require_active(registry: dict, request: dict) -> dict:
    device = registry["devices"].get(request["installation_id"])
    if device is None or device.get("status") != "active":
        raise RecoveryError("Device is not actively enrolled; unknown, pending and revoked devices cannot recover.")
    if request["scope"] not in RECOVERY_SCOPES:
        raise RecoveryError("Use enroll for an enrollment challenge.")
    return device


def read_challenge(path: Path, registry: dict, *, now: int) -> tuple[str, dict]:
    if path.stat().st_size > 514:
        raise RecoveryError("Challenge file is too large.")
    # A final file newline is permitted; protocol fields themselves have no whitespace.
    value = path.read_text(encoding="utf-8").removesuffix("\n").removesuffix("\r")
    return value, parse_request(value, now=now, expected_key_id=registry["owner_key_id"])


def issue(args: argparse.Namespace, state: Path, registry: dict, *, now: int) -> None:
    request_text, request = read_challenge(private_path(args.request_file), registry, now=now)
    output = private_path(args.output)
    if output.exists() or not output.parent.is_dir():
        raise RecoveryError("Choose a new output filename in an existing private directory.")
    installation = request["installation_id"]
    if args.command == "enroll":
        if request["scope"] != "ENROLL" or args.confirm_installation != installation:
            raise RecoveryError("Enrollment requires an ENROLL challenge and matching --confirm-installation.")
        existing = registry["devices"].get(installation)
        if existing and not (existing["status"] == "revoked" and args.reapprove_revoked):
            raise RecoveryError("Device already exists; active or pending enrollment cannot be silently replaced.")
        if not args.confirm_device_authority:
            raise RecoveryError("Confirm enrollment through the device's local Admin or authenticated management configuration.")
        label = args.label.strip()
        if not label or len(label) > 100 or any(ord(char) < 32 for char in label):
            raise RecoveryError("Use a device label of 1 to 100 printable characters.")
    else:
        require_active(registry, request)
    request_hash = hashlib.sha256(request_text.encode("utf-8")).hexdigest()
    if request_hash in registry.get("issued_requests", []):
        raise RecoveryError("This challenge was already authorized; request a fresh challenge.")
    print("Device: " + (label if args.command == "enroll" else registry["devices"][installation]["label"]))
    print("Installation: " + installation)
    print("Requested scope: " + request["scope"])
    key = load_key(state, getpass.getpass("Recovery identity passphrase: ").encode("utf-8"), registry["owner_key_id"])
    token = make_token(request, key, now=now, lifetime=args.lifetime)
    if args.command == "enroll":
        registry["devices"][installation] = {
            "label": label, "status": "pending", "approved_at": now,
            "enrollment_challenge_sha256": request_hash,
        }
    registry.setdefault("issued_requests", []).append(request_hash)
    registry["last_authorization_at"] = now
    # Persist refusal of duplicate authorization before exporting a usable token.
    save_registry(state, registry)
    write_new(output, (token + "\n").encode("ascii"))
    print("Authorization saved to the private output file. It is device-specific and expires within 15 minutes.")
    if args.command == "enroll":
        print("After the app accepts enrollment, run activate for this installation. Recovery remains blocked until then.")


def initialize(state: Path) -> None:
    if state.exists():
        raise RecoveryError("State directory already exists; initialization never replaces an owner identity.")
    password = getpass.getpass("New recovery identity passphrase (at least 12 characters): ")
    if len(password) < 12:
        raise RecoveryError("Use a recovery identity passphrase of at least 12 characters.")
    if getpass.getpass("Repeat recovery identity passphrase: ") != password:
        raise RecoveryError("Passphrases do not match.")
    # Only this explicitly invoked command creates an owner authorization key.
    key = rsa.generate_private_key(public_exponent=65537, key_size=3072)
    encoded = key.private_bytes(
        serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
        serialization.BestAvailableEncryption(password.encode("utf-8")),
    )
    state.mkdir(mode=0o700, parents=False)
    write_new(state / "owner-private.pem", encoded)
    write_new(state / "owner-public.pem", key.public_key().public_bytes(
        serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo
    ))
    identity = key_id(key.public_key())
    save_registry(state, {"format": 1, "owner_key_id": identity, "devices": {}, "issued_requests": []})
    print("Created a separate recovery authorization identity. Application signing keys were not accessed.")
    print("Public key ID: " + identity)
    print("Protect this directory with OS account permissions; back up its encrypted private key and registry privately.")


def register_managed_device(args: argparse.Namespace, state: Path, registry: dict, *, now: int) -> None:
    if not args.confirm_managed_enrollment:
        raise RecoveryError("Confirm enrollment in the owner's authenticated device management system.")
    device_id = args.device_id or b64url(secrets.token_bytes(32))
    decode_id(device_id)
    label = args.label.strip()
    if not label or len(label) > 100 or any(ord(character) < 32 for character in label):
        raise RecoveryError("Use a device label of 1 to 100 printable characters.")
    if device_id in registry["devices"]:
        raise RecoveryError("This device ID is already registered; existing devices cannot be silently replaced.")
    registry["devices"][device_id] = {
        "label": label, "status": "active", "enrollment": "owner-confirmed-authenticated-management",
        "registered_at": now,
    }
    save_registry(state, registry)
    print("Registered device ID: " + device_id)
    print("Assign this ID only to the corresponding enrolled device in its authenticated management configuration.")


def issue_pin_policy(args: argparse.Namespace, state: Path, registry: dict, *, now: int) -> None:
    decode_id(args.device)
    device = registry["devices"].get(args.device)
    if (device is None or device.get("status") != "active"
            or device.get("enrollment") != "owner-confirmed-authenticated-management"):
        raise RecoveryError("Managed PIN policies require an active, explicitly registered managed device.")
    output = private_path(args.output)
    if output.exists() or not output.parent.is_dir():
        raise RecoveryError("Choose a new private output file in an existing directory.")
    pin_file = private_path(args.pin_file)
    if pin_file.stat().st_size > 22:
        raise RecoveryError("PIN file is too large.")
    try:
        pin = pin_file.read_text(encoding="ascii").removesuffix("\n").removesuffix("\r")
    except UnicodeError as error:
        raise RecoveryError("PIN file must contain only 6 to 20 ASCII digits and an optional final newline.") from error
    if not PIN_PATTERN.fullmatch(pin):
        raise RecoveryError("PIN file must contain only 6 to 20 ASCII digits and an optional final newline.")
    lifetime = args.ttl if args.ttl is not None else (MAX_LIFETIME if args.mode == "ONE_TIME" else 30 * 86400)
    maximum = MAX_LIFETIME if args.mode == "ONE_TIME" else MAX_CREDENTIAL_LIFETIME
    if not 1 <= lifetime <= maximum:
        raise RecoveryError("Policy lifetime exceeds the permitted limit for its mode.")
    print("Managed device: " + device["label"])
    print("Scope: " + args.scope + "; mode: " + args.mode)
    key = load_key(state, getpass.getpass("Recovery identity passphrase: ").encode("utf-8"), registry["owner_key_id"])
    token, authorization_id = make_pin_policy(
        args.device, args.scope, pin, key, now=now, lifetime=lifetime, mode=args.mode,
    )
    configuration = {
        "youriptv_recovery_owner_public_key": b64url(key.public_key().public_bytes(
            serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo
        )),
        "youriptv_recovery_device_id": args.device,
        "youriptv_recovery_authorization": token,
    }
    device["last_policy_id"] = authorization_id
    device["last_policy_scope"] = args.scope
    device["last_policy_mode"] = args.mode
    device["last_policy_expires_at"] = now + lifetime
    save_registry(state, registry)
    write_new(output, (json.dumps(configuration, indent=2) + "\n").encode("utf-8"))
    print("Signed managed configuration saved privately. Provision it through the enrolled device's authenticated management system.")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--state", required=True, help="Absolute private state directory outside source repositories")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("init", help="Explicitly create a new, separate encrypted recovery identity")
    commands.add_parser("status", help="Show the local device registry and public identity")
    commands.add_parser("public-key", help="Export public-key JSON for Admin-confirmed or managed enrollment")
    register = commands.add_parser("register-managed-device", help="Explicitly register an owner-enrolled managed device")
    register.add_argument("--label", required=True)
    register.add_argument("--device-id", help="Existing management-assigned 32-byte base64url ID; otherwise create one")
    register.add_argument("--confirm-managed-enrollment", action="store_true", required=True)
    policy = commands.add_parser("issue-pin-policy", help="Sign a device-specific policy for authenticated management provisioning")
    policy.add_argument("--device", required=True)
    policy.add_argument("--scope", choices=sorted(RECOVERY_SCOPES), required=True)
    policy.add_argument("--mode", choices=("CREDENTIAL", "ONE_TIME"), default="CREDENTIAL")
    policy.add_argument("--ttl", type=int, help="Lifetime in seconds; default 30 days, or 900 seconds for ONE_TIME")
    policy.add_argument("--pin-file", required=True, help="Private external file containing 6 to 20 numeric digits")
    policy.add_argument("--output", required=True, help="New private managed-configuration JSON file")
    for name in ("enroll", "authorize"):
        command = commands.add_parser(name)
        command.add_argument("--request-file", required=True)
        command.add_argument("--output", required=True)
        command.add_argument("--lifetime", type=int, default=600)
        if name == "enroll":
            command.add_argument("--label", required=True)
            command.add_argument("--confirm-installation", required=True)
            command.add_argument("--confirm-device-authority", action="store_true")
            command.add_argument("--reapprove-revoked", action="store_true")
    activate = commands.add_parser("activate", help="Confirm that the app accepted owner enrollment")
    activate.add_argument("--device-id", required=True)
    activate.add_argument("--confirm-accepted", action="store_true", required=True)
    revoke = commands.add_parser("revoke", help="Refuse any further recovery authorization for an installation")
    revoke.add_argument("--device-id", required=True)
    args = parser.parse_args(argv)
    try:
        state = private_path(args.state)
        if args.command == "init":
            initialize(state)
            return 0
        with registry_lock(state):
            registry = load_registry(state)
            if args.command == "status":
                print(json.dumps({"owner_key_id": registry["owner_key_id"], "devices": registry["devices"]}, indent=2))
            elif args.command == "public-key":
                print(json.dumps(public_identity(state, registry), indent=2))
            elif args.command == "register-managed-device":
                register_managed_device(args, state, registry, now=int(time.time()))
            elif args.command == "issue-pin-policy":
                issue_pin_policy(args, state, registry, now=int(time.time()))
            elif args.command in ("enroll", "authorize"):
                issue(args, state, registry, now=int(time.time()))
            else:
                decode_id(args.device_id)
                device = registry["devices"].get(args.device_id)
                if device is None:
                    raise RecoveryError("Unknown installation ID.")
                if args.command == "activate":
                    if device["status"] != "pending":
                        raise RecoveryError("Only a pending enrollment can be activated.")
                    device["status"] = "active"
                    device["activated_at"] = int(time.time())
                else:
                    device["status"] = "revoked"
                    device["revoked_at"] = int(time.time())
                save_registry(state, registry)
                print("Local device authorization registry updated.")
        return 0
    except (RecoveryError, OSError) as error:
        print("Recovery refused: " + str(error), file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())

"""Focused owner-tool tests. Test identities are ephemeral, never owner keys."""

import argparse
import base64
from contextlib import redirect_stdout
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa

import owner_recovery as recovery


class OwnerRecoveryTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.key = rsa.generate_private_key(public_exponent=65537, key_size=3072)
        cls.identity = recovery.key_id(cls.key.public_key())
        cls.installation = recovery.b64url(bytes(range(32)))
        cls.nonce = recovery.b64url(bytes(reversed(range(32))))
        cls.now = 1_800_000_000

    def request(self, scope="SETTINGS", *, created=None, expires=None, identity=None):
        return ".".join((
            "YRC1", self.installation, self.nonce, scope,
            str(self.now if created is None else created),
            str(self.now + 900 if expires is None else expires),
            self.identity if identity is None else identity,
        ))

    def parse(self, value):
        return recovery.parse_request(value, now=self.now, expected_key_id=self.identity)

    def test_interoperable_domain_bound_payload_and_standard_signature(self):
        request = self.parse(self.request())
        token = recovery.make_token(request, self.key, now=self.now, lifetime=600)
        prefix, encoded, encoded_signature = token.split(".")
        payload = base64.urlsafe_b64decode(encoded + "=" * (-len(encoded) % 4))
        signature = base64.urlsafe_b64decode(encoded_signature + "=" * (-len(encoded_signature) % 4))
        expected = "\n".join((
            "YRT1", "youriptv-managed-recovery-v1", "com.youriptv.app",
            self.installation, self.nonce, "SETTINGS", str(self.now), str(self.now + 600), self.identity,
        )).encode("utf-8")
        self.assertEqual(prefix, "YRT1")
        self.assertEqual(payload, expected)
        self.assertLess(len(token), 4096)
        self.key.public_key().verify(signature, payload, padding.PKCS1v15(), hashes.SHA256())
        with self.assertRaises(InvalidSignature):
            self.key.public_key().verify(signature, payload.replace(b"SETTINGS", b"PARENTAL"), padding.PKCS1v15(), hashes.SHA256())

    def test_request_expiry_scope_owner_and_clock_rejections(self):
        for value in (
            self.request(scope="UNKNOWN"),
            self.request(expires=self.now),
            self.request(expires=self.now + 901),
            self.request(created=self.now + 31, expires=self.now + 900),
            self.request(identity="0" * 64),
            " " + self.request(),
            self.request().replace(str(self.now), "0" + str(self.now), 1),
        ):
            with self.subTest(value=value), self.assertRaises(recovery.RecoveryError):
                self.parse(value)

    def test_noncanonical_device_identifiers_are_rejected(self):
        for value in (self.installation + "=", self.installation[:-1], "/" * 43, self.installation[:-1] + "B"):
            with self.subTest(value=value), self.assertRaises(recovery.RecoveryError):
                recovery.decode_id(value)

    def test_token_never_exceeds_pending_challenge_or_lifetime(self):
        request = self.parse(self.request(expires=self.now + 40))
        token = recovery.make_token(request, self.key, now=self.now, lifetime=600)
        encoded = token.split(".")[1]
        payload = base64.urlsafe_b64decode(encoded + "=" * (-len(encoded) % 4)).decode("ascii").split("\n")
        self.assertEqual(payload[7], str(self.now + 40))
        for duration in (0, 901):
            with self.assertRaises(recovery.RecoveryError):
                recovery.make_token(request, self.key, now=self.now, lifetime=duration)

    def test_unknown_pending_revoked_and_enrollment_requests_fail_authorize(self):
        request = self.parse(self.request())
        for status in (None, "pending", "revoked"):
            devices = {} if status is None else {self.installation: {"status": status}}
            with self.subTest(status=status), self.assertRaises(recovery.RecoveryError):
                recovery.require_active({"devices": devices}, request)
        registry = {"devices": {self.installation: {"status": "active"}}}
        self.assertEqual(recovery.require_active(registry, request)["status"], "active")
        with self.assertRaises(recovery.RecoveryError):
            recovery.require_active(registry, self.parse(self.request(scope="ENROLL")))

    def test_private_state_and_exchange_cannot_be_inside_source(self):
        source = Path(recovery.__file__).resolve().parents[2]
        for path in (source / "secret.pem", source.parent / "YourIPTV" / "state", Path("relative-state")):
            with self.subTest(path=path), self.assertRaises(recovery.RecoveryError):
                recovery.private_path(str(path))

    def test_encrypted_identity_public_export_and_wrong_password(self):
        with tempfile.TemporaryDirectory() as temporary:
            state = Path(temporary)
            secret = b"ephemeral-test-passphrase"
            (state / "owner-private.pem").write_bytes(self.key.private_bytes(
                serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                serialization.BestAvailableEncryption(secret),
            ))
            (state / "owner-public.pem").write_bytes(self.key.public_key().public_bytes(
                serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo,
            ))
            registry = {"format": 1, "owner_key_id": self.identity, "devices": {}, "issued_requests": []}
            recovery.save_registry(state, registry)
            self.assertEqual(recovery.load_registry(state), registry)
            loaded = recovery.load_key(state, secret, self.identity)
            self.assertEqual(loaded.public_key().public_numbers(), self.key.public_key().public_numbers())
            with self.assertRaises(recovery.RecoveryError):
                recovery.load_key(state, b"wrong", self.identity)
            public = recovery.public_identity(state, registry)
            imported = serialization.load_der_public_key(base64.b64decode(public["public_key_der_base64"]))
            self.assertEqual(recovery.key_id(imported), self.identity)

    def test_duplicate_challenge_and_concurrent_registry_updates_fail_closed(self):
        with tempfile.TemporaryDirectory() as temporary:
            state = Path(temporary)
            secret = "ephemeral-test-passphrase"
            (state / "owner-private.pem").write_bytes(self.key.private_bytes(
                serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                serialization.BestAvailableEncryption(secret.encode()),
            ))
            request_file = state / "request.txt"
            request_file.write_text(self.request(), encoding="utf-8")
            registry = {
                "format": 1, "owner_key_id": self.identity,
                "devices": {self.installation: {"status": "active", "label": "Test device"}},
                "issued_requests": [],
            }
            arguments = argparse.Namespace(command="authorize", request_file=str(request_file), output=str(state / "token.txt"), lifetime=600)
            with patch.object(recovery.getpass, "getpass", return_value=secret), redirect_stdout(io.StringIO()):
                recovery.issue(arguments, state, registry, now=self.now)
                self.assertTrue((state / "token.txt").read_text().startswith("YRT1."))
                arguments.output = str(state / "second-token.txt")
                with self.assertRaises(recovery.RecoveryError):
                    recovery.issue(arguments, state, registry, now=self.now)
            with recovery.registry_lock(state):
                with self.assertRaises(recovery.RecoveryError):
                    with recovery.registry_lock(state):
                        self.fail("A second registry writer acquired the lock.")
            self.assertFalse((state / ".owner.lock").exists())

    def test_managed_pin_policy_interoperable_fields_signature_and_hash(self):
        token, authorization_id = recovery.make_pin_policy(
            self.installation, "BOTH", "4927816043", self.key,
            now=self.now, lifetime=30 * 86400, mode="CREDENTIAL",
        )
        prefix, encoded, encoded_signature = token.split(".")
        payload = base64.urlsafe_b64decode(encoded + "=" * (-len(encoded) % 4))
        signature = base64.urlsafe_b64decode(encoded_signature + "=" * (-len(encoded_signature) % 4))
        fields = payload.decode("ascii").split("\n")
        self.assertEqual(prefix, "YRP1")
        self.assertEqual(len(fields), 12)
        self.assertEqual(fields[:4], ["YRP1", "youriptv-managed-pin-v1", "com.youriptv.app", self.installation])
        self.assertEqual(fields[4:9], [authorization_id, "BOTH", str(self.now), str(self.now + 30 * 86400), self.identity])
        recovery.decode_id(fields[4])
        recovery.decode_id(fields[9])
        expected_hash = recovery.hashlib.sha256((
            "youriptv-managed-pin-v1:" + self.installation + ":" + fields[9] + ":4927816043"
        ).encode()).hexdigest()
        self.assertEqual(fields[10:], [expected_hash, "CREDENTIAL"])
        self.assertNotIn(b"4927816043", payload)
        self.key.public_key().verify(signature, payload, padding.PKCS1v15(), hashes.SHA256())

    def test_policy_rejects_invalid_pin_scope_mode_and_overlong_authorization(self):
        for pin, scope, mode, lifetime in (
            ("12345", "BOTH", "CREDENTIAL", 600),
            ("1" * 21, "BOTH", "CREDENTIAL", 600),
            ("１２３４５６", "BOTH", "CREDENTIAL", 600),
            ("123456", "ENROLL", "CREDENTIAL", 600),
            ("123456", "BOTH", "OTHER", 600),
            ("123456", "BOTH", "ONE_TIME", 901),
            ("123456", "BOTH", "CREDENTIAL", recovery.MAX_CREDENTIAL_LIFETIME + 1),
        ):
            with self.subTest(scope=scope, mode=mode, lifetime=lifetime), self.assertRaises(recovery.RecoveryError):
                recovery.make_pin_policy(self.installation, scope, pin, self.key, now=self.now, lifetime=lifetime, mode=mode)

    def test_managed_registration_requires_explicit_enrollment_and_never_replaces(self):
        with tempfile.TemporaryDirectory() as temporary, redirect_stdout(io.StringIO()):
            state = Path(temporary)
            registry = {"format": 1, "owner_key_id": self.identity, "devices": {}, "issued_requests": []}
            args = argparse.Namespace(device_id=self.installation, label="Test TV", confirm_managed_enrollment=False)
            with self.assertRaises(recovery.RecoveryError):
                recovery.register_managed_device(args, state, registry, now=self.now)
            args.confirm_managed_enrollment = True
            recovery.register_managed_device(args, state, registry, now=self.now)
            self.assertEqual(recovery.load_registry(state)["devices"][self.installation]["status"], "active")
            with self.assertRaises(recovery.RecoveryError):
                recovery.register_managed_device(args, state, registry, now=self.now)

    def test_pin_policy_export_is_private_and_rejects_unmanaged_or_revoked_devices(self):
        with tempfile.TemporaryDirectory() as temporary:
            state = Path(temporary)
            pin = "6509471832"
            secret = "ephemeral-test-passphrase"
            (state / "owner-private.pem").write_bytes(self.key.private_bytes(
                serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                serialization.BestAvailableEncryption(secret.encode()),
            ))
            pin_file = state / "pin.txt"
            pin_file.write_text(pin + "\n", encoding="ascii")
            args = argparse.Namespace(
                device=self.installation, output=str(state / "policy.json"), pin_file=str(pin_file),
                scope="PARENTAL", mode="ONE_TIME", ttl=None,
            )
            registry = {"format": 1, "owner_key_id": self.identity, "devices": {}, "issued_requests": []}
            for record in (
                None,
                {"status": "pending", "label": "Test TV", "enrollment": "owner-confirmed-authenticated-management"},
                {"status": "revoked", "label": "Test TV", "enrollment": "owner-confirmed-authenticated-management"},
                {"status": "active", "label": "Test TV"},
            ):
                registry["devices"] = {} if record is None else {self.installation: record}
                with self.assertRaises(recovery.RecoveryError):
                    recovery.issue_pin_policy(args, state, registry, now=self.now)
            registry["devices"] = {self.installation: {
                "status": "active", "label": "Test TV", "enrollment": "owner-confirmed-authenticated-management",
            }}
            captured = io.StringIO()
            with patch.object(recovery.getpass, "getpass", return_value=secret), redirect_stdout(captured):
                recovery.issue_pin_policy(args, state, registry, now=self.now)
            exported = (state / "policy.json").read_text(encoding="utf-8")
            self.assertNotIn(pin, exported)
            self.assertNotIn(pin, captured.getvalue())
            configuration = json.loads(exported)
            self.assertEqual(set(configuration), {
                "youriptv_recovery_owner_public_key", "youriptv_recovery_device_id", "youriptv_recovery_authorization",
            })
            self.assertEqual(configuration["youriptv_recovery_device_id"], self.installation)
            self.assertTrue(configuration["youriptv_recovery_authorization"].startswith("YRP1."))
            self.assertEqual(registry["devices"][self.installation]["last_policy_expires_at"], self.now + 900)

    def test_initialization_never_replaces_existing_identity_directory(self):
        with tempfile.TemporaryDirectory() as temporary, patch.object(recovery.rsa, "generate_private_key") as generate:
            with self.assertRaises(recovery.RecoveryError):
                recovery.initialize(Path(temporary))
            generate.assert_not_called()

    def test_enrollment_requires_authority_then_explicit_activation_and_revocation(self):
        with tempfile.TemporaryDirectory() as temporary:
            state = Path(temporary)
            secret = "ephemeral-test-passphrase"
            (state / "owner-private.pem").write_bytes(self.key.private_bytes(
                serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                serialization.BestAvailableEncryption(secret.encode()),
            ))
            request_file = state / "enroll-request.txt"
            request_file.write_text(self.request(scope="ENROLL"), encoding="utf-8")
            registry = {"format": 1, "owner_key_id": self.identity, "devices": {}, "issued_requests": []}
            recovery.save_registry(state, registry)
            args = argparse.Namespace(
                command="enroll", request_file=str(request_file), output=str(state / "enroll-token.txt"),
                lifetime=600, label="Test device", confirm_installation=self.installation,
                confirm_device_authority=False, reapprove_revoked=False,
            )
            with patch.object(recovery.getpass, "getpass", return_value=secret), redirect_stdout(io.StringIO()):
                with self.assertRaises(recovery.RecoveryError):
                    recovery.issue(args, state, registry, now=self.now)
                args.confirm_device_authority = True
                recovery.issue(args, state, registry, now=self.now)
                self.assertEqual(recovery.load_registry(state)["devices"][self.installation]["status"], "pending")
                self.assertEqual(recovery.main([
                    "--state", str(state), "activate", "--device-id", self.installation, "--confirm-accepted",
                ]), 0)
                self.assertEqual(recovery.load_registry(state)["devices"][self.installation]["status"], "active")
                self.assertEqual(recovery.main([
                    "--state", str(state), "revoke", "--device-id", self.installation,
                ]), 0)
                self.assertEqual(recovery.load_registry(state)["devices"][self.installation]["status"], "revoked")


if __name__ == "__main__":
    unittest.main()

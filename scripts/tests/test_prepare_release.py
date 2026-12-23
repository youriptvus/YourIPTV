import argparse
import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
import warnings
import zipfile
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import prepare_release as release


class ReleasePreparationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.home = Path(self.temp.name)
        self.root = self.home / 'source'
        self.root.mkdir()
        self.config = release.configuration(release.DEFAULT_CONFIG)
        (self.root / 'version.properties').write_text('versionName=1.1.2\nversionCode=53\n')
        self.terms = self.home / 'terms.private.json'
        self.terms.write_text('["violetwidget"]')
        self.notes = self.home / 'notes.txt'
        self.notes.write_text('Fixture release notes')
        self.args = argparse.Namespace(version='1.1.2', version_code=53, highest_play_code=52,
            previous_customer_code=52, play_history_confirmed=True, restricted_terms_file=self.terms,
            output_root=self.home / 'releases', release_notes=self.notes,
            customer_apk_url='https://github.com/youriptvus/YourIPTV/releases/download/v1.1.2/YourIPTV.apk',
            authorize_release=True, sdk=None, play_signing_properties=self.home / 'upload.private.properties',
            customer_signing_properties=self.home / 'customer.private.properties')
        self.args.play_signing_properties.write_text('fixture-only')
        self.args.customer_signing_properties.write_text('fixture-only')
        self.provenance = {'sourceCommit': '1' * 40, 'sourceFiles': 1, 'sourceAuditPassed': True}

    def tearDown(self):
        self.temp.cleanup()

    def plan(self):
        return release.release_plan(self.args, self.config, root=self.root,
                                   provenance=lambda *_: self.provenance)[0]

    def test_plan_has_both_variants_but_creates_no_release_files(self):
        plan = self.plan()
        self.assertEqual(plan['versionCode'], 53)
        self.assertIn('-Pdistribution=play', plan['buildCommands']['play'])
        self.assertIn('bundleRelease', plan['buildCommands']['play'])
        self.assertNotIn('bundleRelease', plan['buildCommands']['customer'])
        self.assertFalse(self.args.output_root.exists())

    def test_every_selected_release_build_uses_offline_dependency_resolution(self):
        for options, selected in (({}, {'play', 'customer'}),
                                  ({'distribution': 'both'}, {'play', 'customer'}),
                                  ({'distribution': 'play'}, {'play'})):
            with self.subTest(options=options):
                commands = release.build_commands(self.root, **options)
                self.assertEqual(set(commands), selected)
                for name, command in commands.items():
                    self.assertEqual(command.count('--offline'), 1)
                    self.assertIn('-Pdistribution=' + name, command)

    def test_android_resource_case_is_preserved_without_extracting(self):
        archive = self.home / 'case-sensitive.apk'
        with zipfile.ZipFile(archive, 'w') as stream:
            stream.writestr('res/a.png', b'first fixture')
            stream.writestr('res/A.png', b'second fixture')
        self.assertTrue(release.artifact_payload_audit(archive, ['violetwidget'])['passed'])

    def test_exact_duplicate_archive_member_is_rejected(self):
        archive = self.home / 'duplicate.apk'
        with warnings.catch_warnings():
            warnings.simplefilter('ignore', UserWarning)
            with zipfile.ZipFile(archive, 'w') as stream:
                stream.writestr('res/a.png', b'first fixture')
                stream.writestr('res/a.png', b'second fixture')
        with self.assertRaises(release.ReleaseError):
            release.artifact_payload_audit(archive, ['violetwidget'])

    def test_published_baseline_is_rejected_before_any_build(self):
        self.args.version = '1.1.1'
        self.args.version_code = 52
        with self.assertRaises(release.ReleaseError): self.plan()
        self.assertFalse(self.args.output_root.exists())

    def test_play_history_and_unused_code_are_required(self):
        self.args.play_history_confirmed = False
        with self.assertRaises(release.ReleaseError): self.plan()
        self.args.play_history_confirmed = True
        self.args.highest_play_code = 53
        with self.assertRaises(release.ReleaseError): self.plan()

    def test_requested_version_cannot_override_source_version(self):
        self.args.version_code = 54
        with self.assertRaises(release.ReleaseError): self.plan()

    def test_canonical_url_does_not_accept_aab_wrong_alias_or_query(self):
        for url in ('https://example.invalid/file.apk',
                    self.args.customer_apk_url.replace('YourIPTV.apk', 'YourIPTV-GitHub-1.1.2.apk'),
                    self.args.customer_apk_url + '?download=1',
                    self.args.customer_apk_url.replace('.apk', '.aab')):
            with self.subTest(url=url), self.assertRaises(release.ReleaseError):
                release.canonical_customer_url(url, '1.1.2')

    def test_source_notes_and_private_config_fail_closed(self):
        self.notes.write_text('violetwidget')
        with self.assertRaises(release.ReleaseError): self.plan()
        self.notes.write_text('Fixture notes')
        self.terms.write_text('[]')
        with self.assertRaises(ValueError): self.plan()

    def test_existing_version_folder_is_immutable(self):
        target = self.args.output_root / '1.1.2'
        target.mkdir(parents=True)
        marker = target / 'owner-file.txt'
        marker.write_bytes(b'preserve')
        with self.assertRaises(release.ReleaseError): self.plan()
        self.assertEqual(marker.read_bytes(), b'preserve')

    def test_metadata_uses_actual_bytes_and_legacy_updater_schema(self):
        plan = self.plan()
        artifact = self.home / 'YourIPTV-GitHub-1.1.2.apk'
        artifact.write_bytes(b'fixture apk bytes')
        record = release.artifact_record(artifact, plan, self.config, 'customer-github', 'fixture-date')
        self.assertEqual(record['sha256'], hashlib.sha256(artifact.read_bytes()).hexdigest())
        self.assertEqual(record['size'], artifact.stat().st_size)
        self.assertEqual(record['artifactType'], 'apk')
        self.assertEqual(record['publicArtifactAlias'], 'YourIPTV.apk')
        update = release.updater_record(record, 52, self.args.customer_apk_url)
        self.assertEqual(set(update), {'versionCode', 'versionName', 'apk', 'size', 'sha256', 'previousVersionCode'})
        self.assertEqual(update['sha256'], record['sha256'])
        self.assertNotIn('aab', update['apk'])

    def test_output_lock_and_staging_failure_preserve_previous_versions(self):
        previous = self.args.output_root / '1.1.1'
        previous.mkdir(parents=True)
        (previous / 'preserve.txt').write_bytes(b'published bytes')
        with self.assertRaises(OSError):
            with release.exclusive_stage(self.args.output_root, '1.1.2') as stage:
                (stage / 'partial.txt').write_bytes(b'partial')
                raise OSError('fixture failure')
        self.assertEqual((previous / 'preserve.txt').read_bytes(), b'published bytes')
        self.assertFalse((self.args.output_root / '1.1.2').exists())
        self.assertEqual([p.name for p in self.args.output_root.iterdir()], ['1.1.1'])

    def test_prepare_requires_owner_authorization(self):
        self.args.authorize_release = False
        with self.assertRaises(release.ReleaseError):
            release.prepare(self.args, self.plan(), self.config, {}, ['violetwidget'], root=self.root)

    def test_failed_second_build_does_not_activate_a_pair(self):
        plan = self.plan()
        calls = []
        def runner(*args, **kwargs):
            calls.append(args)
            if len(calls) == 2: raise release.ReleaseError('fixture build failure')
        tools = {'java': self.home / 'jdk/bin/java'}
        with self.assertRaises(release.ReleaseError):
            release.prepare(self.args, plan, self.config, tools, ['violetwidget'], root=self.root, runner=runner)
        self.assertEqual(len(calls), 2)
        self.assertFalse((self.args.output_root / '1.1.2').exists())

    def test_unsigned_or_failed_verification_does_not_activate_a_pair(self):
        plan = self.plan()
        for relative in ('app/build/play/outputs/bundle/release/app-release.aab',
                         'app/build/play/outputs/apk/release/app-release.apk',
                         'app/build/customer/outputs/apk/release/app-release.apk'):
            path = self.root / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b'non-shipping fixture')
        tools = {'java': self.home / 'jdk/bin/java'}
        with mock.patch.object(release, 'source_provenance', return_value=self.provenance):
            with self.assertRaises(release.ReleaseError):
                release.prepare(self.args, plan, self.config, tools, ['violetwidget'], root=self.root,
                    runner=lambda *a, **k: '', verifier=lambda *a, **k: {'passed': False})
        self.assertFalse((self.args.output_root / '1.1.2').exists())


    def play_only(self):
        self.args.distribution = 'play'
        self.args.previous_customer_code = None
        self.args.customer_apk_url = None
        self.args.customer_signing_properties = None
        return self.plan()

    def fixture_play_outputs(self):
        for relative in ('app/build/play/outputs/bundle/release/app-release.aab',
                         'app/build/play/outputs/apk/release/app-release.apk'):
            path = self.root / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            with zipfile.ZipFile(path, 'w') as archive:
                archive.writestr('fixture.bin', b'non-shipping local test payload')
        tools = {'java': self.home / 'jdk/bin/java',
                 'aapt2': self.home / 'sdk/build-tools/aapt2',
                 'apksignerJar': self.home / 'sdk/build-tools/lib/apksigner.jar',
                 'bundletool': self.home / 'bundletool.jar'}
        launcher = tools['apksignerJar'].parents[1] / ('apksigner.bat' if release.os.name == 'nt' else 'apksigner')
        launcher.parent.mkdir(parents=True, exist_ok=True)
        launcher.write_bytes(b'not executed; command mocked')
        return tools

    def test_play_only_plan_needs_no_customer_updater_inputs(self):
        plan = self.play_only()
        self.assertEqual(plan['distribution'], 'play')
        self.assertEqual(set(plan['buildCommands']), {'play'})
        self.assertNotIn('customerApkUrl', plan)
        self.assertNotIn('previousCustomerCode', plan)
        self.assertEqual(plan['highestPlayCodeConfirmed'], 52)
        self.assertFalse(self.args.output_root.exists())
        # Explicitly unused customer inputs are not validated or copied into metadata.
        self.args.customer_apk_url = 'unused invalid URL'
        self.args.previous_customer_code = 999
        self.assertEqual(self.plan(), plan)

    def test_play_only_still_requires_confirmed_unused_play_code_and_source_match(self):
        self.play_only()
        for attribute, value in (('play_history_confirmed', False), ('highest_play_code', 53),
                                 ('version_code', 54), ('version', '1.1.1')):
            original = getattr(self.args, attribute)
            with self.subTest(attribute=attribute), self.assertRaises(release.ReleaseError):
                setattr(self.args, attribute, value)
                self.plan()
            setattr(self.args, attribute, original)
        self.assertFalse(self.args.output_root.exists())

    def test_default_both_still_requires_customer_inputs(self):
        self.args.previous_customer_code = None
        with self.assertRaises(release.ReleaseError):
            self.plan()
        self.args.previous_customer_code = 52
        self.args.customer_apk_url = None
        with self.assertRaises(release.ReleaseError):
            self.plan()
        self.args.customer_signing_properties = None
        with mock.patch.dict(release.os.environ, {}, clear=True):
            with self.assertRaises(release.ReleaseError):
                release.signing_inputs(self.args, self.root)

    def test_play_only_signing_requires_only_external_upload_configuration(self):
        self.play_only()
        with mock.patch.dict(release.os.environ, {}, clear=True):
            self.assertEqual(release.signing_inputs(self.args, self.root),
                             {'play': self.args.play_signing_properties.resolve()})
            self.args.play_signing_properties = None
            with self.assertRaises(release.ReleaseError):
                release.signing_inputs(self.args, self.root)
            internal = self.root / 'signing.private.properties'
            internal.write_text('fixture only')
            self.args.play_signing_properties = internal
            with self.assertRaises(release.ReleaseError):
                release.signing_inputs(self.args, self.root)

    def test_parser_selection_defaults_to_both_and_requires_explicit_play_verify(self):
        parser = release.parser()
        default = parser.parse_args(['verify', '--release-dir', str(self.home)])
        self.assertEqual(default.distribution, 'both')
        play = parser.parse_args(['verify', '--distribution', 'play', '--release-dir', str(self.home)])
        self.assertEqual(play.distribution, 'play')
        args = parser.parse_args(['plan', '--distribution', 'play', '--version', '1.1.2',
            '--version-code', '53', '--highest-play-code', '52', '--play-history-confirmed',
            '--release-notes', str(self.notes)])
        self.assertIsNone(args.previous_customer_code)
        self.assertIsNone(args.customer_apk_url)
        with self.assertRaises(release.ReleaseError):
            release.build_commands(self.root, distribution='auto')

    def test_play_only_prepare_never_builds_or_writes_customer_distribution(self):
        plan = self.play_only()
        tools = self.fixture_play_outputs()
        calls = []
        verification_calls = []
        def runner(arguments, **kwargs):
            calls.append((arguments, kwargs))
        def verifier(directory, *args, **kwargs):
            verification_calls.append(kwargs)
            self.assertEqual({path.name for path in directory.iterdir()}, {'GooglePlay', '_verification'})
            self.assertFalse(list(directory.rglob('update.json')))
            self.assertEqual(list(directory.rglob('*.apk')), [directory / '_verification/play-companion.apk'])
            record = json.loads((directory / 'GooglePlay/release.json').read_text())
            self.assertNotIn('downloadUrl', record)
            self.assertNotIn('previousVersionCode', record)
            self.assertNotIn('publicArtifactAlias', record)
            return {'passed': True}
        environment = {release.SIGNING_ENV['customer']: 'must not reach Play build'}
        with mock.patch.dict(release.os.environ, environment, clear=True), mock.patch.object(
                release, 'source_provenance', return_value=self.provenance):
            result = release.prepare(self.args, plan, self.config, tools, ['violetwidget'],
                                     root=self.root, runner=runner, verifier=verifier)
        self.assertTrue(result['passed'])
        self.assertEqual(len(calls), 1)
        self.assertIn('-Pdistribution=play', calls[0][0])
        self.assertNotIn(release.SIGNING_ENV['customer'], calls[0][1]['env'])
        self.assertEqual(verification_calls[0]['distribution'], 'play')
        destination = self.args.output_root / '1.1.2'
        self.assertEqual({path.name for path in destination.iterdir()}, {'GooglePlay', '_verification'})
        build = json.loads((destination / '_verification/build.json').read_text())
        self.assertEqual(set(build['commands']), {'play'})
        self.assertEqual(build['publication'], 'not performed')

    def test_play_only_validation_failure_never_activates_and_preserves_prior_release(self):
        plan = self.play_only()
        tools = self.fixture_play_outputs()
        previous = self.args.output_root / '1.1.1'
        previous.mkdir(parents=True)
        marker = previous / 'owner.txt'
        marker.write_bytes(b'immutable published artifact')
        with mock.patch.object(release, 'source_provenance', return_value=self.provenance):
            with self.assertRaises(release.ReleaseError):
                release.prepare(self.args, plan, self.config, tools, ['violetwidget'], root=self.root,
                    runner=lambda *a, **k: '', verifier=lambda *a, **k: {'passed': False})
        self.assertEqual(marker.read_bytes(), b'immutable published artifact')
        self.assertFalse((self.args.output_root / '1.1.2').exists())
        self.assertEqual({path.name for path in self.args.output_root.iterdir()}, {'1.1.1'})

    def test_play_only_existing_version_cannot_be_overwritten_even_after_plan(self):
        plan = self.play_only()
        destination = self.args.output_root / '1.1.2'
        destination.mkdir(parents=True)
        marker = destination / 'owner.txt'
        marker.write_bytes(b'immutable candidate')
        runner = mock.Mock()
        with self.assertRaises(release.ReleaseError):
            release.prepare(self.args, plan, self.config, {'java': self.home / 'jdk/bin/java'},
                            ['violetwidget'], root=self.root, runner=runner)
        runner.assert_not_called()
        self.assertEqual(marker.read_bytes(), b'immutable candidate')

    def test_play_only_runs_comprehensive_play_verifier_and_cannot_activate_if_it_fails(self):
        plan = self.play_only()
        tools = self.fixture_play_outputs()
        audit_commands = []
        def full_audit(arguments, **kwargs):
            audit_commands.append(arguments)
            # This fixture represents a rejection by the existing comprehensive verifier.
            report = Path(arguments[arguments.index('--output') + 1])
            report.write_text(json.dumps({'passed': False}))
            return ''
        with mock.patch.object(release, 'source_provenance', return_value=self.provenance), mock.patch.object(
                release, 'command', side_effect=full_audit), mock.patch.object(release, 'apk_identity') as customer_manifest:
            with self.assertRaises(release.ReleaseError):
                release.prepare(self.args, plan, self.config, tools, ['violetwidget'], root=self.root,
                                runner=lambda *a, **k: '')
            customer_manifest.assert_not_called()
        self.assertEqual(len(audit_commands), 1)
        audit = audit_commands[0]
        self.assertEqual(Path(audit[1]).name, 'verify_play_candidate.py')
        self.assertIn('--require-signed', audit)
        self.assertEqual(audit[audit.index('--expected-certificate-sha256') + 1],
                         self.config['playUploadCertificateSha256'])
        self.assertIn('--forbidden-plaintext-file', audit)
        self.assertEqual(audit[audit.index('--min-sdk') + 1], str(self.config['playMinSdk']))
        self.assertEqual(audit[audit.index('--target-sdk') + 1], str(self.config['targetSdk']))
        self.assertFalse((self.args.output_root / '1.1.2').exists())

    def test_explicit_play_verification_does_not_autodetect_or_skip_full_audit(self):
        plan = self.play_only()
        tools = self.fixture_play_outputs()
        # Stage a valid metadata fixture through preparation, without running Android tools.
        with mock.patch.object(release, 'source_provenance', return_value=self.provenance):
            release.prepare(self.args, plan, self.config, tools, ['violetwidget'], root=self.root,
                runner=lambda *a, **k: '', verifier=lambda *a, **k: {'passed': True})
        destination = self.args.output_root / '1.1.2'
        with self.assertRaises(FileNotFoundError):
            release.verify_pair(destination, self.config, tools, ['violetwidget'], root=self.root)
        audit_calls = []
        def full_audit(arguments, **kwargs):
            audit_calls.append(arguments)
            Path(arguments[arguments.index('--output') + 1]).write_text(json.dumps({'passed': True}))
            return ''
        with mock.patch.object(release, 'command', side_effect=full_audit):
            result = release.verify_pair(destination, self.config, tools, ['violetwidget'],
                                         root=self.root, distribution='play', expected=plan)
        self.assertTrue(result['passed'])
        self.assertTrue(result['checks']['playAuditPassed'])
        self.assertEqual(len(audit_calls), 1)
        self.assertNotIn('customerManifest', result['checks'])
        # A stale or changed AAB is rejected by the outer hash gate before the comprehensive audit.
        (destination / 'GooglePlay/YourIPTV-GooglePlay-1.1.2.aab').write_bytes(b'changed')
        with mock.patch.object(release, 'command') as command, self.assertRaises(release.ReleaseError):
            release.verify_pair(destination, self.config, tools, ['violetwidget'], root=self.root, distribution='play')
        command.assert_not_called()

    def test_play_only_cannot_verify_a_mixed_release_or_different_selection_plan(self):
        self.play_only()
        destination = self.home / 'mixed'
        (destination / 'GitHub').mkdir(parents=True)
        with self.assertRaises(release.ReleaseError):
            release.verify_pair(destination, self.config, {}, ['violetwidget'], root=self.root, distribution='play')
        plan = self.plan()
        self.args.distribution = 'both'
        with self.assertRaises(release.ReleaseError):
            release.prepare(self.args, plan, self.config, {}, ['violetwidget'], root=self.root)

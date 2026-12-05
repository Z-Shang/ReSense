"""Release payload integrity and exclusion of unrelated workflow artifacts."""
import hashlib
from pathlib import Path
import tempfile
import unittest
import zipfile
from prepare_main_release import GROUPS, prepare


class MainReleaseTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.addCleanup(self.temp.cleanup)
        self.root=Path(self.temp.name);self.source=self.root/'input';self.output=self.root/'output'
        self.sha='a'*40
        for prefix in GROUPS:
            group=self.source/f'{prefix}-{self.sha}';group.mkdir(parents=True)
            name='sense-suite-debug.apk' if prefix=='sense-bundle-debug' else 'fixture.bin'
            payload=prefix.encode();(group/name).write_bytes(payload)
            (group/'SHA256SUMS').write_text(f'{hashlib.sha256(payload).hexdigest()}  {name}\n')
        self.group=self.source/f'sense-bundle-debug-{self.sha}'

    def run_prepare(self):
        prepare(self.source,self.output,self.sha,'https://example.test/run/42')

    def test_verified_downloads_and_provenance(self):
        log=self.source/f'sense-build-log-{self.sha}';log.mkdir();(log/'secret.log').write_text('exclude')
        self.run_prepare()
        self.assertEqual(len(list(self.output.glob('*.zip'))),4)
        self.assertEqual((self.output/'sense-suite-debug.apk').read_bytes(),b'sense-bundle-debug')
        for archive in self.output.glob('*.zip'):
            with zipfile.ZipFile(archive) as z:
                self.assertIn('SHA256SUMS',z.namelist());self.assertNotIn('secret.log',z.namelist())
        for record in (self.output/'SHA256SUMS').read_text().splitlines():
            digest,name=record.split('  ',1)
            self.assertEqual(hashlib.sha256((self.output/name).read_bytes()).hexdigest(),digest)
        self.assertIn(self.sha,(self.output/'NOTES.md').read_text())
        self.assertIn('/run/42',(self.output/'NOTES.md').read_text())

    def test_corrupt_download_rejected_before_output(self):
        (self.group/'sense-suite-debug.apk').write_bytes(b'corrupt')
        with self.assertRaisesRegex(ValueError,'Checksum mismatch'):self.run_prepare()
        self.assertFalse(self.output.exists())

    def test_unlisted_file_rejected(self):
        (self.group/'key.keystore').write_bytes(b'not a download')
        with self.assertRaisesRegex(ValueError,'Unlisted'):self.run_prepare()
        self.assertFalse(self.output.exists())

    def test_missing_set_rejected(self):
        (self.group/'SHA256SUMS').unlink()
        with self.assertRaises(FileNotFoundError):self.run_prepare()
        self.assertFalse(self.output.exists())

    def test_traversal_rejected(self):
        (self.group/'SHA256SUMS').write_text('0'*64+'  ../outside\n')
        with self.assertRaisesRegex(ValueError,'Invalid asset path'):self.run_prepare()


if __name__=='__main__':unittest.main()

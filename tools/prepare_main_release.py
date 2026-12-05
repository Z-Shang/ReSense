#!/usr/bin/env python3
"""Package only verified CI download sets for the rolling main prerelease."""
import hashlib
import os
from pathlib import Path
import shutil
import zipfile

GROUPS = {
    'sense-bundle-debug': 'sense-bundle-debug.zip',
    'sense-shared-debug': 'sense-shared-debug.zip',
    'sense-standalone-debug': 'sense-standalone-debug.zip',
    'sense-framework-debug-aar': 'sense-framework-debug-aar.zip',
}


def prepare(source, output, sha, run_url):
    source, output = Path(source), Path(output)
    if output.exists() and any(output.iterdir()):
        raise ValueError('Release output must be empty')
    # Validate every download before producing publishable files.
    groups = []
    for prefix, archive in GROUPS.items():
        group = source / f'{prefix}-{sha}'
        manifest = group / 'SHA256SUMS'
        records = manifest.read_text().splitlines()
        if not records:
            raise ValueError(f'Empty checksum manifest: {manifest}')
        names = set()
        for record in records:
            digest, name = record.split('  ', 1)
            if Path(name).name != name or name in names or name in ('.', '..'):
                raise ValueError(f'Invalid asset path: {name}')
            names.add(name)
            if hashlib.sha256((group / name).read_bytes()).hexdigest() != digest:
                raise ValueError(f'Checksum mismatch: {group / name}')
        if names != {p.name for p in group.iterdir() if p.name != 'SHA256SUMS'}:
            raise ValueError(f'Unlisted files: {group}')
        groups.append((group, archive))
    installer = groups[0][0] / 'sense-suite-debug.apk'
    if not installer.is_file():
        raise ValueError('Missing bundled installer')
    output.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(installer, output / installer.name)
    for group, archive in groups:
        with zipfile.ZipFile(output / archive, 'w', compression=zipfile.ZIP_STORED) as bundle:
            for file in sorted(group.iterdir()):
                bundle.write(file, file.name)
    (output / 'SHA256SUMS').write_text(''.join(
        f'{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}\n'
        for p in sorted(output.iterdir())))
    (output / 'NOTES.md').write_text(
        f'Automatically updated from the latest successful main build.\n\n'
        f'Commit: `{sha}`\n\n[Build and checks]({run_url})\n\n'
        'Download **sense-suite-debug.apk** to install the complete suite. '
        'The ZIPs provide the installer with notes, shared APK set, standalone apps, '
        'and framework AAR. SHA256SUMS verifies these downloads.\n\n'
        'These are development/debug builds for Android 15+. Updates require matching '
        'signatures; configure ANDROID_DEBUG_KEYSTORE_BASE64 for consistent CI signing. '
        'Do not mix shared and standalone installs.\n')


if __name__ == '__main__':
    prepare('build/release-input', 'build/release', os.environ['GITHUB_SHA'],
            f"{os.environ['GITHUB_SERVER_URL']}/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}")

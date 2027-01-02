"""Prepare a beta release from a tagged checkout and verified public downloads. No network or signing."""
from pathlib import Path
import argparse
import re
import subprocess
import xml.etree.ElementTree as ET
from zipfile import ZipFile, ZIP_DEFLATED

from release import ROOT, digest, voice_assets

DOWNLOADS = ('Jarvis.apk', 'JarvisPC.exe', 'Browser.zip')


def assemble(tag, pages, repository, output):
    manifest = ET.parse(ROOT / 'android/AndroidManifest.xml').getroot()
    version = manifest.attrib['{http://schemas.android.com/apk/res/android}versionName']
    if not re.fullmatch(r'v[0-9]+\.[0-9]+\.[0-9]+', tag) or tag != 'v' + version:
        raise ValueError('Tag must match the Android version')
    notes = (ROOT / 'docs/RELEASE_NOTES.md').read_text('utf-8')
    if not notes.startswith(f'# J.A.R.V.I.S.\n\n## {version} '):
        raise ValueError('Update the release notes before tagging')

    def published(name):
        return subprocess.check_output(['git', 'show', f'{pages}:{tag}/{name}'], cwd=ROOT)

    feed = subprocess.check_output(['git', 'show', f'{pages}:version.txt'], cwd=ROOT)
    if feed != (version + '\n').encode('ascii'):
        raise ValueError('Publish the matching version.txt with the downloads')
    windows = (ROOT / 'windows/JarvisPC.cs').read_text('utf-8')
    for field in ('AssemblyVersion', 'AssemblyFileVersion'):
        if f'[assembly:System.Reflection.{field}("{version}.0")]' not in windows:
            raise ValueError(f'Windows {field} differs from Android version')

    # The tag pins the expected bytes independently of any later updates to the website.
    checks = (ROOT / 'docs/SHA256SUMS.txt').read_text('ascii').splitlines()
    if published('SHA256SUMS.txt').decode('ascii').splitlines() != checks:
        raise ValueError('Site and tag have different checksums')
    assets = output / 'assets'
    assets.mkdir(parents=True)
    actual = []
    for name in DOWNLOADS:
        file = assets / name
        file.write_bytes(published(name))
        actual.append(f'{digest(file)}  {name}')
    if sorted(checks) != sorted(actual):
        raise ValueError('Download hash mismatch')

    label = f'J.A.R.V.I.S-Public-{version}'
    with ZipFile(assets / (label + '.zip'), 'w', ZIP_DEFLATED) as bundle:
        for name in DOWNLOADS:
            bundle.write(assets / name, f'{label}/{name}')
        for name in ('INSTALL.md', 'WAKE_ON_LAN.md', 'RELEASE_NOTES.md', 'android.png', 'windows.png'):
            data = (ROOT / 'docs' / name).read_bytes()
            if name.endswith('.md'):
                data = data.replace(b'../SECURITY.md', b'SECURITY.md')
            bundle.writestr(f'{label}/{name}', data)
        security = (ROOT / 'SECURITY.md').read_bytes().replace(b'docs/INSTALL.md', b'INSTALL.md')
        bundle.writestr(f'{label}/SECURITY.md', security)
    # On Windows, reopen the directory so ZipInfo uses canonical forward slashes.
    with ZipFile(assets / (label + '.zip'), 'a', ZIP_DEFLATED) as bundle:
        sums = ''.join(f'{_hash_member(bundle, n)}  {n.split("/")[-1]}\n' for n in sorted(bundle.namelist()))
        bundle.writestr(f'{label}/SHA256SUMS.txt', sums)
    voice_assets(assets)
    sums = ''.join(f'{digest(p)}  {p.name}\n' for p in sorted(assets.iterdir()))
    (assets / 'SHA256SUMS.txt').write_text(sums, encoding='ascii', newline='\n')

    base = f'https://github.com/{repository}'
    notes = notes.split('\n', 4)[-1].strip()
    notes = notes.replace('](INSTALL.md', f']({base}/blob/{tag}/docs/INSTALL.md')
    notes = notes.replace('](../SECURITY.md)', f']({base}/blob/{tag}/SECURITY.md)')
    links = [('Android APK', DOWNLOADS[0]), ('Windows EXE', DOWNLOADS[1]),
             ('Расширение', DOWNLOADS[2]), ('Весь комплект', label + '.zip')]
    links = ' · '.join(f'[{title}]({base}/releases/download/{tag}/{name})' for title, name in links)
    image = f'![Интерфейс Android](https://raw.githubusercontent.com/{repository}/{tag}/docs/android.png)'
    (output / 'notes.md').write_text(f'{links}\n\n{notes}\n\n{image}\n', encoding='utf-8')


def _hash_member(bundle, name):
    import hashlib
    with bundle.open(name) as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('tag')
    parser.add_argument('output', type=Path)
    parser.add_argument('--pages', default='gh-pages')
    parser.add_argument('--repository', default='NOR4ENS/J.A.R.V.I.S.')
    args = parser.parse_args()
    assemble(args.tag, args.pages, args.repository, args.output)

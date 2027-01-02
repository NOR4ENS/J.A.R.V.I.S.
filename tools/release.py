"""Build local release files from a clean Git checkout. Never publish or push."""
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import wave
import xml.etree.ElementTree as ET
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[1]
DIST = ROOT / 'dist'
VOICE_TOOLS = ('README.md', 'public.wav', 'live_voice.py', 'design.json', 'fetch_models.py', 'make_voice.py', 'models.json',
               'phrases.json', 'requirements.txt')


def git(*args):
    return subprocess.check_output(['git', *args], cwd=ROOT).decode('utf-8').strip()


def check_source(names):
    phrases = json.loads((ROOT / 'voice/phrases.json').read_text('utf-8'))
    audio = {f'voice/default/{name}.wav' for name in phrases} | {'voice/public.wav'}
    if digest(ROOT / 'voice/public.wav') != '7c2429430c9476447dc793709f3d58d02010b01926493885ecdc23ae513f4bfd':
        raise ValueError('Unexpected live voice reference')
    if {name for name in names if name.lower().endswith('.wav')} != audio:
        raise ValueError('Unexpected or missing tracked audio')
    for name in names:
        path = ROOT / name
        if path.is_symlink() or not path.is_file() or path.stat().st_size > 2_000_000:
            raise ValueError(f'Unexpected source entry: {name}')
        if name in audio or name in {'docs/android.png', 'docs/windows.png', 'windows/Jarvis.ico'}:
            continue
        if (path.suffix.lower() not in {'.md', '.py', '.json', '.java', '.cs', '.js', '.svg', '.xml', '.yml', '.yaml'}
                and name not in {'.gitattributes', '.gitignore', 'voice/requirements.txt', 'docs/SHA256SUMS.txt',
                                 'licenses/QRCoder-MIT.txt', 'licenses/Apache-2.0.txt', 'LICENSE'}):
            raise ValueError(f'Check new type before including in release: {name}')
        data = path.read_text('utf-8')
        if re.search(r'(?i)[a-z]:[\\/]users[\\/]|-----BEGIN (?:RSA |EC )?PRIVATE KEY-----', data):
            raise ValueError(f'Check private content in {name}')
        if name.endswith('.md'):
            for ref in re.findall(r'\]\(([^)]+)\)', data):
                if ref.startswith(('https://', '#')):
                    continue
                target = (path.parent / ref.split('#')[0]).resolve().relative_to(ROOT).as_posix()
                if target not in names:
                    raise ValueError(f'{name}: missing tracked link {target}')


def preview(dest):
    with wave.open(str(dest), 'wb') as out:
        out.setparams((1, 2, 24000, 0, 'NONE', 'not compressed'))
        for name in ('listen', 'boot', 'fine', 'time', 'n21', 'n0', 'n5', 'sleep'):
            with wave.open(str(ROOT / f'voice/default/{name}.wav'), 'rb') as clip:
                out.writeframes(clip.readframes(clip.getnframes()))
            pause = .05 if name in ('time', 'n21', 'n0') else .36
            out.writeframes(bytes(int(24000 * pause) * 2))


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def voice_assets(folder):
    tools = folder / 'Jarvis-Voice-Tools.zip'
    with ZipFile(tools, 'w', ZIP_DEFLATED) as bundle:
        for name in VOICE_TOOLS:
            bundle.write(ROOT / 'voice' / name, 'Jarvis-Voice-Tools/' + name)
        bundle.write(ROOT / 'licenses/Apache-2.0.txt', 'Jarvis-Voice-Tools/Apache-2.0.txt')
    with ZipFile(tools) as bundle:
        if bundle.testzip():
            raise ValueError('Voice archive is corrupt')
    preview(folder / 'Jarvis-voice.wav')


def main():
    if git('status', '--porcelain'):
        raise SystemExit('Commit or set aside local changes before preparing a release.')
    commit = git('rev-parse', 'HEAD')
    names = set(git('ls-tree', '-r', '--name-only', '-z', commit).rstrip('\0').split('\0'))
    check_source(names)
    manifest = ET.parse(ROOT / 'android/AndroidManifest.xml').getroot()
    version = manifest.attrib['{http://schemas.android.com/apk/res/android}versionName']
    if not re.fullmatch(r'[0-9]+\.[0-9]+\.[0-9]+', version):
        raise ValueError('Use a numeric release version')
    label = 'J.A.R.V.I.S-v' + version
    dest = DIST / label
    if dest.exists():
        raise SystemExit(f'{dest} already exists. Move the previous release before rebuilding.')
    subprocess.run([sys.executable, ROOT / 'build.py', 'all'], cwd=ROOT, check=True)
    with tempfile.TemporaryDirectory(dir=DIST) as temp:
        folder = Path(temp) / label
        folder.mkdir()
        for file in ['Jarvis.apk', 'JarvisPC.exe']:
            shutil.copyfile(DIST / file, folder / file)
        archive = folder / (label + '-source.zip')
        git('archive', '--format=zip', '--prefix=' + label + '/', '-o', str(archive), commit)
        with ZipFile(archive) as src:
            files = {p.split('/', 1)[1] for p in src.namelist() if not p.endswith('/')}
            if src.testzip() or files != names:
                raise ValueError('Source archive mismatch')
        voice_assets(folder)
        with ZipFile(folder / 'Browser.zip','w',ZIP_DEFLATED) as ext:
            for family in ('Chromium','Firefox'):
                for asset in ('manifest.json','player.js','background.js'):
                    name = family.lower()+'.json' if asset=='manifest.json' else asset
                    ext.write(ROOT / 'browser' / name, f'Browser/{family}/{asset}')
            guide = (ROOT / 'docs/INSTALL.md').read_bytes().replace(b'../SECURITY.md', b'SECURITY.md')
            ext.writestr('Browser/INSTALL.md', guide)
            ext.write(ROOT / 'docs/WAKE_ON_LAN.md', 'Browser/WAKE_ON_LAN.md')
            ext.write(ROOT / 'docs/windows.png', 'Browser/windows.png')
            ext.writestr('Browser/SECURITY.md',
                         (ROOT / 'SECURITY.md').read_bytes().replace(b'docs/INSTALL.md', b'INSTALL.md'))
        if git('status', '--porcelain') or git('rev-parse', 'HEAD') != commit:
            raise ValueError('Repository changed while building')
        sums = ''.join(f'{digest(p)}  {p.name}\n' for p in sorted(folder.iterdir()))
        (folder / 'SHA256SUMS.txt').write_text(sums, encoding='ascii', newline='\n')
        folder.rename(dest)
        print('Prepared', dest, 'from', commit, flush=True)
        print(sums)


if __name__ == '__main__':
    main()

"""Build and test J.A.R.V.I.S. on Windows x64 using Python 3.11+ and JDK 17."""
import argparse
import json
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import tempfile
import wave
from zipfile import ZipFile, ZIP_DEFLATED

from tools.fetch import ROOT, fetch, sha256

ANDROID = ROOT / 'android'
SRC = ANDROID / 'src'
TEST = ROOT / 'tests'
DIST = ROOT / 'dist'
VOICE = ROOT / 'voice'
ABIS = ('armeabi-v7a', 'arm64-v8a')


def run(*args, cwd=ROOT):
    subprocess.run([str(a) for a in args], cwd=cwd, check=True)


def java_bin():
    if os.environ.get('JAVA_HOME'):
        return Path(os.environ['JAVA_HOME']) / 'bin'
    javac = shutil.which('javac.exe')
    if not javac:
        raise SystemExit('Set JAVA_HOME to the directory of JDK 17.')
    return Path(javac).parent


def windows(temp, test=False):
    csc = Path(os.environ['SystemRoot']) / 'Microsoft.NET/Framework64/v4.0.30319/csc.exe'
    if not csc.is_file():
        raise SystemExit('Install .NET Framework 4.8 (64-bit).')
    qr = temp / 'QRCoder.dll'
    with ZipFile(fetch('qrcoder.nupkg')) as lib:
        qr.write_bytes(lib.read('lib/net40/QRCoder.dll'))
    exe = temp / ('TestPC.exe' if test else 'JarvisPC.exe')
    options = ['/main:TestPC', TEST / 'TestPC.cs'] if test else ['/target:winexe']
    icon = ROOT / 'windows/Jarvis.ico'
    notice = ROOT / 'licenses/QRCoder-MIT.txt'
    run(csc, '/nologo', '/codepage:65001', '/r:System.Management.dll', '/r:System.Net.Http.dll', '/r:System.Security.dll', '/r:System.Web.Extensions.dll', '/r:Microsoft.CSharp.dll', f'/r:{qr}',
        '/optimize+', f'/win32icon:{icon}', f'/resource:{icon},Jarvis.ico',
        f'/resource:{qr},QRCoder.dll', f'/resource:{notice},QRCoder-MIT.txt',
        f'/out:{exe}', *options, *sorted((ROOT / 'windows').glob('*.cs')))
    # The portable binary must be able to load QRCoder without a sidecar DLL.
    qr.unlink()
    if test:
        run(exe, cwd=temp)
    else:
        shutil.copyfile(exe, DIST / exe.name)


def tests(temp):
    java = java_bin()
    zxing = fetch('zxing.jar')
    cp = f"{zxing};{fetch('android-json.jar')}"
    run(java / 'javac.exe', '-encoding', 'UTF-8', '-cp', cp, '-d', temp, SRC / 'Brain.java', SRC / 'Provider.java',
        SRC / 'Link.java', SRC / 'Commands.java', SRC / 'AppNames.java', SRC / 'Router.java',
        SRC / 'SpeechMatch.java', SRC / 'PcAction.java', *sorted(TEST.glob('Test*.java')))

    def invoke(cls, *args):
        run(java / 'java.exe', '-Dfile.encoding=UTF-8', '-cp', f'{temp};{cp}', 'local.jarvis.app.' + cls,
            *args, cwd=temp)

    invoke('TestJarvis')
    invoke('TestLink')
    invoke('TestAppNames')
    invoke('TestAssistant')
    windows(temp, test=True)
    invoke('TestJarvis', 'qr')
    invoke('TestLink', 'catalog')
    voices()


def voices():
    phrases = json.loads((VOICE / 'phrases.json').read_text('utf-8'))
    numbers = {f'n{i}' for i in range(60)}
    prompts = set('listen boot low high fine hello no online offline pair ask cancel sleep off ok time exact specs missing'.split())
    prompts.update('askclose askantigravity asktelegram askdiscord asknotepad askcalc asksteam notrunning ambiguous updatepc closerequest clarifyapp appmissing'.split())
    if phrases.keys() != numbers | prompts:
        raise ValueError('Unexpected or missing voice IDs')
    clips = [VOICE / 'default' / f'{name}.wav' for name in phrases]
    for path in clips:
        with wave.open(str(path), 'rb') as f:
            if (f.getnchannels(), f.getsampwidth(), f.getframerate()) != (1, 2, 24000):
                raise ValueError(f'Expected 24 kHz mono PCM16 in {path}')
            if not 2400 < f.getnframes() <= 720000 or len(f.readframes(f.getnframes())) != f.getnframes()*2:
                raise ValueError(f'Invalid duration or truncated file in {path}')
    print(len(clips), 'voice clips validated', flush=True)
    return clips


def sign(java, bt, temp):
    folder = Path(os.environ.get('JARVIS_SIGN_DIR',
                  Path(os.environ['LOCALAPPDATA']) / 'JarvisBuild/signing'))
    folder = folder.resolve()
    if folder.is_relative_to(ROOT):
        raise ValueError('Keep signing material outside the repository')
    folder.mkdir(parents=True, exist_ok=True)
    store, password = folder / 'jarvis.p12', folder / 'password.txt'
    if store.exists() != password.exists():
        raise ValueError(f'Incomplete signing credentials in {folder}. Restore both files from backup.')
    if not store.exists():
        print('Creating a local signing key in', folder, flush=True)
        with password.open('x', encoding='ascii') as f:
            f.write(secrets.token_hex(32))
        run(java / 'keytool.exe', '-genkeypair', '-alias', 'jarvis', '-storetype', 'PKCS12',
            '-keystore', store, '-storepass:file', password, '-keypass:file', password,
            '-keyalg', 'RSA', '-keysize', '3072', '-validity', '10000', '-dname', 'CN=J.A.R.V.I.S.')
    signer = [java / 'java.exe', '-jar', bt / 'lib/apksigner.jar']
    apk = temp / 'Jarvis.apk'
    run(*signer, 'sign', '--ks', store, '--ks-pass', f'file:{password}',
        '--v4-signing-enabled', 'false', '--out', apk, temp / 'aligned.apk')
    run(*signer, 'verify', '--verbose', apk)
    run(bt / 'zipalign.exe', '-c', '-P', '16', '4', apk)
    with ZipFile(apk) as z:
        if z.testzip() is not None:
            raise ValueError('Corrupt APK')
        for clip in voices():
            member = z.getinfo('assets/' + clip.name)
            if member.compress_type or z.read(member) != clip.read_bytes():
                raise ValueError('Voice asset mismatch')
    shutil.copyfile(apk, DIST / apk.name)


def android(temp):
    java = java_bin()
    sdk = Path(os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT')
               or Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk')
    bt = Path(os.environ.get('JARVIS_BUILD_TOOLS', sdk / 'build-tools/35.0.1'))
    lib = Path(os.environ.get('JARVIS_PLATFORM', sdk / 'platforms/android-35')) / 'android.jar'
    if not (bt / 'aapt2.exe').is_file() or not lib.is_file():
        raise SystemExit('Install Android SDK platform 35 and build-tools 35.0.1. See docs/BUILD.md.')
    clips = voices()
    classes = temp / 'classes'
    classes.mkdir()
    jars = [fetch('zxing.jar')]
    libs = {}
    for name, soname in [('jna', 'libjnidispatch.so'), ('vosk', 'libvosk.so')]:
        with ZipFile(fetch(name + '.aar')) as dep:
            jar = temp / (name + '.jar')
            jar.write_bytes(dep.read('classes.jar'))
            jars.append(jar)
            for abi in ABIS:
                libs[f'lib/{abi}/{soname}'] = dep.read(f'jni/{abi}/{soname}')
    cp = os.pathsep.join(map(str, [*jars, bt / 'core-lambda-stubs.jar']))
    run(java / 'javac.exe', '-encoding', 'UTF-8', '-source', '8', '-target', '8',
        '-bootclasspath', lib, '-cp', cp, '-d', classes, *sorted(SRC.glob('*.java')))
    run(java / 'java.exe', '-Xmx512m', '-cp', bt / 'lib/d8.jar', 'com.android.tools.r8.D8',
        '--lib', lib, '--min-api', '26', '--output', temp, *sorted(classes.rglob('*.class')), *jars)
    aapt = bt / 'aapt2.exe'
    base = temp / 'base.apk'
    run(aapt, 'compile', '--dir', ANDROID / 'res', '-o', temp / 'res.zip')
    run(aapt, 'link', '-I', lib, '--manifest', ANDROID / 'AndroidManifest.xml',
        '-o', base, temp / 'res.zip')
    with ZipFile(base, 'a') as apk:
        apk.write(temp / 'classes.dex', 'classes.dex', ZIP_DEFLATED)
        apk.write(fetch('model.zip'), 'assets/model.zip')
        apk.write(ROOT / 'licenses/Apache-2.0.txt', 'assets/LICENSE.txt')
        apk.write(ROOT / 'THIRD_PARTY.md', 'assets/NOTICE.txt')
        for path in clips:
            apk.write(path, 'assets/' + path.name)
        for name, content in libs.items():
            apk.writestr(name, content, ZIP_DEFLATED)
    run(bt / 'zipalign.exe', '-f', '-P', '16', '4', base, temp / 'aligned.apk')
    sign(java, bt, temp)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('target', nargs='?', default='all', choices=['all', 'test', 'windows', 'android'])
    target = parser.parse_args().target
    if os.name != 'nt':
        parser.error('Windows x64 required')
    DIST.mkdir(exist_ok=True)
    for name, job in [('test', tests), ('windows', windows), ('android', android)]:
        if target in (name, 'all'):
            print(f'Building {name}...', flush=True)
            with tempfile.TemporaryDirectory(prefix='jarvis-') as temp:
                job(Path(temp))
    if target == 'all':
        files = [DIST / 'Jarvis.apk', DIST / 'JarvisPC.exe']
        sums = ''.join(f'{sha256(p)}  {p.name}\n' for p in files)
        (DIST / 'SHA256SUMS.txt').write_text(sums, encoding='ascii', newline='\n')
        print(sums)


if __name__ == '__main__':
    main()

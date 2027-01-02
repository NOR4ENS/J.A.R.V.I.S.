"""Compile and run the Android view tests on JDK 17 without a phone or emulator."""
import argparse
import json
import math
import os
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT))
from build import java_bin
from tools.fetch import CACHE, DEPS, sha256


def artifacts(cache):
    for name in ('zxing.jar', 'jna.aar', 'vosk.aar'):
        yield CACHE / name, *DEPS[name]
    pins = json.loads((HERE / 'dependencies.json').read_text('utf-8'))
    for name, (coordinate, digest) in pins.items():
        group, artifact, version = coordinate.split(':')
        base = ('https://dl.google.com/dl/android/maven2' if group.startswith('androidx.')
                else 'https://repo.maven.apache.org/maven2')
        url = f"{base}/{group.replace('.', '/')}/{artifact}/{version}/{Path(name).name}"
        yield cache / name, url, digest


def verified(path, url, digest, offline):
    if not path.exists():
        if offline:
            raise SystemExit(f'Missing offline dependency: {path}')
        path.parent.mkdir(parents=True, exist_ok=True)
        print('Downloading', path.name, flush=True)
        with tempfile.TemporaryDirectory(dir=path.parent) as temp:
            dest = Path(temp) / path.name
            subprocess.run(['curl.exe', '-fsSL', '--retry', '3', '--proto', '=https',
                            '--connect-timeout', '20', '--max-time', '600', url, '-o', dest], check=True)
            if sha256(dest) != digest:
                raise SystemExit(f'Unexpected SHA-256 for {path.name}')
            dest.replace(path)
    elif sha256(path) != digest:
        raise SystemExit(f'Invalid cache entry. Remove {path} and try again.')
    return path


def run(args, temp):
    java = java_bin().resolve()
    cache = args.cache.resolve()
    # Include only pinned files. Extract Android libraries from the verified AARs on every run.
    jars = [temp]
    for entry in artifacts(cache):
        path = verified(*entry, args.offline)
        if path.suffix == '.aar':
            with ZipFile(path) as aar:
                path = temp / path.with_suffix('.jar').name
                path.write_bytes(aar.read('classes.jar'))
        jars.append(path)
    cp = os.pathsep.join(map(str, jars))
    env = dict(os.environ)
    for key in ('TEMP', 'TMP', 'HOME', 'USERPROFILE'):
        env[key] = str(temp)
    options = [f'-Djava.io.tmpdir={temp}', f'-Duser.home={temp}', '-Dfile.encoding=UTF-8']
    sources = sorted((ROOT / 'android/src').glob('*.java'))
    subprocess.run([java / 'javac.exe', '-encoding', 'UTF-8', *['-J' + opt for opt in options],
                    '-cp', cp, '-d', temp, *sources, HERE / 'FlowTest.java'], cwd=temp, env=env, check=True)
    orientation = 'land' if args.width > args.height else 'port'
    qualifiers = f'ru-rRU-w{args.width}dp-h{args.height}dp-{orientation}-xhdpi'
    print(f'Running UI tests: {qualifiers}, font {args.font}', flush=True)
    return subprocess.run([java / 'java.exe', *options, '-Djava.awt.headless=true', '-Xmx1400m',
                           '-Drobolectric.offline=true', '-Drobolectric.usePreinstrumentedJars=false',
                           f'-Drobolectric.dependency.dir={cache / "sdk"}',
                           f'-Dqualifiers={qualifiers}', f'-Dfont={args.font}', '-cp', cp,
                           'org.junit.runner.JUnitCore', 'local.jarvis.app.FlowTest'],
                          cwd=temp, env=env).returncode


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--width', type=int, default=360, help='screen width in dp')
    parser.add_argument('--height', type=int, default=740, help='screen height in dp')
    parser.add_argument('--font', type=float, default=1.0, help='font scale factor')
    parser.add_argument('--cache', type=Path, default=CACHE / 'ui', help='Robolectric cache directory')
    parser.add_argument('--offline', action='store_true', help='fail if any dependency is missing')
    args = parser.parse_args()
    if args.width <= 0 or args.height <= 0 or not math.isfinite(args.font) or args.font <= 0:
        parser.error('Width, height and font scale must be positive finite numbers.')
    with tempfile.TemporaryDirectory(prefix='jarvis-ui-') as folder:
        return run(args, Path(folder))


if __name__ == '__main__':
    sys.exit(main())

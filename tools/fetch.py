"""Fetch a pinned dependency and verify its digest, including on cache hits."""
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CACHE = ROOT / '.cache'
DEPS = json.loads(Path(__file__).with_name('dependencies.json').read_text('utf-8'))


def sha256(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def fetch(name):
    url, expected = DEPS[name]
    path = CACHE / name
    if not path.exists():
        CACHE.mkdir(exist_ok=True)
        print('Downloading', name, flush=True)
        with tempfile.TemporaryDirectory(dir=CACHE) as temp:
            dest = Path(temp) / name
            subprocess.run(['curl.exe', '-fsSL', '--retry', '3', '--proto', '=https',
                            '--connect-timeout', '20', '--max-time', '600',
                            url, '-o', dest], check=True)
            if sha256(dest) != expected:
                raise ValueError(f'Unexpected SHA-256 for {name}')
            dest.replace(path)
    if sha256(path) != expected:
        raise ValueError(f'Invalid cache entry. Remove {path} and try again.')
    return path


if __name__ == '__main__':
    for filename in DEPS:
        print(fetch(filename).name, 'OK')

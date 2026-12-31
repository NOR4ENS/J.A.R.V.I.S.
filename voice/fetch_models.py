"""Download the pinned ONNX engine(s) for optional local synthesis."""
import argparse
import hashlib
from pathlib import Path
import json
import os
import subprocess
import tempfile

HOME = Path(__file__).resolve().parent
CACHE = Path(os.environ.get('JARVIS_VOICE_CACHE', HOME / 'models')).resolve()
LOCK = json.loads((HOME / 'models.json').read_text('utf-8'))


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def ensure(engine, download=False):
    spec = LOCK[engine]
    base = CACHE / engine
    for name, expected in spec['files'].items():
        path = (base / name).resolve()
        if not path.is_relative_to(base):
            raise ValueError('Invalid model path')
        if not path.is_file():
            if not download:
                raise SystemExit(f'Missing {name}. Run python fetch_models.py {engine} first.')
            url = f"https://huggingface.co/{spec['repo']}/resolve/{spec['revision']}/{name}"
            print('Downloading', name, flush=True)
            path.parent.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(dir=path.parent) as temp:
                part = Path(temp) / 'download'
                subprocess.run(['curl.exe', '--proto', '=https', '-fsSL', '--retry', '3',
                                '--connect-timeout', '25', url, '-o', part], check=True)
                if digest(part) != expected:
                    raise ValueError(f'Invalid download for {name}')
                part.replace(path)
        elif digest(path) != expected:
            raise ValueError(f'Unexpected content in {path}. Remove it and retry the download.')
    return base


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('engine', choices=['clone', 'design', 'both'], nargs='?', default='clone')
    args = parser.parse_args()
    for engine in (['clone', 'design'] if args.engine == 'both' else [args.engine]):
        print(ensure(engine, download=True), 'verified')

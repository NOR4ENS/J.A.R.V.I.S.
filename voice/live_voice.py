"""Optional local speech worker. Private pipes only. No network or transcript files."""
import base64
import functools
import json
import os
from pathlib import Path
import re
import sys

HOME = Path(__file__).resolve().parent
sys.path.insert(0, str(HOME))
os.environ.setdefault('OPENBLAS_NUM_THREADS', '1')

from make_voice import load_engine
from fetch_models import ensure, digest


def sentences(text):
    if not text or len(text) > 600:
        raise ValueError('Invalid text length')
    text = ' '.join(text.split())
    while text:
        ends = [m.end() for m in re.finditer(r'[.!?…](?=\s|$)', text[:110])]
        stop = next((e for e in ends if e >= 16), None)
        if not stop:
            stop = len(text) if len(text) <= 108 else text.rfind(' ', 20, 108)
            if stop < 0:
                stop = 108
        yield text[:stop].strip()
        text = text[stop:].strip()


def bridge():
    # One private pipe created by Jarvis PC for this Windows session. There is no TCP service.
    import ctypes
    session = ctypes.c_ulong()
    if not ctypes.windll.kernel32.ProcessIdToSessionId(os.getpid(), ctypes.byref(session)):
        raise OSError('Could not identify the current Windows session')
    return open(r'\\.\pipe\JarvisVoice050_' + str(session.value), 'r+b', buffering=0)


def serve(incoming, outgoing):
    def send(line):
        data = (line + '\n').encode('ascii')
        outgoing.write(data)
        outgoing.flush()

    import numpy as np
    from scipy.signal import butter, sosfilt
    reference = HOME / 'public.wav'
    if digest(reference) != '7c2429430c9476447dc793709f3d58d02010b01926493885ecdc23ae513f4bfd':
        raise SystemExit('Missing or changed public voice sample')
    transcript = json.loads((HOME / 'design.json').read_text('utf-8'))['text']
    directory = ensure('clone')
    engine = load_engine(directory, 'run_clone_onnx').Qwen3TtsOnnxCloneEngine(str(directory), num_threads=5)
    engine._encode_reference = functools.lru_cache(1)(engine._encode_reference)
    send('READY')
    for request in incoming:
        try:
            text = base64.b64decode(request.strip(), validate=True).decode('utf-8')
            for sentence in sentences(text):
                wave, sr, _ = engine.synthesize(sentence, ref_audio=str(reference),
                    ref_text=transcript, language='ru', seed=41, temperature=.59,
                    max_new_tokens=min(240, 40 + len(sentence) * 2))
                if sr != 24000 or not wave.size or not np.isfinite(wave).all():
                    raise ValueError('Invalid audio')
                x = sosfilt(butter(2, 60, fs=sr, btype='high', output='sos'), wave.reshape(-1))
                idx = np.flatnonzero(abs(x) > abs(x).max() * .012)
                if not len(idx) or abs(x).max() < 1e-5:
                    raise ValueError('Empty audio')
                x = x[max(0,idx[0]-1300):idx[-1]+2500]
                n = min(240, len(x)//2)
                if n:
                    x[:n] *= np.linspace(0,1,n)
                    x[-n:] *= np.linspace(1,0,n)
                pcm = np.rint(x / abs(x).max() * 28000).astype('<i2').tobytes() + bytes(5760)
                for start in range(0, len(pcm), 24000):
                    send('DATA ' + base64.b64encode(pcm[start:start+24000]).decode('ascii'))
            send('END')
        except Exception:
            send('ERROR')


if __name__ == '__main__':
    if '--stdio' in sys.argv:
        serve(sys.stdin.buffer, sys.stdout.buffer)
    else:
        try:
            with bridge() as channel:
                print('Jarvis PC connected. Loading the voice model. Keep this window open.')
                serve(channel, channel)
        except OSError:
            raise SystemExit('Open Jarvis PC > Voice and enable the engine first, then run live_voice.py.')

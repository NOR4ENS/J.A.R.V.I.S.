"""Create Russian WAV responses from your own recording or a designed voice."""
import argparse
import functools
import importlib.util
import json
import os
from pathlib import Path
import sys

from fetch_models import ensure, HOME

os.environ.setdefault('OPENBLAS_NUM_THREADS', '1')


def load_engine(directory, name):
    # Only load the module whose content was checked by ensure().
    spec = importlib.util.spec_from_file_location(name, directory / (name + '.py'))
    module = importlib.util.module_from_spec(spec)
    sys.modules[name] = module
    spec.loader.exec_module(module)
    return module


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('reference', type=Path, nargs='?')
    parser.add_argument('transcript', type=Path, nargs='?')
    parser.add_argument('names', nargs='*', help='IDs from phrases.json. By default generate all.')
    parser.add_argument('--design', action='store_true', help='Generate the synthetic reference only')
    parser.add_argument('--text', help='Create reply.wav from one short sentence')
    parser.add_argument('--seed', type=int)
    parser.add_argument('--out', type=Path, default=HOME / 'my-voice')
    args = parser.parse_args()
    if args.out.resolve() == (HOME / 'default').resolve():
        parser.error('Review new audio outside the shipped voice directory first.')
    if args.design and any([args.reference, args.transcript, args.names, args.text]):
        parser.error('Use --design separately to generate the synthetic sample.')
    if not args.design and not (args.reference and args.transcript):
        parser.error('Specify a WAV reference and a UTF-8 transcript, or use --design.')
    lines = json.loads((HOME / 'phrases.json').read_text(encoding='utf-8'))
    if args.text is not None:
        if args.names or not args.text.strip():
            parser.error('Use --text with a single nonempty reply and no IDs.')
        lines = {'reply': args.text}
    elif args.names:
        if set(args.names) - lines.keys():
            parser.error('Unknown ID. See phrases.json.')
        lines = {k: lines[k] for k in args.names}

    import numpy as np
    from scipy.io import wavfile
    from scipy.signal import butter, sosfilt

    args.out.mkdir(parents=True, exist_ok=True)
    if args.design:
        directory = ensure('design')
        mod = load_engine(directory, 'run_onnx')
        model = mod.Qwen3TtsOnnxEngine(str(directory), num_threads=5)
        design = json.loads((HOME / 'design.json').read_text('utf-8'))
        wav, sr, _ = model.synthesize(design['text'], speaker=None, language='ru',
            instruct=design['style'], seed=args.seed if args.seed is not None else 19,
            max_new_tokens=96, temperature=.76)
        x = sosfilt(butter(2, 55, fs=sr, btype='high', output='sos'), wav.reshape(-1))
        idx = np.flatnonzero(abs(x) > abs(x).max()*.012)
        if not len(idx):
            raise ValueError('Empty synthetic sample')
        x = x[max(0,idx[0]-1400):idx[-1]+2100]
        x = x / max(.005, abs(x).max()) * .9
        wavfile.write(args.out / 'sample.wav', sr, (x*32767).astype(np.int16))
        (args.out / 'sample.txt').write_text(design['text'], encoding='utf-8')
        print('Synthetic reference saved in', args.out)
        return

    directory = ensure('clone')
    mod = load_engine(directory, 'run_clone_onnx')
    transcript = args.transcript.read_text(encoding='utf-8-sig').strip()
    sample = mod.load_wav_mono_24k(str(args.reference), max_sec=0)
    if not transcript or not 3*24000 <= len(sample) <= 15*24000 or np.max(abs(sample)) < .001:
        parser.error('Use 3 to 15 s of speech with the matching transcript.')
    engine = mod.Qwen3TtsOnnxCloneEngine(str(directory), num_threads=5)
    engine._encode_reference = functools.lru_cache(1)(engine._encode_reference)
    for key, text in lines.items():
        target = args.out / (key+'.wav')
        if target.resolve().parent != args.out.resolve() or target.resolve() in {
                args.reference.resolve(), args.transcript.resolve()}:
            parser.error('Invalid output path.')
        seed = args.seed if args.seed is not None else (53 if key in ('listen', 'fine') else 41)
        wav, sr, _ = engine.synthesize(text, ref_audio=str(args.reference), ref_text=transcript,
            language='ru', seed=seed, temperature=.59,
            max_new_tokens=220 if key == 'specs' else 125 if args.text else 64)
        if not wav.size or not np.isfinite(wav).all() or np.max(abs(wav)) < 1e-5:
            raise ValueError('Empty result for '+key)
        x = sosfilt(butter(2, 60, fs=sr, btype='high', output='sos'), wav.reshape(-1))
        idx = np.flatnonzero(abs(x) > abs(x).max()*.012)
        x = x[max(0,idx[0]-1300):idx[-1]+2500]
        wavfile.write(target, sr, np.rint(x/abs(x).max()*28500).astype('int16'))
        print(target, flush=True)


if __name__ == '__main__':
    main()

#!/usr/bin/env python3
"""Synthesizes the hit sounds: a steel ball landing on a steel plate.

Three slightly different variants (promote.md 8): a sharp, band-limited impact
transient, six to eight inharmonic partials between 2.5 and 9 kHz decaying
like a struck plate, and a weak low ring underneath. 44.1 kHz, mono, 16 bit,
200 ms, peak at -1 dBFS. Python standard library only; deterministic.

    python3 tools/make-sound.py app/src/main/res/raw
"""
import math
import os
import random
import struct
import sys
import wave

RATE = 44100
DURATION = 0.2
PEAK = 10 ** (-1 / 20)            # -1 dBFS
TRANSIENT_TAU = 0.0006            # the noise burst of the impact itself
TRANSIENT_LOWPASS = 12_000        # Hz, one-pole, keeps it from hissing
LOW_PARTIAL_DB = -18
FADE_OUT = 0.005                  # s, raised cosine at the tail: no click


def partials(rng):
    """Six to eight inharmonic frequencies, at least 600 Hz apart so they beat slowly."""
    count = rng.randint(6, 8)
    freqs = []
    while len(freqs) < count:
        f = rng.uniform(2500, 9000)
        if all(abs(f - g) > 600 for g in freqs):
            freqs.append(f)
    return [(f, rng.uniform(0.4, 1.0), rng.uniform(0.040, 0.120), rng.uniform(0, 2 * math.pi))
            for f in freqs]       # (frequency, relative amplitude, T60, phase)


def synthesize(seed):
    rng = random.Random(seed)
    parts = partials(rng)
    low = (rng.uniform(800, 1500), 10 ** (LOW_PARTIAL_DB / 20), rng.uniform(0.040, 0.080), rng.uniform(0, 2 * math.pi))
    alpha = math.exp(-2 * math.pi * TRANSIENT_LOWPASS / RATE)
    samples = []
    filtered = 0.0
    for n in range(int(RATE * DURATION)):
        t = n / RATE
        filtered = alpha * filtered + (1 - alpha) * rng.uniform(-1, 1)
        v = filtered * math.exp(-t / TRANSIENT_TAU)
        for f, a, t60, phase in parts:
            v += a * math.exp(-t * 6.908 / t60) * math.sin(2 * math.pi * f * t + phase)
        f, a, t60, phase = low
        v += a * math.exp(-t * 6.908 / t60) * math.sin(2 * math.pi * f * t + phase)
        samples.append(v)
    gain = PEAK / max(abs(s) for s in samples)
    fade = int(RATE * FADE_OUT)
    out = []
    for n, s in enumerate(samples):
        if n >= len(samples) - fade:
            k = (len(samples) - n) / fade
            s *= 0.5 - 0.5 * math.cos(math.pi * k)
        out.append(int(round(s * gain * 32767)))
    return out


def write(path, samples):
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(struct.pack("<%dh" % len(samples), *samples))


def main():
    out_dir = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/res/raw"
    os.makedirs(out_dir, exist_ok=True)
    for i in range(1, 4):
        path = os.path.join(out_dir, "hit_%d.wav" % i)
        write(path, synthesize(seed=i))
        print("wrote", path)


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""Synthesize Kati Bang's own notification sounds (original, no third-party audio)."""
import math
import struct
import wave
from pathlib import Path

RATE = 44100
ROOT = Path(__file__).resolve().parents[1]
# (ratio to the fundamental, strength, decay speed): a warm struck-bell spectrum.
PARTIALS = ((1.0, 1.0, 1.0), (2.0, 0.42, 1.6), (3.0, 0.16, 2.4), (4.2, 0.07, 3.5))


def render(notes, length, decay):
    samples = [0.0] * int(RATE * length)
    for start, freq, gain in notes:
        first = int(start * RATE)
        for i in range(first, len(samples)):
            t = (i - first) / RATE
            attack = min(t / 0.012, 1.0)
            samples[i] += gain * attack * sum(
                a * math.exp(-t * decay * d) * math.sin(2 * math.pi * freq * r * t)
                for r, a, d in PARTIALS)
    # A quiet echo gives some room, then a short fade so there is no click at the end.
    delay = int(0.11 * RATE)
    for i in range(delay, len(samples)):
        samples[i] += 0.22 * samples[i - delay]
    fade = int(0.25 * RATE)
    for i in range(fade):
        samples[-1 - i] *= i / fade
    peak = max(abs(s) for s in samples)
    return [int(s / peak * 0.82 * 32767) for s in samples]


def save(name, data):
    for path in (ROOT / "assets/sounds" / f"{name}.wav",
                 ROOT / "android/app/src/main/res/raw" / f"{name}.wav"):
        path.parent.mkdir(parents=True, exist_ok=True)
        with wave.open(str(path), "wb") as out:
            out.setnchannels(1)
            out.setsampwidth(2)
            out.setframerate(RATE)
            out.writeframes(struct.pack(f"<{len(data)}h", *data))


if __name__ == "__main__":
    # Chime: a rising D major arpeggio. Bell: two slow strikes a fifth apart.
    save("chime", render([(0.0, 587.33, 0.8), (0.22, 739.99, 0.8),
                          (0.44, 880.0, 0.9), (0.68, 1174.66, 0.7)], 2.8, 2.2))
    save("bell", render([(0.0, 523.25, 1.0), (0.9, 783.99, 0.75)], 3.4, 1.4))

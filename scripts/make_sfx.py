#!/usr/bin/env python3
"""Makes Edio's sound effects from scratch: shaped noise and short clicks, no notes and no melody,
so none of them sounds like music. Writes app/src/main/assets/sfx/<name>.m4a (mono AAC).

Run: python3 scripts/make_sfx.py   (needs numpy and ffmpeg)
"""
import os
import subprocess
import sys
import tempfile
import wave

import numpy as np

RATE = 44100
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "sfx")
rng = np.random.default_rng(7)


def t(sec):
    return np.arange(int(sec * RATE)) / RATE


def noise(sec):
    return rng.uniform(-1, 1, int(sec * RATE))


def lowpass(x, cutoff):
    """One-pole low-pass; cutoff (Hz) may change over time (an array as long as x)."""
    c = np.broadcast_to(np.asarray(cutoff, dtype=float), x.shape)
    a = 1 - np.exp(-2 * np.pi * c / RATE)
    y = np.empty_like(x)
    acc = 0.0
    for i in range(len(x)):
        acc += a[i] * (x[i] - acc)
        y[i] = acc
    return y


def highpass(x, cutoff):
    return x - lowpass(x, cutoff)


def env(n, attack, release, curve=2.0):
    """Rise over `attack` s, fall over the rest; `release` shapes the fall."""
    a = int(attack * RATE)
    e = np.ones(n)
    if a > 0:
        e[:a] = np.linspace(0, 1, a)
    rest = n - a
    if rest > 0:
        e[a:] = np.linspace(1, 0, rest) ** (curve * release)
    return e


def norm(x, peak=0.89):
    m = np.max(np.abs(x)) or 1
    return x / m * peak


def whoosh(sec=0.7, lo=300, hi=3200):
    x = noise(sec)
    n = len(x)
    sweep = np.concatenate([np.geomspace(lo, hi, n // 2), np.geomspace(hi, lo, n - n // 2)])
    y = lowpass(highpass(x, 120), sweep)
    return norm(y * np.sin(np.linspace(0, np.pi, n)) ** 1.5)


def swoosh():
    return whoosh(0.38, 600, 6000)


def click(sec=0.03, bright=6000):
    x = noise(sec)
    return norm(lowpass(x, bright) * env(len(x), 0.0005, 1, 6))


def pop():
    # A quick bubble pop: a short noise burst through a falling filter, no pitch held.
    x = noise(0.09)
    n = len(x)
    y = lowpass(x, np.geomspace(5000, 400, n)) * env(n, 0.001, 1, 4)
    return norm(y)


def camera():
    a = click(0.035, 7000)
    gap = np.zeros(int(0.07 * RATE))
    b = click(0.05, 3500) * 0.8
    whir = lowpass(noise(0.12), 2500) * env(int(0.12 * RATE), 0.01, 1, 3) * 0.25
    return norm(np.concatenate([a, gap, b + np.pad(whir, (0, max(0, len(b) - len(whir))))[: len(b)], whir[len(b):]]))


def impact():
    x = noise(0.9)
    n = len(x)
    thump = lowpass(x, np.geomspace(900, 60, n)) * env(n, 0.002, 1, 3)
    crack = highpass(lowpass(noise(0.06), 7000), 800) * env(int(0.06 * RATE), 0.001, 1, 5) * 0.5
    thump[: len(crack)] += crack
    return norm(thump)


def riser():
    x = noise(1.6)
    n = len(x)
    y = lowpass(highpass(x, 200), np.geomspace(300, 9000, n))
    return norm(y * np.linspace(0, 1, n) ** 2 * np.concatenate([np.ones(n - 1200), np.linspace(1, 0, 1200)]))


def typing():
    out = np.zeros(int(1.1 * RATE))
    pos = 0.02
    while pos < 1.0:
        c = click(0.025, rng.uniform(2500, 5000)) * rng.uniform(0.5, 1.0)
        i = int(pos * RATE)
        out[i:i + len(c)] += c[: len(out) - i]
        pos += rng.uniform(0.06, 0.16)
    return norm(out)


def paper():
    x = noise(0.45)
    n = len(x)
    y = highpass(lowpass(x, 5000), 1500) * np.sin(np.linspace(0, np.pi, n)) ** 0.8
    # Rough texture: the sound flickers like paper fibres.
    y *= 0.6 + 0.4 * (rng.uniform(0, 1, n // 300 + 1).repeat(300)[:n])
    return norm(y)


def glitch():
    parts = []
    for _ in range(7):
        sec = rng.uniform(0.015, 0.05)
        x = noise(sec)
        x = np.round(x * 4) / 4  # crunchy steps
        parts.append(lowpass(x, rng.uniform(1500, 8000)) * rng.uniform(0.4, 1))
        parts.append(np.zeros(int(rng.uniform(0.005, 0.03) * RATE)))
    return norm(np.concatenate(parts))


def tap():
    x = noise(0.06)
    return norm(lowpass(x, 1800) * env(len(x), 0.001, 1, 5))


SOUNDS = {
    "whoosh": whoosh,
    "swoosh": swoosh,
    "pop": pop,
    "click": lambda: click(),
    "tap": tap,
    "camera": camera,
    "impact": impact,
    "riser": riser,
    "typing": typing,
    "paper": paper,
    "glitch": glitch,
}


def write(name, x):
    os.makedirs(OUT, exist_ok=True)
    pcm = (np.clip(x, -1, 1) * 32767).astype("<i2")
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as f:
        tmp = f.name
    with wave.open(tmp, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(pcm.tobytes())
    out = os.path.join(OUT, name + ".m4a")
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", tmp, "-c:a", "aac", "-b:a", "96k", out], check=True)
    os.remove(tmp)
    print("made", out, f"{len(x) / RATE:.2f}s")


if __name__ == "__main__":
    for name, make in SOUNDS.items():
        if len(sys.argv) > 1 and name not in sys.argv[1:]:
            continue
        write(name, make())

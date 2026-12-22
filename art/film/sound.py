#!/usr/bin/env python3
"""Makes the film's sound track: sound effects only, no music.

Every sound is shaped noise (air, clicks, thuds, paper-like snips). Nothing holds a pitch, nothing repeats on a
steady beat, and there is no tune or chord anywhere.

  node art/film/render.js --events events.json
  python3 art/film/sound.py events.json sound.wav      (needs numpy)
"""
import json
import sys
import wave

import numpy as np

R = 48000
rng = np.random.default_rng(48)


def noise(sec):
    return rng.standard_normal(max(8, int(sec * R)))


def band(x, lo, hi, soft=0.35):
    """Keeps lo..hi Hz with wide, soft edges, so no single tone sticks out."""
    f = np.fft.rfftfreq(len(x), 1 / R) + 1e-6
    o = np.log2(f)
    g = 1 / (1 + np.exp(-(o - np.log2(lo)) / soft)) / (1 + np.exp((o - np.log2(hi)) / soft))
    return np.fft.irfft(np.fft.rfft(x) * g, len(x))


def norm(x, peak=1.0):
    return x / (np.max(np.abs(x)) or 1) * peak


def decay(n, attack, tau):
    t = np.arange(n) / R
    return np.minimum(1, t / attack) * np.exp(-np.maximum(0, t - attack) / tau)


AIR = dict(width=1.7, gust=1.1, travel=0.3)


def sweep(sec, lo, hi, peak=0.55, sharp=1.8):
    """Cloth or a hand moving through air. Rough and gusty on purpose: a smooth filter sweep sounds like a synth riser.
    It is loudest `peak` of the way in; `lo`..`hi` is how dark it starts and how bright it gets."""
    n = int(sec * R)
    p = np.arange(n) / n
    k = np.where(p < peak, p / peak, (1 - p) / (1 - peak))
    colour = np.sqrt(lo * hi) * (hi / lo) ** ((k ** 0.9 - 0.5) * AIR["travel"])
    centres = np.geomspace(150, 9000, 20)
    out = np.zeros(n)
    for c in centres:
        w = np.exp(-0.5 * (np.log2(colour / c) / AIR["width"]) ** 2)
        gust = np.exp(AIR["gust"] * norm(band(noise(max(sec, 0.3)), 5, 45, 0.5), 2.2)[:n])
        out += band(noise(sec), c / 1.35, c * 1.35, 0.3) * w * gust / np.sqrt(c / 400)
    return norm(out * k ** sharp)


def click(sec, lo, hi, tau, attack=0.0004):
    x = band(noise(sec + 0.02), lo, hi)[: int(sec * R)]
    return norm(x * decay(len(x), attack, tau))


def add(a, b, at=0.0, g=1.0):
    i = int(at * R)
    if i + len(b) > len(a):
        a = np.concatenate([a, np.zeros(i + len(b) - len(a))])
    a[i:i + len(b)] += b * g
    return a


def thud(sec, hi, tau):
    # A soft body hit with no deep bottom: a finger on a table. Deep thuds in a row sound like a drum, so none here.
    x = band(noise(sec), 170, hi, 0.4)
    return norm(x * decay(len(x), 0.002, tau))


def thock():
    # A phone set down on a desk: two edges touch, a moment apart.
    a = add(thud(0.12, 620, 0.016), click(0.05, 700, 3600, 0.007), 0, 0.7)
    return norm(add(a, add(thud(0.09, 760, 0.011), click(0.04, 1100, 4600, 0.005), 0, 0.7), 0.043, 0.45))


def snip():
    # Two blades: a gritty slide, then a crisp close.
    slide = band(noise(0.085), 2600, 11000) * np.linspace(0.15, 1, int(0.085 * R)) ** 2
    slide *= 0.55 + 0.45 * np.repeat(rng.uniform(0, 1, len(slide) // 190 + 1), 190)[: len(slide)]
    a = norm(slide, 0.5)
    a = add(a, click(0.05, 1700, 9500, 0.007), 0.082, 1.0)
    return norm(add(a, thud(0.12, 420, 0.02), 0.083, 0.45))


def tick():
    return norm(add(click(0.03, 1500, 7000, 0.0035), click(0.03, 500, 1700, 0.006), 0.001, 0.4))


def tick2():
    # A card laid on a table: a breath of air, then its edge.
    a = sweep(0.17, 700, rng.uniform(2600, 4200), 0.7, 1.4) * 0.35
    return norm(add(add(a, click(0.05, 900, rng.uniform(3800, 6000), 0.007), 0.115, 1.0), thud(0.07, 640, 0.01), 0.115, 0.55))


def key():
    lo = rng.uniform(900, 1500)
    a = click(0.035, lo, lo * rng.uniform(2.6, 3.8), rng.uniform(0.004, 0.007))
    a = add(a, thud(0.06, rng.uniform(260, 420), 0.012), 0.001, 0.5)
    return norm(add(a, click(0.02, 1500, 5200, 0.003), rng.uniform(0.045, 0.07), 0.22))


def word():
    """Each caption word gets a different everyday sound, so a line of words never turns into a beat."""
    word.i = getattr(word, "i", -1) + 1
    k = word.i % 4
    if k == 0:  # a finger tap
        return norm(add(thud(0.09, 540, 0.013), click(0.04, 900, 4200, 0.006), 0, 0.9))
    if k == 1:  # a sheet of paper flicked
        a = band(noise(0.13), 1500, 8000) * np.sin(np.linspace(0, np.pi, int(0.13 * R))) ** 0.7
        a *= (0.5 + 0.5 * np.repeat(rng.uniform(0, 1, len(a) // 260 + 1), 260)[: len(a)])
        return norm(add(norm(a, 0.7), click(0.03, 1600, 8000, 0.004), 0.1, 0.9))
    if k == 2:  # a camera shutter
        return norm(add(click(0.04, 900, 6500, 0.005), click(0.05, 600, 3600, 0.008), 0.058, 0.75))
    return norm(add(sweep(0.2, 900, 5200, 0.75, 1.6) * 0.5, click(0.04, 1200, 5200, 0.006), 0.15, 0.95))  # a swipe that stops


def tap():
    return norm(add(thud(0.1, 480, 0.014), click(0.03, 800, 3600, 0.005), 0, 0.7))


def slap():
    # The sticker lands: a flat palm on paper, then the paper settles.
    a = add(click(0.14, 420, 7000, 0.02), thud(0.2, 520, 0.03), 0, 0.8)
    a = add(a, click(0.05, 1500, 9000, 0.007), 0.013, 0.5)
    m = int(0.42 * R)
    crackle = band(noise(0.42), 1900, 9000) * (np.repeat(rng.uniform(0, 1, 300), 80)[:m] ** 4) * decay(m, 0.012, 0.1)
    return norm(add(a, norm(crackle), 0.03, 0.32))


def mic():
    # A recorder being switched on.
    return norm(add(click(0.03, 900, 5200, 0.004), click(0.04, 600, 3800, 0.006), 0.064, 0.7))


def trace(sec):
    # Light drawing a line: thin, sandy air that opens as it goes.
    x = band(noise(sec), 2400, 10500, 0.5)
    n = len(x)
    grain = 0.6 + 0.4 * np.interp(np.arange(n), np.arange(0, n + 700, 700), rng.uniform(0, 1, len(np.arange(0, n + 700, 700))))
    return norm(x * grain * np.linspace(0.08, 1, n) ** 1.5 * np.minimum(1, np.linspace(1, 0, n) * 9))


def air(sec):
    x = band(noise(sec), 160, 2600, 0.7)
    n = len(x)
    return norm(x * np.minimum(1, np.arange(n) / (0.12 * R)) * np.minimum(1, np.arange(n)[::-1] / (0.5 * R)))


ROOM = 0.07
LEVEL = dict(mic=.5, air=.022, whoosh=.40, trace=.13, thock=.70, snip=.50, tick=.30, tick2=.50, word=.62, whip=.36, slide=.26, key=.30, tap=.50, slap=.95)
TIGHT = {"key", "tick", "mic", "air", "trace"}


def sound(e):
    n = e["name"]
    if n == "whoosh":
        return sweep(e.get("len", 0.9), e.get("lo", 240), e.get("hi", 3000))
    if n == "whip":
        return sweep(0.34, 500, 6200, 0.42, 2.2)
    if n == "slide":
        return sweep(0.42, 700, rng.uniform(3000, 5200), 0.35, 1.5)
    if n == "trace":
        return trace(e.get("len", 1.0))
    if n == "air":
        return air(2.3)
    return {"thock": thock, "snip": snip, "tick": tick, "tick2": tick2, "word": word, "key": key, "tap": tap, "slap": slap, "mic": mic}[n]()


def room(x, seed):
    """A small, soft room (noise tail), different left and right, so hits sit in a space instead of stopping dead."""
    g = np.random.default_rng(seed)
    n = int(0.55 * R)
    ir = band(g.standard_normal(n), 220, 5200, 0.6) * np.exp(-np.arange(n) / R / 0.10)
    ir[: int(0.011 * R)] = 0
    ir /= np.sqrt(np.sum(ir ** 2))
    m = len(x) + n
    f = 1 << (m - 1).bit_length()
    return np.fft.irfft(np.fft.rfft(x, f) * np.fft.rfft(ir, f), f)[: len(x)]


def main(src, dst):
    d = json.load(open(src))
    n = int(d["duration"] * R)
    dry, wet = np.zeros((2, n + R)), np.zeros((2, n + R))
    for e in d["events"]:
        x = sound(e) * LEVEL[e["name"]] * e["gain"]
        i, a = int(max(0, e["t"]) * R), (e["pan"] + 1) * np.pi / 4
        x = x[: n + R - i]
        for c, k in ((0, np.cos(a)), (1, np.sin(a))):
            dry[c, i:i + len(x)] += x * k * 1.414
            wet[c, i:i + len(x)] += x * (k * .6 + .28) * (0.25 if e["name"] in TIGHT else 1)
    mix = np.stack([dry[c] + ROOM * room(wet[c], 5 + c) for c in (0, 1)])[:, :n]
    mix[:, -int(.35 * R):] *= np.linspace(1, 0, int(.35 * R))
    mix = np.tanh(mix * 2.1)
    mix *= 0.84 / np.max(np.abs(mix))
    with wave.open(dst, "wb") as w:
        w.setnchannels(2), w.setsampwidth(2), w.setframerate(R)
        w.writeframes((mix.T * 32767).astype("<i2").tobytes())
    print(dst, f"{n / R:.1f}s, {len(d['events'])} sounds")


if __name__ == "__main__":
    main(*sys.argv[1:3])

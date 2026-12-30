"""The sounds of NUVIO MAX's menus: a heavy, damped metal part that settles into its stop.

Everything is worked out here from sines and a trace of noise. No recording or sample is used.
Usage: python3 make.py OUTPUT_FOLDER      (needs numpy and scipy). Android TV has them as Ogg Vorbis, in android/app/src/main/res/raw.

One press is built from
  approach   a much quieter first contact a few milliseconds early, as in a machined detent
  seat       a tuned low body that stops quickly: weight without boom
  note       a short ring at the sound's own pitch, only just there
  polish     four fixed metal modes, the same in all seven sounds, that die within a few milliseconds
  space      a small dark room, diffuse and gone in about a tenth of a second
"""
import os, sys, wave
import numpy as np
from scipy import signal

R = 48000
D3, A3, D4, A4, BB4, D5, E5, A5, D6 = 146.667, 220, 293.333, 440, 469.333, 586.667, 660, 880, 1173.333

def secs(d): return np.arange(int(R * d)) / R
def ease(x, a): return 1 - np.exp(-(x / a) ** 2)
def at(delay, y): return np.concatenate([np.zeros((int(R * delay), 2)), y])
def mix(*parts):
    o = np.zeros((max(map(len, parts)), 2))
    for q in parts: o[:len(q)] += q
    return o
def side(m, p): return np.stack([m * (1 - p * .5), m * (1 + p * .5)], 1)

STYLE = {
 'C1': dict(attack=.0016, low=.24, lowf=1.0, body=((D3, .17, .0150), (A3, .44, .0165), (D4, .62, .0160), (A4, .55, .0140), (D5, .34, .0110), (A5, .16, .0080)),
            metal=((1735, .180, .0090), (2470, .110, .0066), (3390, .052, .0046), (4610, .020, .0033)), grit=.05, gap=.0070, pre=.17, wet=.11, dark=2000, after=.13),
}

def press(style, f, seed, note=.45, t=.024, weight=1.0, polish=1.0, p=0.0, approach=1.0, octave=.22, attack=1.0, damp=1.0):
    """One press. note and t are the level and ring time of its pitch."""
    s = STYLE[style]; g = np.random.default_rng(seed); x = secs(max(.15, t * 12)); on = s['attack'] * attack
    y = np.zeros((len(x), 2))
    lf = 104 * s['lowf'] * (1 + .45 * np.exp(-x / .010))
    y += side(s['low'] * weight * np.sin(2 * np.pi * np.cumsum(lf) / R) * np.exp(-x / (.019 * damp)), 0)
    for i, (h, a, d) in enumerate(s['body']):
        y += side(a * weight ** .7 * np.sin(2 * np.pi * h * g.uniform(.994, 1.006) * x) * np.exp(-x / (d * damp * g.uniform(.95, 1.05))), p * .6 + (.07 if i % 2 else -.07))
    for k, a, d in ((1, 1, t), (2, octave, t / 1.8), (3, .05, t / 2.6)):
        for c, q in ((0, -1), (1, 1)):                                   # direct ring, then a quieter afterglow a little apart left and right
            w = 2 * np.pi * f * k * x
            y[:, c] += note * a * (np.sin(w) * np.exp(-x / d) + s['after'] * np.sin(w + q * .25) * np.exp(-x / (d * 2.4)) * ease(x, .018)) * (1 + q * p * .5)
    y *= ease(x, on)[:, None]
    m = np.zeros((len(x), 2))
    for i, (h, a, d) in enumerate(s['metal']):
        m += side(a * polish * np.sin(2 * np.pi * h * g.uniform(.997, 1.003) * x) * np.exp(-x / d), p * .5 + (.25 if i % 2 else -.25))
    n = signal.sosfilt(signal.butter(2, [900, 2600], 'band', fs=R, output='sos'), g.standard_normal(len(x)))
    m += side(s['grit'] * polish * n * np.exp(-x / .0018), 0)
    m *= ease(x, on * .55)[:, None]
    y = y + m
    if approach:                                                         # the early, lighter contact: same part, less of it, no note
        e = secs(.05); q = np.zeros((len(e), 2))
        for h, a, d in s['body'][2:]: q += side(a * np.sin(2 * np.pi * h * 1.06 * e) * np.exp(-e / (d * .45)), p * .5)
        for h, a, d in s['metal'][:3]: q += side(a * .7 * np.sin(2 * np.pi * h * e) * np.exp(-e / (d * .7)), p * .5)
        y = mix(s['pre'] * approach * q * ease(e, on * .8)[:, None], at(s['gap'], y))
    return y

def space(style, y, amount=1.0):
    s = STYLE[style]; g = np.random.default_rng(5); n = int(R * .16); x = np.arange(n) / R
    c = g.standard_normal(n); ir = np.stack([.75 * c + .55 * g.standard_normal(n) for _ in (0, 1)], 1)
    ir *= (np.exp(-x / .020) * ease(x, .005))[:, None]
    ir = signal.sosfilt(signal.butter(2, [320, s['dark']], 'band', fs=R, output='sos'), ir, axis=0); ir /= np.sqrt((ir ** 2).sum(0)).mean()
    w = np.stack([signal.fftconvolve(y.mean(1), ir[:, k]) for k in (0, 1)], 1); w[:len(y)] = w[:len(y)] * s['wet'] * amount + y; w[len(y):] *= s['wet'] * amount
    return w

TAKES = ((1, 0), (2, -6), (3, 5), (4, -3))
def family(s):
    P = lambda *a, **k: press(s, *a, **k)
    a = 1.0
    def move(seed, c): return space(s, P(D5 * 2 ** (c / 1200), seed, .20 * a, .009, .30, .38, approach=0, damp=.58, attack=.8), .35)
    out = {('move' if i == 0 else f'move-{i + 1}'): (lambda q=q, c=c: move(q, c)) for i, (q, c) in enumerate(TAKES)}
    out.update({
     'choose': lambda: space(s, mix(P(D4, 21, .52, .040, 1.05, .9, octave=1.15), at(.010, .10 * P(A4, 22, .8, .034, .0, .0, .1, 0, attack=2.5)))),
     'back':   lambda: space(s, mix(.82 * P(A5, 31, .26 * a, .015, .55, .7, .10, .6), at(.066, .76 * P(D5, 32, .32 * a, .026, .78, .45, -.06, 0)))),
     'on':     lambda: space(s, mix(.62 * P(A4, 41, .40 * a, .022, .85, .7, -.12), at(.080, P(E5, 42, .52 * a, .042, .75, .9, .12, 0)))),
     'off':    lambda: space(s, mix(.85 * P(E5, 51, .40 * a, .020, .70, .7, .12), at(.080, .76 * P(A4, 52, .50 * a, .034, .85, .5, -.12, 0)))),
     'error':  lambda: space(s, mix(P(BB4, 61, .46 * a, .022, .85, .40, approach=0, octave=.55), at(.108, .92 * P(BB4, 62, .46 * a, .026, .85, .35, approach=0, octave=.55)))),
     'done':   lambda: space(s, mix(.80 * P(D4, 71, .50, .036, 1.05, .8, -.16, octave=.55), at(.098, .72 * P(A4, 72, .50, .042, .8, .7, .03, 0, octave=.45)), at(.196, .72 * P(D5, 73, .52, .056, .8, .8, .14, 0, octave=.36)),
                                   at(.196, .16 * P(A5, 75, 1.0, .046, 0, 0, -.1, 0, attack=4)))),
    })
    return out
# loudest 120 ms, in LUFS
LEVEL = {'move': -34.0, 'choose': -26.6, 'back': -28.0, 'on': -28.2, 'off': -28.4, 'error': -28.2, 'done': -27.6}

def k_weight(x):
    x = signal.lfilter([1.53512485958697, -2.69169618940638, 1.19839281085285], [1, -1.69065929318241, .73248077421585], x, axis=0)
    return signal.lfilter([1, -2, 1], [1, -1.99004745483398, .99007225036621], x, axis=0)
def loudness(x, win=.12):
    e = (k_weight(np.pad(x, ((0, int(R * .4)), (0, 0)))) ** 2).sum(1); c = np.concatenate([[0], np.cumsum(e)]); n = int(win * R)
    return -.691 + 10 * np.log10((c[n:] - c[:-n]).max() / n)
def finish(y, target):
    y = signal.sosfilt(signal.butter(2, 70, 'high', fs=R, output='sos'), y, axis=0)
    e = np.abs(y).max(1); y = y[:np.nonzero(e > e.max() * 10 ** (-60 / 20))[0][-1]]
    f = min(int(R * .05), len(y) // 3); y[-f:] *= (np.cos(np.linspace(0, np.pi, f)) / 2 + .5)[:, None]
    return y * 10 ** ((target - loudness(y)) / 20)
def save(path, y):
    with wave.open(path, 'wb') as w:
        w.setnchannels(2); w.setsampwidth(2); w.setframerate(R); w.writeframes((np.clip(y, -1, 1) * 32767).round().astype('<i2').tobytes())

if __name__ == '__main__':
    os.makedirs(sys.argv[1], exist_ok=True)
    for name, fn in family('C1').items(): save(f'{sys.argv[1]}/{name}.wav', finish(fn(), LEVEL[name.split('-')[0]]))

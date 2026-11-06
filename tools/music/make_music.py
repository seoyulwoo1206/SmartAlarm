"""잔잔한 기상 음악 3곡을 직접 합성한다(남의 곡·샘플 없음 → 저작권 문제 없음).

각 곡은 끝과 처음이 자연스럽게 이어지는 반복 구간(loop)으로 만든다:
꼬리(울림·잔향)를 곡 처음에 겹쳐 더해서, 반복 재생할 때 끊김이 없다.
"""
import sys
import numpy as np
import soundfile as sf
from scipy.signal import butter, sosfilt, fftconvolve

SR = 44100
TAIL = 6.0  # 마지막 음의 울림·잔향이 이어질 시간(초). 곡 처음에 겹친다.


def midi(n):
    return 440.0 * 2 ** ((n - 69) / 12)


class Track:
    def __init__(self, seconds, seed):
        self.loop = int(seconds * SR)
        self.buf = np.zeros((2, self.loop + int(TAIL * SR) + SR))
        self.rng = np.random.default_rng(seed)

    def add(self, t, sig, pan=0.0, gain=1.0):
        i = int(t * SR)
        n = min(len(sig), self.buf.shape[1] - i)
        l = np.cos((pan + 1) * np.pi / 4)
        r = np.sin((pan + 1) * np.pi / 4)
        self.buf[0, i:i + n] += sig[:n] * gain * l
        self.buf[1, i:i + n] += sig[:n] * gain * r

    def render(self, reverb_wet=0.3, rt60=2.8, highpass=150.0):
        # 잔향: 점점 작아지는 잡음을 충격 응답으로 쓴 간단한 공간감. 좌우 다른 잡음 → 넓게 들림
        n = int(rt60 * 1.2 * SR)
        t = np.arange(n) / SR
        decay = np.exp(-t * 6.9 / rt60)
        lp = butter(2, 5000, 'low', fs=SR, output='sos')
        pre = int(0.025 * SR)
        wet = []
        for ch in range(2):
            ir = sosfilt(lp, self.rng.standard_normal(n)) * decay
            ir = np.concatenate([np.zeros(pre), ir])
            ir /= np.sqrt(np.sum(ir ** 2))
            wet.append(fftconvolve(self.buf[ch], ir))
        wet = np.array(wet)
        full = np.zeros((2, max(wet.shape[1], self.buf.shape[1])))
        full[:, :self.buf.shape[1]] += self.buf
        full += reverb_wet * wet[:, :full.shape[1]] if wet.shape[1] >= full.shape[1] else 0
        # 반복 구간 밖으로 넘친 부분을 처음에 겹쳐 더한다(이음매 없는 반복)
        out = full[:, :self.loop].copy()
        rest = full[:, self.loop:]
        k = 0
        while k < rest.shape[1]:
            m = min(self.loop, rest.shape[1] - k)
            out[:, :m] += rest[:, k:k + m]
            k += m
        # 폰 스피커는 낮은 소리를 못 내므로 웅웅거리지 않게 아주 낮은 소리는 걷어낸다
        hp = butter(2, highpass, 'high', fs=SR, output='sos')
        # 필터가 반복 경계에서 튀지 않게, 두 번 이어 붙여 거른 뒤 뒤쪽 반을 쓴다
        twice = np.concatenate([out, out], axis=1)
        out = sosfilt(hp, twice, axis=1)[:, self.loop:]
        # 부드러운 압축 후 최대 크기 맞춤
        peak = np.max(np.abs(out))
        out = out / peak
        out = np.tanh(out * 1.6) / np.tanh(1.6)
        out *= 0.9 / np.max(np.abs(out))
        return out


def env_adsr(n, attack, release_start, release):
    t = np.arange(n) / SR
    e = np.minimum(1.0, t / max(attack, 1e-4))
    rel = np.clip((t - release_start) / release, 0, 1)
    return e * (1 - rel) ** 2


def bell(f, vel=0.6, length=4.0, bright=1.0):
    """첼레스타·오르골 같은 맑은 종소리."""
    n = int(length * SR)
    t = np.arange(n) / SR
    out = np.zeros(n)
    for ratio, amp, tau in [(1.0, 1.0, 1.4), (2.0, 0.32 * bright, 0.6), (3.01, 0.12 * bright, 0.35),
                            (4.17, 0.06 * bright, 0.2), (0.5, 0.08, 1.8)]:
        fr = f * ratio
        if fr > 12000:
            continue
        out += amp * np.sin(2 * np.pi * fr * t) * np.exp(-t / tau)
    out *= np.minimum(1, t / 0.004)
    out *= env_adsr(n, 0.004, length - 0.4, 0.4)
    return out * vel


def ep(f, beats_len, vel=0.6, release=0.6):
    """전자 피아노(로즈) 같은 따뜻한 소리: 위상 변조 + 처음의 맑은 '팅' 소리."""
    n = int((beats_len + release + 1.5) * SR)
    t = np.arange(n) / SR
    index = (0.4 + 1.6 * vel) * np.exp(-t / 0.35) + 0.25
    mod = np.sin(2 * np.pi * f * t)
    car = np.sin(2 * np.pi * f * t + index * mod)
    tine = 0.12 * vel * np.sin(2 * np.pi * f * 7.0 * t) * np.exp(-t / 0.05) if f * 7 < 12000 else 0
    trem = 1 + 0.06 * np.sin(2 * np.pi * 4.5 * t)
    amp = np.exp(-t / 2.2) * np.minimum(1, t / 0.006) * trem
    rel = np.clip((t - beats_len) / release, 0, 1)
    return (car + tine) * amp * (1 - rel) ** 2 * vel


def pad(freqs, length, attack=1.8, release=2.0, rng=None, brightness=1.0):
    """여러 음을 살짝 어긋나게 겹친 포근한 화음."""
    n = int((length + release) * SR)
    t = np.arange(n) / SR
    out = np.zeros(n)
    for f in freqs:
        for det in (-0.004, 0.0, 0.004):
            ff = f * (1 + det)
            ph = rng.uniform(0, 2 * np.pi) if rng is not None else 0
            for h in range(1, 7):
                if ff * h > 9000:
                    break
                out += (1 / h ** (1.6 / brightness)) * np.sin(2 * np.pi * ff * h * t + ph * h)
    swell = 1 + 0.15 * np.sin(2 * np.pi * 0.11 * t)
    e = np.minimum(1, t / attack) * swell
    rel = np.clip((t - length) / release, 0, 1)
    return out * e * (1 - rel) ** 2 / (len(freqs) * 3)


# ---------------------------------------------------------------- 1. 새벽 종소리
def dawn_bells():
    bpm = 66
    beat = 60 / bpm
    bar = 4 * beat
    tr = Track(16 * bar, seed=1)
    # (패드 화음, 아르페지오에 쓸 음 이름 집합) — D장조, 2마디씩
    chords = [
        ([50, 57, 61, 66], [2, 6, 9, 1]),      # Dmaj7
        ([47, 54, 57, 62], [11, 2, 6, 9]),     # Bm7
        ([43, 50, 54, 59], [7, 11, 2, 6]),     # Gmaj7
        ([45, 52, 57, 62], [9, 2, 4]),         # Asus4
    ]
    last = ([45, 52, 57, 61], [9, 1, 4])        # A (4번째 화음의 둘째 마디)
    patterns = [[0, 1, 2, 3, 4, 3, 2, 1], [1, 2, 3, 4, 5, 4, 3, 2],
                [0, 2, 1, 3, 2, 4, 3, 5], [4, 3, 2, 1, 2, 3, 4, 2]]
    melody2 = [78, 76, 74, 73, 71, 74, 76, 73]  # 둘째 바퀴의 느린 위쪽 선율(마디마다 한 음)
    for cyc in range(2):
        for ci, (voicing, pcs) in enumerate(chords):
            for b in range(2):
                bi = cyc * 8 + ci * 2 + b
                start = bi * bar
                v, p = (last if (ci == 3 and b == 1) else (voicing, pcs))
                if b == 0 or ci == 3:
                    hold = 2 * bar if ci != 3 else bar
                    tr.add(start, pad([midi(m + 12) for m in v], hold, rng=tr.rng), gain=0.22)
                    if b == 0:
                        tr.add(start, bell(midi(v[0] + 24), vel=0.35, length=5, bright=0.5), pan=-0.2, gain=0.6)
                tones = sorted(m for m in range(74, 96) if m % 12 in p)
                pat = patterns[(bi + cyc) % 4]
                for k, idx in enumerate(pat):
                    vel = 0.55 if k == 0 else (0.42 if k % 2 == 0 else 0.33)
                    swing = 0.0 if k % 2 == 0 else 0.03 * beat
                    tr.add(start + k * beat / 2 + swing, bell(midi(tones[idx % len(tones)]), vel=vel, length=3),
                           pan=-0.35 + 0.1 * k, gain=0.55)
                if cyc == 1:
                    tr.add(start + 0.02, bell(midi(melody2[ci * 2 + b] + 12), vel=0.45, length=5, bright=0.7),
                           pan=0.3, gain=0.6)
    return tr.render(reverb_wet=0.35, rt60=3.0)


# ---------------------------------------------------------------- 2. 따뜻한 아침
def warm_morning():
    bpm = 72
    beat = 60 / bpm
    bar = 4 * beat
    tr = Track(16 * bar, seed=2)
    chords = [  # F장조, 마디마다 한 화음 (왼손 보이싱)
        [53, 57, 60, 64],   # Fmaj7
        [57, 60, 64, 67],   # Am7
        [50, 53, 57, 60],   # Dm7
        [58, 62, 65, 69],   # Bbmaj7
        [55, 58, 62, 65],   # Gm7
        [57, 60, 64, 67],   # Am7
        [58, 62, 65, 69],   # Bbmaj7
        [60, 65, 67, 70],   # Csus4(7)
    ]
    roots = [41, 45, 38, 46, 43, 45, 46, 48]
    melody = [  # (박, 음, 길이(박))
        [(0, 81, 1.5), (1.5, 79, 0.5), (2, 77, 2)],
        [(0, 76, 1.5), (1.5, 79, 0.5), (2, 84, 2)],
        [(0, 81, 1), (1, 77, 1), (2, 74, 1), (3, 77, 1)],
        [(0, 81, 2.5), (2.5, 79, 0.5), (3, 77, 1)],
        [(0, 82, 1.5), (1.5, 81, 0.5), (2, 79, 2)],
        [(0, 76, 1), (1, 79, 1), (2, 81, 1), (3, 84, 1)],
        [(0, 86, 2), (2, 84, 1), (3, 81, 1)],
        [(0, 79, 2), (2, 76, 2)],
    ]
    arp = [0, 2, 1, 3, 2, 1, 3, 2]
    for cyc in range(2):
        for i, ch in enumerate(chords):
            start = (cyc * 8 + i) * bar
            # 왼손: 첫 박에 화음, 셋째 박 뒤에 살짝 다시
            for j, m in enumerate(ch):
                tr.add(start + j * 0.012, ep(midi(m), 2.6 * beat, vel=0.42), pan=-0.25 + 0.15 * j, gain=0.5)
            tr.add(start + 2.5 * beat, ep(midi(ch[1]), 1.2 * beat, vel=0.3), pan=0.1, gain=0.4)
            tr.add(start + 2.5 * beat + 0.01, ep(midi(ch[3]), 1.2 * beat, vel=0.3), pan=0.2, gain=0.4)
            tr.add(start, ep(midi(roots[i] + 12), 3.5 * beat, vel=0.4), gain=0.45)
            tr.add(start, pad([midi(m) for m in ch], bar, attack=0.8, release=1.0, rng=tr.rng, brightness=0.7),
                   gain=0.12)
            if cyc == 0:
                # 첫 바퀴: 오른손 잔잔한 아르페지오
                tones = [m + 12 for m in ch]
                for k, idx in enumerate(arp):
                    tr.add(start + k * beat / 2, ep(midi(tones[idx]), 0.5 * beat, vel=0.28 if k else 0.36),
                           pan=0.3, gain=0.45)
            else:
                # 둘째 바퀴: 선율 + 위에 종소리 반짝임
                for b, m, d in melody[i]:
                    tr.add(start + b * beat, ep(midi(m), d * beat * 0.95, vel=0.55), pan=0.15, gain=0.6)
                tr.add(start, bell(midi(melody[i][0][1] + 12), vel=0.25, length=3, bright=0.5), pan=0.4, gain=0.4)
    return tr.render(reverb_wet=0.28, rt60=2.4)


# ---------------------------------------------------------------- 3. 잔잔한 물결
def gentle_waves():
    bpm = 60
    beat = 60 / bpm
    bar = 4 * beat
    seconds = 16 * bar  # 64초
    tr = Track(seconds, seed=3)
    chords = [  # C장조, 4마디씩
        [48, 55, 59, 62, 64, 71],   # Cmaj9
        [45, 52, 55, 59, 60, 67],   # Am9
        [41, 48, 52, 55, 57, 64],   # Fmaj9
        [43, 50, 52, 57, 59, 62],   # G6/9
    ]
    for i, ch in enumerate(chords):
        tr.add(i * 4 * bar, pad([midi(m + 12) for m in ch], 4 * bar, attack=3.0, release=3.5, rng=tr.rng),
               gain=0.3)
    # 물결: 낮게 거른 잡음이 8초마다 밀려왔다 빠진다
    n = tr.loop
    t = np.arange(n) / SR
    for ch in range(2):
        noise = tr.rng.standard_normal(n + SR)
        noise = sosfilt(butter(2, [120, 900], 'band', fs=SR, output='sos'), noise)[SR:]
        phase = 0.0 if ch == 0 else 0.6
        sw = (0.5 - 0.5 * np.cos(2 * np.pi * (t / 8.0 + phase / 8.0))) ** 2
        foam = sosfilt(butter(2, 2500, 'high', fs=SR, output='sos'), tr.rng.standard_normal(n)) * sw ** 3 * 0.15
        tr.buf[ch, :n] += (noise * (0.15 + sw) + foam) * 0.06
    # 물 위에 떨어지는 유리 같은 맑은 소리: C장조 5음 음계에서 듬성듬성
    penta = [72, 74, 76, 79, 81, 84, 86, 88]
    allowed = [{0, 2, 4, 7, 11}, {0, 4, 7, 9, 11}, {0, 4, 5, 7, 9}, {2, 4, 7, 9, 11}]
    tt = 1.0
    while tt < seconds - 2:
        chord_i = int(tt // (4 * bar)) % 4
        choices = [m for m in penta if m % 12 in allowed[chord_i]]
        m = choices[tr.rng.integers(len(choices))]
        tr.add(tt, bell(midi(m), vel=tr.rng.uniform(0.25, 0.42), length=5, bright=0.6),
               pan=tr.rng.uniform(-0.6, 0.6), gain=0.7)
        if tr.rng.random() < 0.35:  # 가끔 두 음이 연달아
            m2 = choices[tr.rng.integers(len(choices))]
            tr.add(tt + beat / 2, bell(midi(m2), vel=0.25, length=5, bright=0.6), pan=tr.rng.uniform(-0.6, 0.6),
                   gain=0.6)
        tt += beat * tr.rng.choice([2, 2.5, 3, 4])
    return tr.render(reverb_wet=0.4, rt60=3.5)


if __name__ == '__main__':
    outdir = sys.argv[1]
    for name, fn in [('alarm_calm_bells', dawn_bells), ('alarm_calm_morning', warm_morning),
                     ('alarm_calm_waves', gentle_waves)]:
        audio = fn().T.astype(np.float32)
        # 한 번에 길게 쓰면 libsndfile의 Vorbis 저장이 멈추는 문제가 있어 조금씩 나눠 쓴다
        with sf.SoundFile(f'{outdir}/{name}.ogg', 'w', SR, 2, format='OGG', subtype='VORBIS',
                          compression_level=0.6) as f:
            for i in range(0, len(audio), 4096):
                f.write(audio[i:i + 4096])
        sf.write(f'{outdir}/{name}.wav', audio, SR, subtype='PCM_16')
        # 확인용: 반복 경계가 매끄러운지(끝과 처음의 차이), 조용한 구간이 없는지
        win = SR // 2
        rms = [np.sqrt(np.mean(audio[i:i + win] ** 2)) for i in range(0, len(audio) - win, win)]
        jump = np.max(np.abs(audio[0] - audio[-1]))
        print(f'{name}: {len(audio) / SR:.1f}s, rms min {min(rms):.3f} max {max(rms):.3f}, 경계 차이 {jump:.4f}')

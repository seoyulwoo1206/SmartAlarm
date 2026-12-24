"""폰에서 내보낸 기록(zip)으로 스마트 알람 판단을 다시 돌려 본다.

사용: python tools/analysis/replay_smartwake.py smartalarm_data_....zip [기상 구간(분), 기본 30]

밤마다 측정이 끝난 시각(=대략 일어난 시각)을 기상 시각으로 보고, 그 전 구간에서
- 예전 기준(최근 1분 뒤척임 합 >= 3)
- 새 기준(최근 5분 점수, 큰 움직임 2점·움직임 1점, 마지막 움직임 2분 안)
이 각각 몇 분 일찍 깨웠을지 보여 준다. 밤 전체에서 "얕은 잠"으로 볼 시간이 얼마나 되는지도 센다
(너무 많으면 아무 때나 깨운다는 뜻).
"""
import csv
import io
import statistics
import sys
import zipfile
from collections import defaultdict

MOVE, BIG = 5, 20
RECENT, LATEST = 10, 4
AMBIENT = 120  # 주변 진동 크기를 재는 최근 칸 수(1시간)
REQUIRED = {2: 1, 3: 2, 6: 3}  # 2026-12-01 완화 (그 전: 2/3/4)
MIN_TRACKED_EPOCHS = 40  # 20분
OWN_TILT, HELD_TILT, STRONG = 0.3, 15.0, 20  # STRONG 2026-12-01: 40 → 20
OWN_PEAK_TILT = 1.0  # 칸 안에서 잠깐이라도 이만큼 기울었으면 내 움직임(2026-12-01, maxTiltDeg)


def points(s):
    return 2 if s >= BIG else 1 if s >= MOVE else 0


def old_rule(spikes, i, level=3):
    return sum(spikes[max(0, i - 1):i + 1]) >= level


def new_rule(spikes, i, level=3):
    recent = spikes[max(0, i - RECENT + 1):i + 1]
    moved = any(s >= MOVE for s in recent[-LATEST:])
    return moved and sum(points(s) for s in recent) >= REQUIRED.get(level, 3)


def tilted(t, pk):
    return t >= OWN_TILT or pk >= OWN_PEAK_TILT


def ambient_level(rows):
    ext = sorted(s for s, t, sc, pk in rows if t >= 0 and not tilted(t, pk) and s > 0 and not sc)
    return ext[min(len(ext) - 1, int(len(ext) * 0.9))] if ext else 0


def own_live(rows, include_self):
    """칸마다 내 움직임. include_self=True는 2026-12-24에 고친 버그(지금 칸까지 넣고 주변 진동을 잼)."""
    out = []
    for i, (s, t, sc, pk) in enumerate(rows):
        recent = rows[max(0, i - AMBIENT + 1):i + 1] if include_self else rows[max(0, i - AMBIENT):i]
        if sc or t >= HELD_TILT:
            out.append(BIG)
        elif s <= 0:
            out.append(0)
        elif t < 0 or tilted(t, pk) or s >= max(STRONG, ambient_level(recent) * 2):
            out.append(s)
        else:
            out.append(0)
    return out


def first_wake(spikes, window):
    """기상 구간에서 처음 깨울 칸이 끝(기상 시각)보다 몇 분 앞인지. 안 깨우면 None."""
    start = max(MIN_TRACKED_EPOCHS, len(spikes) - window * 2)
    i = next((i for i in range(start, len(spikes)) if new_rule(spikes, i)), None)
    return None if i is None else (len(spikes) - 1 - i) / 2


def load(path):
    z = zipfile.ZipFile(path)
    read = lambda n: list(csv.DictReader(io.TextIOWrapper(z.open(n), 'utf-8')))
    sessions = read('sessions.csv')
    epochs = defaultdict(list)
    raw = defaultdict(list)
    for e in read('epochs.csv'):
        tilt = float(e.get('tiltDeg') or -1)
        peak = float(e.get('maxTiltDeg') or -1)
        raw[e['sessionId']].append((int(e['spikeCount']), tilt, e.get('screenOn') == '1', peak))
    # 앱과 같은 방식으로 주변 진동(기울기 없는 흔들림)을 뺀 내 움직임만 쓴다(MovementFilter).
    # 측정 중인 앱과 똑같이, 그 순간까지의 최근 1시간만으로 주변 진동 크기를 잰다.
    before = {}
    for sid, rows in raw.items():
        epochs[sid] = own_live(rows, include_self=False)
        before[sid] = own_live(rows, include_self=True)
    events = read('wake_events.csv') if 'wake_events.csv' in z.namelist() else []
    settings = z.read('settings.txt').decode() if 'settings.txt' in z.namelist() else ''
    return sessions, epochs, before, events, settings


def main():
    path = sys.argv[1]
    window = int(sys.argv[2]) if len(sys.argv) > 2 else 30
    sessions, epochs, before, events, settings = load(path)
    print(settings.strip())
    all_spikes = [s for v in epochs.values() for s in v]
    nz = sorted(s for s in all_spikes if s > 0)
    if nz:
        q = lambda p: nz[min(len(nz) - 1, int(p * len(nz)))]
        print(f'움직인 칸 비율 {len(nz) / len(all_spikes):.1%}, 움직인 칸의 뒤척임 수 '
              f'중앙 {q(.5)} / 75% {q(.75)} / 90% {q(.9)} / 99% {q(.99)} / 최대 {nz[-1]}')
    print()
    print(f'{"밤":<20}{"시간":>6}{"예전-얕은잠%":>12}{"새-얕은잠%":>10}{"예전 깨움":>10}{"새 깨움":>9}  마지막 {window}분 (30초 칸)')
    for s in sessions:
        sp = epochs.get(s['id'], [])
        if len(sp) < 120:
            continue
        idx = range(MIN_TRACKED_EPOCHS, len(sp))
        old_frac = sum(old_rule(sp, i) for i in idx) / max(1, len(idx))
        new_frac = sum(new_rule(sp, i) for i in idx) / max(1, len(idx))
        w = window * 2
        start = max(MIN_TRACKED_EPOCHS, len(sp) - w)
        first_old = next((i for i in range(start, len(sp)) if old_rule(sp, i)), None)
        first_new = next((i for i in range(start, len(sp)) if new_rule(sp, i)), None)
        early = lambda i: '정시' if i is None else f'{(len(sp) - 1 - i) / 2:.0f}분 전'
        tail = ''.join('#' if x >= BIG else '+' if x >= MOVE else '.' if x > 0 else ' ' for x in sp[-w:])
        print(f'{s["started"]:<20}{len(sp) / 120:>5.1f}h{old_frac:>11.0%}{new_frac:>10.0%}'
              f'{early(first_old):>10}{early(first_new):>9}  |{tail}|')
    print(f'\n주변 진동 버그(2026-12-24) 고치기 전후, 기상 구간 {window}분:')
    print(f'{"밤":<20}{"고치기 전":>10}{"고친 뒤":>10}')
    say = lambda m: '정시' if m is None else f'{m:.0f}분 전'
    for s in sessions:
        if len(epochs.get(s['id'], [])) >= 120:
            print(f'{s["started"]:<20}{say(first_wake(before[s["id"]], window)):>10}{say(first_wake(epochs[s["id"]], window)):>10}')
    if events:
        print('\n스마트 알람 기록(정시 = 일찍 못 깨우고 정시에 울림, 이때 뒤척임은 기상 구간 전체):')
        for e in events:
            early = int(e["minutesEarly"])
            what = f'{early}분 일찍' if early > 0 else '정시'
            print(f'  {e["at"]}  {what}  내 뒤척임 [{e["recentSpikes"]}]')
    print('\n칸 표시: 공백=안 움직임, .=움찔(5 미만), +=움직임, #=큰 움직임')


if __name__ == '__main__':
    main()

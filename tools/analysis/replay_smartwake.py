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
REQUIRED = {2: 2, 3: 3, 6: 4}
MIN_TRACKED_EPOCHS = 40  # 20분


def points(s):
    return 2 if s >= BIG else 1 if s >= MOVE else 0


def old_rule(spikes, i, level=3):
    return sum(spikes[max(0, i - 1):i + 1]) >= level


def new_rule(spikes, i, level=3):
    recent = spikes[max(0, i - RECENT + 1):i + 1]
    moved = any(s >= MOVE for s in recent[-LATEST:])
    return moved and sum(points(s) for s in recent) >= REQUIRED.get(level, 3)


def load(path):
    z = zipfile.ZipFile(path)
    read = lambda n: list(csv.DictReader(io.TextIOWrapper(z.open(n), 'utf-8')))
    sessions = read('sessions.csv')
    epochs = defaultdict(list)
    for e in read('epochs.csv'):
        epochs[e['sessionId']].append(int(e['spikeCount']))
    events = read('wake_events.csv') if 'wake_events.csv' in z.namelist() else []
    settings = z.read('settings.txt').decode() if 'settings.txt' in z.namelist() else ''
    return sessions, epochs, events, settings


def main():
    path = sys.argv[1]
    window = int(sys.argv[2]) if len(sys.argv) > 2 else 30
    sessions, epochs, events, settings = load(path)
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
    if events:
        print('\n실제로 일찍 깨운 기록:')
        for e in events:
            print(f'  {e["at"]}  {e["minutesEarly"]}분 일찍  최근 뒤척임 [{e["recentSpikes"]}]')
    print('\n칸 표시: 공백=안 움직임, .=움찔(5 미만), +=움직임, #=큰 움직임')


if __name__ == '__main__':
    main()

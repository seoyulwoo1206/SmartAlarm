# SmartAlarm — 수면 리듬 분석 스마트 알람 (Android)

## 프로젝트 목표
설정한 기상 시각 직전의 "기상 구간"(기본 30분) 안에서 사용자가 **얕은 잠일 때** 깨워 주는 안드로이드 알람 앱.
기존 스마트 알람 앱의 불편한 점을 해결하는 것이 목적이며, 개발자 본인이 직접 매일 쓰는 앱이다.

## 사용자(개발자)에 대해
- 앱 개발 초보. Claude Code도 배우는 중이다.
- 설명과 질문은 **한국어**로, 전문 용어는 처음 나올 때 한 줄로 풀어서 설명한다.
- 사용자는 기획자 겸 테스터 역할: 폰에 설치해서 써 보고 피드백을 준다.

## 기존 앱에서 불편했던 점 (사용자가 채울 것)
이 목록이 기능 우선순위의 기준이다. (기존 사용 앱: Sleep Cycle)
- **기숙사 룸메이트 간섭**: 같은 방 친구의 소리·움직임까지 감지돼서 내 수면이 제대로 분석되지 않는다.
  → 마이크(소리 분석)는 쓰지 않고, 내 매트리스 위에 둔 폰의 가속도 센서로 **내 침대의 진동만** 본다.
  → 아주 작은 진동(다른 침대·바닥에서 전달된 흔들림)은 무시하는 최소 임계값을 둔다. 설정에서 조절 가능하게.
  → 조명 변화(룸메이트가 불 켜기)에 흔들릴 수 있는 Google Sleep API는 기본 꺼짐, 선택 옵션으로만.
- **유료 결제로 기능 제한**: 개인용 앱이므로 결제·광고·잠긴 기능 없이 모든 기능을 쓸 수 있게 한다.

## 개발 환경
- OS: Windows (PowerShell). 빌드는 `.\gradlew.bat`을 사용한다.
- 프로젝트 위치: `C:\dev\SmartAlarm` (한글 경로·OneDrive 동기화 폴더는 안드로이드 빌드 오류를 일으켜서 피함)
- Java: Android Studio 내장 JBR 사용 → `$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"`
- Android SDK: `%LOCALAPPDATA%\Android\Sdk` (adb는 `platform-tools\adb.exe`, PATH에 없음)
- 테스트 기기: 사용자 본인의 안드로이드 폰 (USB 디버깅 연결). 제조사 배터리 최적화(특히 삼성)를 항상 고려한다.
  폰에 패밀리 링크가 걸려 있어 USB 디버깅 불가 → 해제 전까지는 에뮬레이터로 테스트한다. 우회 방법은 안내하지 않는다.
- 설치: 개발 중 `.\gradlew.bat installDebug`, **매일 쓰는 폰에는 `.\gradlew.bat installRelease`**
  (release도 개발용 서명 키로 서명됨. debug 빌드는 미리 컴파일이 안 돼 느리고, 느린 기기에서 알람이 늦을 수 있음)
  2026-10-20 에뮬레이터 확인: debug 빌드는 첫 실행 클래스 검사에 30초 넘게 걸려 알람이 2분 늦은 적 있음,
  release 빌드는 앱 종료 상태에서도 0.5초 안에 발생·1.5초 안에 울림.
- 로그 확인: `adb logcat` (앱 태그로 필터링)
- 백업: GitHub 저장소 https://github.com/seoyulwoo1206/SmartAlarm (2026-11-03 생성, **2026-12-21부터 공개** — 사용자 요청
  "로그인 안 하면 404"). 기능을 커밋한 뒤 `git push`로 올린다(로그인은 Git Credential Manager에 저장됨).
  공개 전에 커밋 37개의 작성자를 GitHub noreply(`342072953+seoyulwoo1206@users.noreply.github.com`, 이름 seoyulwoo1206)로
  바꿔 강제 push함(코드는 그대로, 커밋 번호만 바뀜; 바꾸기 전 백업 `C:\dev\SmartAlarm-backup-20261221.bundle`).
  이 저장소의 git user.name/user.email도 noreply로 설정함 — **실제 이메일로 커밋하지 않는다.** 비밀 값(키·비밀번호)은 넣지 않는다
  (Spotify는 Client ID만, Client secret은 절대 넣지 않음).
- **폰 설치용 APK는 GitHub 릴리스로**(2026-11-19 사용자 요청, USB 없이 폰 브라우저에서 내려받아 설치):
  GitHub CLI `C:\Program Files\GitHub CLI\gh.exe`(winget 설치, 사용자 계정으로 로그인됨).
  2026-11-21부터 **APK만 올리는 공개 저장소** https://github.com/seoyulwoo1206/SmartAlarm-releases 에 올린다
  (사용자: "로그인 안 했을 때 뜨게"; 비공개 저장소 릴리스는 로그인 안 하면 404). 코드 저장소는 계속 비공개.
  **릴리스 전에 `gradle.properties`의 `appVersionTag`를 올릴 태그로 바꾼다**(같은 날 두 번째부터 `-2`, `-3`;
  versionName·versionCode·`BuildConfig.RELEASE_TAG`가 여기서 나옴, 앱의 새 버전 알림이 이 값과 최신 릴리스 태그를 비교).
  `assembleRelease` → `gh release create <appVersionTag와 같은 태그> <apk>#SmartAlarm.apk -R seoyulwoo1206/SmartAlarm-releases --target main
  --title ... --notes-file ...`(노트에 설치 방법·바뀐 것 한국어로). 폰에서는 `.../SmartAlarm-releases/releases/latest`.
  공개 저장소 커밋은 GitHub noreply 이메일로(실제 이메일 노출 방지).
- 스마트워치: 사용 안 함. 폰 센서만으로 동작해야 한다.
- 사용 환경: 기숙사 **2층 침대**(룸메이트와 프레임 공유). 폰은 내 매트리스 위, 베개 옆에 둔다.
  룸메이트의 뒤척임이 프레임을 타고 전달되므로, 3단계 판단 로직은 "약하고 전체적인 흔들림"(남의 진동)과
  "강하고 짧은 흔들림"(내 뒤척임)을 구분하는 것을 핵심 과제로 삼는다. 원시 데이터를 반드시 저장해 튜닝 근거로 쓴다.
- 빌드 도구 버전(2026-10-19 기준 최신): Gradle 9.8.1, AGP 9.4.1(Kotlin 내장 지원), Kotlin 2.4.21, Compose BOM 2026.09.00,
  compileSdk 37 / targetSdk 36 / minSdk 26

## 기술 스택
- Kotlin, Jetpack Compose (UI)
- 알람 예약: `AlarmManager.setAlarmClock()` — 정확한 시각 + 도즈 모드에서도 동작
- 알람 화면: 잠금화면 위로 뜨는 full-screen intent + 알람용 Activity
- 밤새 수면 감지: Foreground Service (알림 상시 표시)
- 수면 데이터 저장: Room (SQLite)
- 설정 저장: DataStore
- 외부 라이브러리는 꼭 필요할 때만 추가하고, 추가 전에 이유를 설명한다.

## 디자인 (2026-11-05 사용자 선택: "노을 자주", 그 전엔 "미니멀 앰버")
- 사용자: "너무 어두워서 칙칙해 보여" → 완전 검정 대신 따뜻한 보랏빛 어두운 바탕(`#221826`) + 앰버(`#F6B350`) 포인트.
  여전히 어둡고 파란빛이 적다.
- **2026-11-21 글씨 가독성**(사용자: "글씨가 작고 흐리고 가늘어", 알람 목록·수면 기록·설정 화면):
  보조 글자 `#E6D8E2`(대비 12.5), 흐린 글자 `#CDBDC9`(9.6). `AppTypography`로 Material 기본보다 1~2sp 크게,
  본문 Medium(500)·제목 SemiBold. 화면에 직접 적은 14sp 이하는 +2, 15~18sp는 +1. 큰 숫자도 Light 대신 Normal.
  알람이 울리는 화면(사진 위 흰 글씨)은 그대로.
- **2026-11-24 버튼 크게**(사용자: "버튼들이 작은 것 같아"): `ui/AppButtons.kt`에 material3와 같은 이름의
  TextButton·Button·OutlinedButton·FilledTonalButton(높이 52dp, 글씨 17sp, 여백 넓게) → 화면 파일은 material3 버튼을
  import하지 않고 이것을 쓴다(AlarmActivity만 예외). 고르기 버튼(SegmentedButton)도 52dp, + 버튼은 "+ 알람 추가" 64dp.
- 카드보다 얇은 구분선. 색은 모두 `ui/theme/AppTheme.kt`의 `AppColors`에서만 가져온다.
  (예외: 알람 화면 배경의 빛 색은 `ui/AlarmBackground.kt` 안에만 둔다.) 위젯 색은 `res/values/colors.xml`.
- 그래프 색은 앰버 한 가지의 진하기(`#8a5a10`, `#d08a1c`, `#f6c978`), 그래프 바탕은 앱보다 어두운 `#181020`(가장 어두운 단계 대비 3.1).
- 앱 아이콘·시작 화면: 노을 자주 바탕 + 앰버 알람시계(`drawable/ic_launcher_foreground.xml`).
- 알람 화면(2026-11-05 사용자 요청 "오로라가 물 흐르듯", "노을도 번갈아"): `ui/AlarmBackground.kt`.
  NASA 공개 사진 2장(`res/drawable-nodpi/alarm_bg_aurora.webp` = iss072e188141, `alarm_bg_sunset.webp` = KSC-2014-3453
  NASA/Ben Smegelsky)이 32초마다 번갈아 5초 동안 섞이며 바뀌고, 사진은 천천히 좌우로 흐르고 위에 색 빛이 일렁인다.
  글자는 흰색 + 그림자, 위아래를 살짝 어둡게. 사진을 바꿀 땐 저작권 없는 것만(NASA 직원 촬영 등).

## 개발 단계
한 단계를 끝내고 사용자가 폰에서 확인한 뒤 다음 단계로 넘어간다.

### 1단계 — 믿을 수 있는 기본 알람
- 알람 추가/수정/삭제/켜기·끄기, 요일 반복
- 앱이 꺼져 있어도, 재부팅 후에도(BOOT_COMPLETED에서 재예약) 반드시 울릴 것
- 잠금화면 위로 알람 화면 표시, 소리·진동, 점점 커지는 소리
- 끄기 / 다시 알림(스누즈)
- 필요한 권한을 앱 안에서 안내하고 요청: 정확한 알람, 알림, 전체 화면 알림, 배터리 최적화 예외

#### 1단계 진행 상황 (2026-10-20)
- 1-1 ~ 1-5 구현 완료. 에뮬레이터(API 37)에서 확인한 것:
  화면 꺼짐 상태에서 정시 울림·잠금화면 위 알람 화면, USAGE_ALARM 소리 재생, 스누즈 재예약,
  스누즈 대기 중 재부팅 → 잠금 해제 전 재예약 후 울림, 앱 프로세스 종료 상태에서 울림, 평일 반복 다음 회차 예약, 권한 안내 카드
- 확인 못 한 것: 실제 폰(패밀리 링크 해제 대기), 삼성 배터리 최적화, 강제 도즈(에뮬레이터에서 deep idle 진입 실패)
- 에뮬레이터: `Medium_Phone_API_37.0`, RAM 4GB로 올림. 자습실 사용 때문에 `-no-audio`로 실행한다.
- 로그 태그: AlarmScheduler, AlarmReceiver, AlarmRingingService, SmartAlarmBoot, AlarmRepository

### 2단계 — 수면 주기 기반 추천
- 잠자리에 든 시각 기준으로 90분 주기에 맞춘 기상 시각 추천 (센서 없이)
- 2026-10-20 구현·에뮬레이터 확인 완료: `sleep/SleepCycle.kt`(순수 Kotlin, 테스트 7개) + `ui/SleepPlannerDialog.kt`.
  잠드는 시간 15분 + 90분 × 3~6주기, 5주기(7시간 30분) 추천. 고른 시각으로 알람 편집 창이 열린다.
- 나중에 개선 후보: 잠드는 시간·주기 길이를 설정에서 조절(DataStore), 3단계 측정 데이터로 개인 주기 길이 추정

### 3단계 — 폰 센서로 얕은 잠 감지 후 깨우기
#### 진행 상황 (2026-10-20)
- 완료: 수면 측정(`tracking/SleepTrackingService`, FGS type health, 약 20Hz, wake lock), 30초 에포크 통계 저장
  (`data/SleepData.kt` — 알람과 분리된 sleep.db), 수면 상태 추정(`sleep/SleepStages.kt`), 밤별 그래프·요약·시간대별 표
- 에뮬레이터 가상 센서로 확인: 0.1 정도 미세 진동은 뒤척임 0으로 걸러짐, 큰 뒤척임은 30초에 27~52회
- 기준값은 처음 값(뒤척임 0.3 m/s², 깸 점수 40, 깊은 잠 = 앞뒤 5분 무움직임). **실제 침대 데이터로 튜닝 필요**
- 스마트 알람 완료(2026-10-20): 알람별 기상 구간 15/30/45분(`Alarm.smartWindowMinutes`, DB v2 마이그레이션).
  측정 중 30초마다 `sleep/SmartWake.kt` 판단(최근 1분 뒤척임 ≥ 3) → 정시 예약을 "지금"으로 바꿔치기해 1번만 울림.
  울린 뒤 다음 회차는 원래 기상 시각 이후로 계산(`onFired(targetAt)`). "끄기"를 누르면 수면 측정도 종료.
  에뮬레이터 확인: 가만히 90초 → 안 울림, 뒤척임 → 8분 일찍 울림, 다음 회차 내일 같은 시각, 기존 알람 마이그레이션 유지
- 설정 화면 완료(2026-10-20): `data/Settings.kt`(DataStore, 기기 보호 저장소) + `ui/SettingsScreen.kt`.
  뒤척임 민감도(0.15~0.6), 스마트 알람 기준(예민2/보통3/느긋6), 다시 알림 5/10/15분, 소리 커지는 시간, 잠드는 시간.
  알람은 기본값으로 바로 울리고 설정은 읽히는 대로 반영(설정 때문에 늦게 울리지 않게).
  앱을 열 때마다 전체 재예약 — "강제 중지"로 지워진 알람 복구.
- 룸메이트 진동 자동 보정 완료(2026-10-20): `sleep/Calibration.kt` + `ui/CalibrationDialog.kt`, 설정 화면에서 실행.
  옆 침대 진동 1분(나는 가만히, 룸메이트는 움직임) + 내 뒤척임 15초(선택) →
  기준 = 옆 침대 진동 상위 0.5% × 1.5 + 0.02, 단 내 뒤척임 상위 5%의 절반 이하. 0.05 단위로 올림, 0.15~0.6.
  에뮬레이터 확인: 옆 침대 0.13 / 내 뒤척임 3.53 → 0.25 추천·적용
- **2026-11-10 스마트 알람 판단 다시 짬**(사용자: "잠이 안 깨, 제대로 분석하는 거 맞아?"):
  예전 기준(최근 1분 spikeCount 합 ≥ 3 = 20Hz에서 0.15초 움직임)은 움찔·옆 침대 진동 한 번에도 구간 시작하자마자 울렸음.
  새 기준 `SmartWake.isRestless`: 30초 칸 spike ≥5 = 1점, ≥20 = 2점, 최근 5분 점수 ≥ 예민2/보통3/느긋4
  (설정 저장값 2/3/6 그대로) + 마지막 움직임 2분 안 + 가장 최근 칸 90초 안. 깨운 순간을 sleep.db v3 `smart_wake_events`에 저장.
  수면 기록 화면 맨 아래 "기록 내보내기"(SAF, zip: sessions/epochs/wake_events/alarms/settings, 인터넷 X).
  분석: `python tools/analysis/replay_smartwake.py <zip>` — 밤마다 예전/새 기준이 몇 분 일찍 깨웠을지, 얕은 잠 비율.
  debug `SET_ALARM`(alarm_id, in_minutes, window)으로 알람을 N분 뒤로 바꿔 시험.
  5/20 같은 숫자는 아직 추정 — **폰에서 내보낸 실제 밤으로 맞춰야 함**.
- **2026-11-18 분석 업그레이드**(사용자: "잠이 잘 안 깨고 그래프가 부드럽게 이어지지 못해, 바로 잠들지 않는 경우와
  주변 소음을 더 잘 제어해야"):
  - 측정: 30초 칸마다 `tiltDeg`(최근 2초 가속도 평균 = 중력 방향의 칸 시작↔끝 각도, `TiltTracker`)와 `screenOn`
    (잠금 해제 USER_PRESENT 또는 화면 20초 이상 켜짐)을 저장. sleep.db v4(예전 칸은 tilt -1 = 모름).
  - 주변 진동 `MovementFilter`: 기울기 ≥0.3°면 내 움직임, 기울기 없으면 주변 진동(단 그날 밤 주변 진동 상위 10%의 2배이자
    40 이상이면 내 움직임). 기울기 ≥15° 또는 화면 사용 = 폰 쓰는 중(깸). 예전 기록은 흔들림 그대로.
  - `SleepStages.analyze` → `NightAnalysis`(stages, depth 0~1, ownSpikes, onsetIndex). 깸 = 앞뒤 2분(σ4) 움직임 ≥1.6 또는 폰 사용,
    깊이 = 0.25 + 0.75 × (1 − 앞뒤 5분(σ10) 뒤척임/0.7) × (0.75 + 0.25 × 조용한 시간/20분), 다시 부드럽게.
    깊이 ≥0.75 깊은 잠. 5분보다 짧은 상태는 합침(폰 쓴 깸은 남김). 잠든 시각 = 처음으로 15분 동안 폰 안 쓰고
    점수(SmartWake.points) ≤2인 때, 그 전은 깸.
  - 스마트 알람도 주변 진동을 뺀 내 움직임으로 판단(최근 1시간으로 주변 진동 크기 계산), 폰 쓰는 칸은 큰 움직임으로.
  - 그래프 `ui/SleepChart.kt`: 깊이 곡선(위=깸, 아래=깊은 잠, 캣멀-롬 곡선) + 바닥의 뒤척임 눈금(주변 진동은 옅게),
    90초 넘게 빈 곳은 잇지 않음.
  - 알람: 기상 음악·Spotify·음악 앱·내 파일로 울리다 2분 안 끄면 기본 알람음 + 알람 볼륨 최대의 80% 이상 + 강한 진동
    (끄면 볼륨 원래대로).
  - 에뮬레이터 확인: DB v3→v4(옛 기록 유지), 그래프, 2분 뒤 기본 알람음 전환·최대 진동.
    `-gpu swiftshader_indirect`로 켜야 화면 캡처가 하얗게 안 나옴.
  - **확인 못 한 것: 실제 침대에서 내 뒤척임이 0.3° 넘게 기울기를 남기는지** — 내보낸 데이터의 tiltDeg로 꼭 확인.
    안 남으면 스마트 알람이 거의 안 걸리고(정시에 울림) 그래프가 깊은 잠만 나온다.
- **2026-12-01 스마트 알람 기준 완화 + 결과 표시**(사용자: "스마트 알람이 제 기능을 못하고 기상 시간을 바꾸는 건지 모르겠어"):
  - 코드로 본 원인: ① 보통 기준이 3점(큰 움직임 + 작은 움직임)이라 돌아눕기 한 번으로는 안 깨움 → 거의 늘 정시,
    ② 기울기 <0.3°인 흔들림은 40회(2초) 넘어야 내 움직임 — 실제 매트리스에서 확인 안 된 가정,
    ③ 측정을 안 켜면 그냥 정시 알람인데 알려 주지 않음, ④ 일찍 깨웠을 때 알람 화면 한 줄 말고는 흔적이 없고 정시면 이유가 없음.
  - 기준(사용자 선택 "돌아눕기 한 번이면"): `SmartWake.requiredPoints` 예민 1 / 보통 2 / 느긋 3(그 전 2/3/4, 설정 저장값 2/3/6 그대로),
    `MovementFilter.STRONG_SPIKES` 40 → 20(= `SmartWake.BIG_SPIKES`). `tools/analysis/replay_smartwake.py`도 같은 값.
  - 결과 표시: `sleep/SmartWakeReport.kt`(순수 Kotlin, 테스트 7개) `SmartWakeReports.evaluate` → 결과 `SmartWakeOutcome`
    EARLY / QUIET(뒤척임 없음) / AMBIENT_ONLY(전부 옆 침대 진동으로 봄) / NOT_ENOUGH / SENSOR_GAP(구간 기록 절반 넘게 빔) /
    TOO_SOON(측정 20분 안 됨) / NOT_TRACKING. 알람 화면·알림 둘째 줄(`RingingAlarm.smartNote`, `AlarmRingingService.smartNote`),
    밤별 기록 "스마트 알람" 카드(`SleepRepository.smartWake`), 알람 목록 측정 줄 아래 한 줄(`SleepScreens.smartStatus`:
    "스마트 알람 대기 중 · 6:30~7:00…", 측정 안 켰으면 "측정을 켜야 일찍 깨워요").
  - 측정 중 정시에 울린 것도 `smart_wake_events`에 남김(at ≈ targetAt, 스키마 그대로; 일찍 = targetAt − at ≥ 30초).
    다시 알림·낮잠·기상 확인으로 울린 것은 남기지 않음. 내보내기 wake_events.csv의 minutesEarly 0 = 정시 기록.
  - **며칠 쓴 뒤 볼 것**: 밤별 카드에 AMBIENT_ONLY("옆 침대 진동으로 봤어요")가 잦으면 기울기 기준(0.3°)이 실제 침대와 안 맞는 것,
    SENSOR_GAP이 나오면 삼성 배터리 최적화가 측정을 멈춘 것. 너무 일찍·자주 깨우면 설정 "느긋"(= 예전 보통).
- **2026-12-01 (2) 더 정밀하게 + 깼다가 다시 잠든 것**(사용자: "좀 더 정밀하고, 일어났다가 다시 자는 거 여부도 분석할 수 있게";
  선택: 3가지 모두, 다시 잠든 것 같아도 **기록에만**(다시 울리지 않음 — 빈 방에서 울려 룸메이트를 깨우지 않게)):
  - 최대 기울기: `Epoch.maxTiltDeg`(`TiltTracker`가 0.5초마다 2초 평균 방향을 칸 시작과 비교한 최댓값), sleep.db **v5**
    (`movement_epochs.maxTiltDeg`, 예전 칸 -1). `MovementFilter.tilted` = 끝 기울기 ≥0.3° **또는 최대 기울기 ≥1.0°**
    (`OWN_PEAK_TILT_DEG`) → 뒤척였다가 제자리로 돌아와도 내 움직임. 1.0°는 추정값(프레임이 잠깐 기우는 것과 구분하려고 높게).
    내보내기 epochs.csv에 maxTiltDeg 칸, 분석 스크립트도 같은 규칙.
  - 밤중에 깬 것: `NightAnalysis.awakenings`(`Awakening` fromIndex/toIndex/usedPhone/untilEnd). 끝까지 이어진 마지막 깸은
    "아침에 깬 것"이라 `SleepQuality`의 밤중에 깬 횟수에서 뺌. 밤별 화면 "밤중에 깬 것(추정)" 카드(언제 깨서 몇 분 뒤 다시 잠듦, 폰 사용).
  - 알람 끈 뒤: "끄기" → `SleepTrackingService.alarmDismissed` → 그날 밤 기록은 그 시각으로 마무리(`endedAt`)하고
    같은 기록에 20분(`PostAlarm.WATCH_MINUTES`) 더 칸을 이어 붙임. **`endedAt` 뒤의 칸은 밤 분석에서 뺀다**
    (`SleepRepository.nightEpochs`, 밤별 화면도 걸러 씀). 끈 뒤 1분 지나 폰 사용(화면·기울기 ≥15°)이면 바로 측정 종료.
    `sleep/PostAlarm.kt` 결과: GOT_UP / BACK_ASLEEP(마지막 10분 점수 ≤2) / LEFT_PHONE(끈 뒤 4분 안에 큰 움직임 2칸 + 그 뒤 조용)
    / RESTLESS → 밤별 화면 "알람을 끈 뒤" 카드. 지켜보는 동안 스마트 알람 판단은 안 함, 측정 카드·알림·위젯은 "일어났는지 확인 중".
    자동 멈춤(10분 동안 안 끔)·다시 알림은 예전 그대로.
  - 알람이 울리는 동안은 뒤척임·폰 사용으로 세지 않음: 에뮬레이터에서 앞 알람(정시)이 울려 화면이 켜지자 그 칸이
    "폰 쓰는 중 = 큰 움직임"이 되어 구간 안의 다음 스마트 알람이 바로 울렸음. → `EpochAccumulator.add(countMovement = false)`
    (울리는 동안 폰 진동을 뒤척임으로 안 셈), 화면 감지는 울리는 동안 쉬고, 울리던 칸(`lastRingAt`)은 스마트 알람 판단에서 0점.
  - 테스트: `PostAlarmTest.kt`(PostAlarm 8, Awakenings 3, PeakTilt 3), `SleepTrackingLogicTest`에 진동 무시 1개.
  - 에뮬레이터 확인(가상 센서 `adb emu sensor set acceleration`, 화면은 꺼 둬야 "폰 사용"으로 안 잡힘):
    DB v4→v5(옛 기록·깸 카드), 정시 알람 "뒤척임이 없어서 정시에 울렸어요" → 다시 알림을 눌러도 다음 알람이 안 울림 →
    뒤척임 주입(41회, 끝 기울기 0°·최대 기울기 5.1°) 30초 안에 "5분 일찍 깨웠어요" → 끄기 → "일어났는지 확인 중" →
    17분 뒤 기록에 "다시 잠들었을 수 있어요"(밤 끝 시각은 끈 시각 그대로). 끄고 폰을 계속 쓰면 2분 만에 종료·"일어난 것으로 보여요".
  - **확인 못 한 것**: 실제 폰에서 알람 진동이 뒤척임으로 안 잡히는지, 실제 침대의 최대 기울기 값(1.0° 기준이 맞는지),
    폰을 두고 일어난 것과 다시 잠든 것이 실제로 구분되는지 — 내보낸 기록의 maxTiltDeg와 끈 뒤 칸들로 확인.
- 남은 일: 실제 폰·2층 침대에서 보정해 보고, 며칠 측정한 데이터로 깊은 잠·깸 기준값 조정
- 잠들기 전 "수면 측정 시작" → Foreground Service에서 가속도 센서로 뒤척임 기록
- 마이크는 사용하지 않는다 (룸메이트 소리 간섭 방지)
- 선택 옵션(기본 꺼짐): Google Sleep API(ACTIVITY_RECOGNITION 권한)의 수면 확률 값 함께 사용
- 기상 구간 안에서 움직임이 늘면 얕은 잠으로 판단해 알람. 구간 끝 시각에는 무조건 울림
- 판단 기준(임계값)은 설정에서 조절 가능하게, 원시 데이터는 저장해 두어 나중에 튜닝할 수 있게

### 4단계 — 수면 기록과 분석 (사용자 요청: Sleep Cycle 참고)
#### 진행 상황 (2026-10-20)
- 완료: 수면의 질 점수(`sleep/SleepQuality.kt`, 3시간 이상만, 항목별 점수 표시), 주간 통계(`sleep/WeeklyStats.kt`,
  `ui/WeeklyStatsScreen.kt`, 요일별 막대 2개·지난주 대비·평균 취침/기상). 날짜는 모든 화면에서 **일어난 날** 기준.
- 개발용 가짜 데이터: debug 빌드에만 있는 `DebugSeedReceiver`
  → `adb shell am broadcast -a com.smartalarm.app.debug.SEED_SLEEP -n com.smartalarm.app/.debug.DebugSeedReceiver`
- 밤별 기록: 잠든/깬 시각, 총 수면 시간, 밤새 뒤척임 그래프(얕은 잠·깊은 잠 추정 구간)
- **수면의 질 점수**(0~100, 추정치): 수면 시간, 뒤척임 빈도, 잠들기까지 걸린 시간, 밤중에 깬 횟수 등을 조합.
  계산 방식은 화면에서 설명해 주고, 의학적 측정이 아님을 명시한다.
- **주간 통계**: 요일별 수면 시간·수면의 질 막대그래프, 주간 평균, 지난주 대비 변화, 평균 취침·기상 시각
- 3단계에서 저장한 원시 센서 데이터를 바탕으로 계산하므로, 3단계 데이터 구조를 정할 때 이 분석을 염두에 둔다.

### 5단계 — 편의 기능 (2026-10-21 사용자 선택: 낮잠 → 위젯 → 충전 알림 → 기상 확인)
- 사용자가 뺀 것: 진동 먼저 울리기(잘 모르겠음), 수면 메모(귀찮음), 이번만 건너뛰기, 수면 부채
- 낮잠 모드 완료: `ui/NapDialog.kt` 20분 / 30분 / 한 주기(잠드는 시간 + 90분). `Alarm.napAtMillis`(DB v3)에
  정확한 시각 저장 → 놓친 지 1시간 넘은 낮잠은 다음 날 울리지 않고 버림. 목록 대신 맨 위 "낮잠 중" 줄 + 취소.
- 홈 화면 위젯 완료: `widget/SleepWidget.kt`(기본 RemoteViews, 라이브러리 없음) + `widget/WidgetActionActivity.kt`.
  다음 알람을 기상 시각으로 보고 바로 측정 시작. 알람이 없으면 수면 주기 추천 → 저장하면 측정도 시작.
  알람 변경·측정 시작/끝 때 `SleepWidget.refresh()`로 다시 그림.
- 충전 알림 완료: `tracking/SleepReminder.kt`. 취침 시각이 매일 달라서 시각 대신 충전을 신호로 씀.
  JobScheduler "충전 중" 작업을 다음 알람 10시간 전부터 실행 → 조용한 알림 + "측정 시작" 버튼. 같은 알람에 한 번만.
  설정에서 끌 수 있음.
  2026-10-22 추가(사용자: "밤에 충전기 안 꽂을 수도 있잖아"): 추천 취침 시각(알람 − 잠드는 시간 − 90분×5)에도
  같은 알림을 JobScheduler 시간 작업(늦어도 10분 안)으로 띄움. 충전·취침 시각 중 먼저 오는 쪽 한 번만.
  설정 이름 "자기 전 측정 알림"(`AppSettings.sleepReminder`, 저장 키는 예전 그대로 charge_reminder).
  에뮬레이터 확인: 02:35 알람 → 취침 작업 18:50 예약, 알림 문구, 그 뒤 충전해도 중복 알림 없음.
- 에뮬레이터 확인: DB v2→v3 마이그레이션(알람 9개 유지), 낮잠 예약 초 단위 정확, 위젯 추가·측정 시작·"앱 열기",
  충전기 연결(`dumpsys battery set ac 1`) 5초 안에 알림 → 알림 버튼으로 측정 시작·알림 사라짐
- 다시 잠들기 방지 + 아침 기분 완료(사용자 아이디어 "알람 끄고 다시 잘 수도 있잖아"를 기분 평가와 합침):
  `alarm/WakeCheck.kt`. "끄기"를 누르면 3분 뒤 "일어났어요?" 알림(개운함·보통·피곤함 버튼) →
  2분 안에 답이 없으면 같은 알람을 다시 울림(setAlarmClock). 다시 알림·10분 자동 종료 때는 확인 안 함.
  기분은 `SleepSession.mood`(sleep.db v2, `sleep/Mood.kt`)에 저장, 목록·밤별 화면에 표시하고 밤별 화면에서 고칠 수 있음.
  설정에서 끌 수 있음(2026-11-05부터 **처음엔 꺼짐**, 사용자 요청). 에뮬레이터 확인: 답하면 안 울림, 답 안 하면 정확히 5분 뒤 다시 울림, 설정 끄면 확인 안 함.
  **2026-11-04 실제 폰 버그 수정: 5분마다 끝없이 울림.** 다시 울린 알람을 끄면 또 확인을 걸어서 무한 반복됐고,
  알림이 안 보이면(권한 꺼짐 등) 답할 방법도 없었음 → 다시 울리는 건 한 번뿐(`RingingAlarm.fromWakeCheck`),
  알림을 못 띄우면 확인 안 함(`WakeCheck.canAsk`), 기다리는 중 설정을 끄면 안 울림. 알람 화면에 "다시 잠든 것 같아서
  한 번 더 울려요" 표시. 에뮬레이터 확인: 끄기 → 5분 뒤 한 번 더 → 끄기 → 더 이상 예약 없음.
  사용자 요청 "딱 1번만": 아침마다 확인 1번(`WakeCheck.ONCE_WINDOW_MS` 3시간, 기기 보호 저장소에 마지막 확인 시각).
  다시 알림을 누른 뒤 끄더라도 같은 아침엔 또 확인하지 않음. 에뮬레이터 확인: 두 번째 끄기 → 예약 없음.
- 사용법 안내 완료(2026-11-03, 사용자 요청): `ui/OnboardingScreen.kt` 5장(소개·알람·측정·아침·준비).
  처음 실행 때 한 번(`SettingsRepository.onboardingDone`, "처음 값으로 되돌리기"와 별개), 설정 "사용법 다시 보기".
- 실제 폰(갤럭시 S21) 설치 방법(2026-11-03): 패밀리 링크로 USB 디버깅 불가 → USB "파일 전송" 모드로
  `assembleRelease` APK를 폰의 Download 폴더에 복사(PowerShell Shell.Application) → 폰 "내 파일"에서 설치.
  Play 프로텍트 "기기 보호를 위해 앱 차단됨" → "무시하고 설치하기". 같은 키로 서명돼 덮어 설치하면 데이터 유지.
- **2026-11-04 전체 점검(사용자: "테스트해서 허술한 부분 수정")**: 코드 검토 3갈래 + 에뮬레이터 시나리오로 찾아 고침.
  - 알람: 일찍 깨운 회차가 다시 알림·기상 확인·앱 열기·재부팅 뒤 정시에 또 울림 → `Alarm.doneUntilMillis`(DB v4)에
    울린 회차를 저장하고 `onFired`는 스마트 구간만큼 뒤부터 다음 회차를 찾음. 이름만 고쳐 저장하면 다시 알림 유지.
    다시 알림 중 다른 알람이 울리면 그 알람을 끄지 않음, 다음 회차 저장은 서비스가 끝나도 취소 안 되는 scope에서.
    알림이 막혀도 앱을 열면(onResume) 알람 화면으로. 지운·끈 알람의 기상 확인 취소. 오래 놓친 낮잠(다시 알림 포함) 정리.
  - 측정: 알람을 안 끄고 자동 멈춤돼도 측정 종료 + 14시간 뒤 자동 종료. 두 번 눌러도 한 번만 시작(wake lock 새지 않음).
    스마트 알람은 측정 시작 20분 뒤부터, 90초보다 오래된 칸은 무시, 구간 안 알람이 여럿이면 가장 이른 것 하나만.
    열린 기록 정리는 5분 넘게 저장이 없을 때만, 같은 칸 중복 저장은 무시, 평균 기상 시각은 18시 기준 평균.
  - 화면: 메인 화면 세로 고정, 대화상자 상태 유지, 알람 화면 시계 12시간제, 위젯에서 연 추천이 다시 뜨지 않음,
    낮잠·수면 주기 창의 "지금" 30초마다 갱신.
  - 에뮬레이터 확인: PIN 잠금 재부팅 → 잠금 해제 전 재예약, 일찍 울린 뒤 앱 다시 열어도 내일로 유지, 울리는 중 앱 열면
    알람 화면, 세 번 연타해도 측정 1번·wake lock 1개, 측정 끝내면 wake lock 0.
  - 남은 작은 것: 재부팅하면 기다리던 기상 확인은 사라짐(알람 자체는 유지).
- **알람 소리 고르기**(2026-11-05, 사용자 요청 "스포티파이 같은 거 연동", "프리미엄 없는 사람·다른 앱도 고려"):
  `alarm/AlarmSound.kt`, `Alarm.soundType/soundUri/soundName`(DB v5). 편집 창 "알람 소리" → 기본 알람음 / 폰 알람음 고르기
  (안드로이드 기본 선택 창) / 내 음악 파일(SAF, 계속 읽기 권한 유지) / 음악 앱에서 이어 듣기.
  음악 앱 모드는 앱 연동 없이 "재생" 미디어 키를 보내 마지막 음악 앱이 재생 → 미디어 볼륨을 알람 볼륨 비율(최소 절반)로 올렸다가
  끌 때 되돌림, 10초 안에 음악이 안 나오면(`isMusicActive`) 기본 알람음. 고른 파일을 못 읽으면 기본 알람음 → 내장 소리.
  울릴 때 DB에서 소리 종류를 읽는데 1.5초 넘으면 기본 알람음(진동은 바로 시작).
  Spotify 플레이리스트 직접 지정(App Remote SDK)은 보류: 2026-02부터 개발 모드는 Premium 필수·최대 5명, 외부 라이브러리 필요.
  에뮬레이터 확인: DB v4→v5 알람 유지, 음악 파일 앱 종료 상태에서 재생, 음악 앱 모드 10초 뒤 기본 알람음·미디어 볼륨 복원.
  확인 못 한 것: 실제 음악 앱(Spotify 등)이 재생 신호로 이어서 트는지 — 실제 폰에서 확인 필요.
- **잔잔한 기상 음악 + Spotify 플레이리스트**(2026-11-06, 사용자 요청 "있는 사람만 설정하도록", "잔잔한 기상음악도"):
  - 기상 음악: 직접 합성한 3곡(저작권 없음) `res/raw/alarm_calm_{bells,morning,waves}.ogg`, 만드는 스크립트 `tools/music/make_music.py`
    (numpy·scipy·soundfile, 이음매 없는 반복, 폰 스피커용 저음 제거). `AlarmSound.BUILTIN`(4), soundUri에 곡 key 저장(리소스 번호 X).
    `ui/SoundPickers.kt` `CalmMusicDialog`에서 미디어 볼륨으로 미리 듣기.
  - Spotify: `AlarmSound.SPOTIFY`(5), soundUri = `spotify:playlist|album|artist:ID`(`alarm/SpotifyUri.kt`, 테스트 5개).
    App Remote SDK 0.8.0 AAR을 `app/libs`에(Maven에 없음) + gson 2.13.2. `alarm/SpotifyRemote.kt`.
    Client ID는 `gradle.properties`의 `spotifyClientId` → `BuildConfig.SPOTIFY_CLIENT_ID`, **비어 있으면 Spotify 기능만 꺼짐**.
    대시보드 등록값: 패키지 `com.smartalarm.app`, 리디렉트 `smartalarm://spotify-callback`,
    SHA1 `A8:88:1D:D0:2A:D2:B2:DE:EC:F2:90:50:FF:55:F3:39:BF:22:79:17`(debug 키 = release 서명 키).
    Spotify 규칙: 개발 모드는 Premium 필요, 최대 5명(대시보드에 이메일 추가).
    울릴 때: 앱 전체 context로 연결(인증 창 없이) → 이 폰으로 전환 → 섞어 재생, 미디어 볼륨 키움. 연결 실패 즉시 / 15초 안에
    음악 없으면 기본 알람음. 끌 때 Spotify 멈춤·연결 끊기·미디어 볼륨 복원. 늦게 도착한 연결은 token으로 무시.
  - 에뮬레이터 확인: 앱 종료 상태에서 기상 음악 재생(APK 안 OGG), 미리 듣기, 짧은 링크 안내,
    Spotify 앱 없음 → 0.2초 만에 기본 알람음·미디어 볼륨 복원.
  - 2026-11-06 대시보드 등록 완료(사용자 계정, 앱 이름 SmartAlarm, Development mode), Client ID를 gradle.properties에 넣음.
  - 확인 못 한 것: 실제 Spotify 연결·재생(폰에서 "연결하고 들어 보기"), 잠금 화면에서 Spotify가 재생을 시작하는지, 기상 음악 음질(사용자 청취).
- **내 수면 주기 추정**(2026-11-05): `sleep/CycleEstimator.kt`(순수 Kotlin, 테스트 5개). 4시간 넘는 최근 14밤에서
  뒤척임(ln(1+n), 10분 평균)의 자기상관 봉우리를 70~120분에서 찾고, 3밤 이상이면 중앙값을 5분 단위로.
  수면 기록 화면 맨 위에 표시, 측정 종료·기록 화면에서 `SettingsRepository.setPersonalCycle`로 저장("처음 값으로 되돌리기"와 별개).
  설정 "내 수면 주기로 추천"(처음엔 꺼짐)을 켜면 수면 주기 계산·낮잠 한 주기·추천 취침 알림에 사용(`AppSettings.cycleMinutes`).
  에뮬레이터: 90분 패턴 가짜 데이터 12밤 → 90분.
- 개발용 즉시 울리기(debug 빌드만):
  `adb shell am broadcast -a com.smartalarm.app.debug.RING_NOW --el alarm_id 1 -n com.smartalarm.app/.debug.DebugSeedReceiver`
- 에뮬레이터 화면 캡처가 검게 나올 때가 있음 → `uiautomator dump` 글자로 확인
- 화면이 켜져 있으면 알람이 전체 화면 대신 알림(헤드업)으로 뜸 — 안드로이드 기본 동작. 끄기는 알림 버튼으로.

- **알람 여러 개 지우기**(2026-11-24 사용자 요청 "꾹 눌러서 일괄 선택"): 알람 줄을 꾹 누르면 선택 모드
  (`AlarmListScreen` selectedIds, 위에 "N개 선택 · 전체 선택 · 취소" + "N개 삭제", 뒤로 가기 = 취소, 스위치 대신 체크).
  지우면 바로 지우고 아래 알림 "되돌리기"(10초)로 같은 번호·값 그대로 복구(`AlarmRepository.deleteAll/restore`,
  지난 다시 알림은 버림). 편집 창의 삭제도 같은 되돌리기. 낮잠 줄은 고를 수 없음.
  에뮬레이터 확인: 꾹 눌러 2개 선택 → 삭제 → 예약 취소, 되돌리기 → 목록·예약 복구, 뒤로 가기로 선택 해제.

- **새 버전 알림**(2026-11-24 사용자 요청 "자동으로 업데이트 알림", 선택: 누르면 내려받기 페이지 열기):
  `update/UpdateChecker.kt` — 공개 저장소 `releases/latest` API의 `tag_name`을 `BuildConfig.RELEASE_TAG`와 비교
  (`update/VersionTag.kt`, 테스트 4개). 하루 한 번 `UpdateCheckJob`(JobScheduler 주기 24시간, 인터넷 연결 시, 재부팅 유지)이
  새 태그마다 알림 한 번(소리 없음), 알람 목록을 열 때(3시간에 한 번만 요청) 맨 위에 "새 버전이 있어요 · 내려받기".
  권한 INTERNET + ACCESS_NETWORK_STATE(일반 권한, 네트워크 조건 작업에 필요). 설정 "새 버전 알림"(처음엔 켜짐)을 끄면
  예약 취소·요청 안 함. 보내는 것은 GitHub API 요청뿐(User-Agent "SmartAlarm-update-check").
  에뮬레이터 확인(옛 태그로 빌드): 목록 안내, 작업 강제 실행 → 알림, 누르면 브라우저, 다시 실행해도 같은 알림 안 뜸, 끄면 작업 없음.
  첫 적용 버전 2026-11-24-2는 직접 설치해야 하고 그다음 버전부터 알림이 뜬다.
  **2026-11-27 앱 안에서 바로 설치**(사용자 선택): 앱을 열 때 새 버전이면 `ui/UpdateDialog.kt` 창(바뀐 것 = 릴리스 노트의
  "## 바뀐 것" 부분, `update/ReleaseNotes.kt` 테스트 2개, 크기). [업데이트] → "이 출처 허용"이 꺼져 있으면 설정 화면 안내,
  돌아오면 이어서 → `update/UpdateInstaller.kt`가 cacheDir에 내려받고 크기·sha256(API asset의 digest) 확인 →
  PackageInstaller 세션 → `UpdateInstallReceiver`가 확인 화면을 띄움. 실패 이유를 창에 표시(취소·Play 프로텍트·막힘·서명).
  [나중에] = 그 버전은 창 안 띄움(목록 위 줄·알림은 남음), 알림을 누르면 창이 열림(`MainActivity.EXTRA_SHOW_UPDATE`).
  권한 REQUEST_INSTALL_PACKAGES 추가. APK 주소는 github.com으로 시작할 때만 씀. 릴리스 노트에 "## 바뀐 것"을 꼭 쓴다.
  에뮬레이터 확인(옛 태그 debug → 최신 릴리스): 창, 허용 안내 → 돌아오면 내려받기 12.9MB·sha256 일치 → 설치 확인 화면,
  취소 시 메시지, 나중에 → 다시 열어도 창 없음, 알림 → 창. 마지막 "Update" 뒤 Play 프로텍트 검사 창에서 멈춤(에뮬레이터에서
  우회하지 않음) — 실제 폰에서 "무시하고 설치하기"로 끝까지 되는지 확인 필요.

- **기본 알람 소리**(2026-11-25 사용자 요청 "알람 소리 기본값을 바꾸도록", 선택: 기본으로 둔 알람 모두):
  설정 "기본 알람 소리"(`AppSettings.defaultSoundType/Uri/Name`, `setDefaultSound`로만 저장 → "처음 값으로 되돌리기"와 별개).
  soundType DEFAULT(0) = "기본 소리" → 울릴 때 `AlarmRingingService.withDefaultSound`가 설정 소리로 바꿔 씀(1.5초 안에 못 읽으면 폰 기본).
  새 알람·기존 "기본" 알람 모두 따라감, 알람마다 고른 소리는 그대로. 알람에서 폰 알람음 창의 "기본값"을 고르면
  RINGTONE + `DEFAULT_ALARM_ALERT_URI`("폰 기본 알람음")로 저장해 설정을 따라가지 않게.
  고르기 흐름은 `ui/SoundPicker.kt`(편집 창·설정 공용). 편집 창 이름 "기본 소리 · 지금 소리"(`AlarmSound.alarmLabel`).
  에뮬레이터 확인: 기본을 음악 앱으로 → 기본 알람이 음악 앱 재생 신호, 폰 기본으로 되돌리면 알람음.

- **2026-12-22 전체 점검(2차)** — 코드 검토 + 린트 + 에뮬레이터로 찾아 고침(버전 태그 2026-12-22):
  - 스마트 알람 줄줄이 앞당김: 뒤척임 한 번에 구간 안 알람들이 30초 간격으로 모두 울려 예비 알람까지 사라졌음(옛 빌드로 재현).
    → 울리는 중이거나 다시 알림을 기다리는 중(`AlarmRepository.isSnoozing`)이면 앞당기지 않음. 예비 알람은 정시에 울림.
  - 안드로이드 11 이하에서 메인 화면이 튕김(`Duration.toHoursPart`는 API 31부터) → 직접 나눔, `RemainingTimeTest` 2개.
    **배포 전에 `lintDebug`의 NewApi 오류를 확인한다**(local.properties PropertyEscape 오류는 무시해도 됨).
  - 앞 알람이 울리는 중 화면을 끄면 다음 알람이 소리만 나고 화면이 안 켜짐 → 알림 번호를 번갈아(1001/1002) 새 알림으로 올림.
  - 앞 알람이 안 꺼진 채 다음 알람이 울리면 CPU 깨우기 시간이 연장되지 않던 것 → 새로 잡음.
  - 고른 소리 파일은 뒤에서 준비(4초 넘으면 기본 알람음), 재생 중 오류·DB 오류에도 기본 알람음. 파일 고르기는 폰 안 파일만(`EXTRA_LOCAL_ONLY`).
  - 서비스는 `stopSelf(lastStartId)`로 끝냄(끄는 순간 다른 알람이 시작돼도 사라지지 않게).
  - 기상 확인으로 한 번 더 울릴 때 회차 처리를 다시 하지 않음(그 사이 내일로 켜 둔 한 번짜리 알람이 꺼지던 것).
  - 밤사이 측정이 멈춘 채 정시에 울리면 "밤사이 측정이 멈춰서 정시에 울렸어요"(`SmartWakeOutcome.INTERRUPTED`, 예전엔 "안 켜서").
  - 측정 중에는 업데이트 창을 저절로 안 띄우고, 직접 열면 측정이 끊긴다고 알림.
  - 에뮬레이터에서 20분 기다리지 않고 시험: `adb shell settings put global auto_time 0` + `adb shell cmd alarm set-time <ms>`로 시계를 돌린다.
  - 확인 못 한 것: 안드로이드 11 이하 실제 화면(에뮬레이터 이미지 없음, 린트로만 확인), 클라우드 파일이 멈추는 경우, 실제 폰.

### 나중에 — iOS 버전 (희망 사항)
- 사용자는 안드로이드 폰 사용 중. iOS는 안드로이드 버전이 안정된 뒤 검토한다.
- iOS 빌드에는 Mac + Xcode, 실기기 테스트에는 아이폰이 필요하다 (Windows만으로는 불가).
- 대비책: 수면 분석 로직(센서 데이터 → 얕은 잠 판단)은 안드로이드 API에 의존하지 않는 순수 Kotlin으로 분리해 두어,
  나중에 Kotlin Multiplatform으로 iOS와 공유할 수 있게 한다. 알람 울리기·센서 수집은 플랫폼별로 따로 만든다.

## 작업 규칙
- 새 기능은 먼저 계획을 짧게 설명하고 사용자 확인을 받은 뒤 구현한다.
- 한 번에 작은 단위로 변경하고, 변경 후 항상 빌드가 되는지 확인한다.
- 알람이 "안 울리는" 버그는 최우선으로 다룬다. 알람 예약/해제 로직을 바꿀 때는 재부팅·앱 종료·도즈 모드 상황을 같이 점검한다.
- 기능 단위로 git 커밋한다. 커밋 메시지는 한국어로 짧게.
- 수면 단계 판단은 의학적 정확도가 아닌 추정치임을 UI 문구에서 과장하지 않는다.
- 마이크 녹음 등 민감한 권한은 사용자에게 먼저 묻고 추가한다.

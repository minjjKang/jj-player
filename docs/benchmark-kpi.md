# JJ Player 성능 벤치마크 및 KPI 가이드 (`docs/benchmark-kpi.md`)

> 최종 갱신: 2026-12-09 · 기준 엔진: Media3 ExoPlayer `1.11.1` + NextLib FFmpeg 확장 + Native `libass`
>
> 이 문서는 JJ Player 성능 최적화 과정에서 정립한 실기기 벤치마크 방법론, 점수 산식, 기준선(Baseline / 경쟁 앱), 자동화 실행 스크립트([scripts/bench_scrub.py](../scripts/bench_scrub.py)), 그리고 향후 릴리스·리팩토링 시 지속적으로 적용할 KPI(Key Performance Indicator) 회귀 게이트를 정의합니다.
>
> 관련 선행 성능 기록: [poc-results.md](poc-results.md) · [av1-hillclimb.md](av1-hillclimb.md) · [seek-latency.md](seek-latency.md) · [exoplayer-performance.md](exoplayer-performance.md)

---

## 1. 핵심 KPI 요약 대시보드

| 영역 | KPI 지표 | 기준선 (개선 전) | 경쟁 기준선 (Samsung Video) | 현재 실측 (`df4d636`) | 목표 (Target) | 회귀 차단 게이트 (Fail) |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| **라이브 스크러빙** | `SCRUB_SCORE` (12케이스 평균, 낮을수록 우수) | `996.82` (`301c8f8`) | — | **`40.55`** (R2) | `≤ 50.0` | `> 60.0` |
| **라이브 스크러빙** | `LIVE_SCORE` / `EFF_SCORE` (SurfaceView 실프레임) | `968.40` | — | **`37.75`** (R2) | `≤ 48.0` | `> 58.0` |
| **탐색→재생 시작** | 다양성 코덱/GOP/HTTP 17케이스 `SEEK_START_SCORE` | `1,000.05` (`55755e0`) | — | **`254.64`** (`3.93×` 개선) | `≤ 300.0` | `> 400.0` |
| **라이브 스크러빙** | 360p 전방 제스처 `med_gap` / `visual_lag` | `> 700 ms` | `15.5–16.0 ms` / — | **`9.0–10.0 ms`** / **`2.3–2.7 ms`** | `≤ 12 ms` / `≤ 5 ms` | `> 20 ms` / `> 15 ms` |
| **라이브 스크러빙** | 4K H.264 (6s GOP) 전방 `distinct` / `med_gap` | `1–3장` / `> 700 ms` | `18장` / `57.0 ms` | **`31–32장`** / **`44.0–45.0 ms`** | `≥ 28장` / `≤ 48 ms` | `< 20장` / `> 60 ms` |
| **라이브 스크러빙** | 손 뗀 후 재생 재개 (`resume_ms`, 12케이스 중앙값) | `96–500 ms` | — | **`37.0 ms`** (`0–66 ms`) | `≤ 60 ms` | `> 100 ms` |
| **정확 탐색 / 더블탭** | 연속 더블탭 위치 오차 (6s GOP, 5s 간격 기준) | 키프레임 고정 (오차 수 초) | — | **`0 초`** (`00:27→00:42→00:37`) | `≤ 1 초` (키프레임 스냅 0회) | `> 1 초` 또는 동일 시각 정체 |
| **정확 탐색 / SMB** | `±skipDeltaMs` 백그라운드 GOP 프리페치 커버리지 | 키프레임 단일 오프셋 | — | **전체 GOP 범위 (최대 4 MiB/범위)** | `±skipDeltaMs` + 연속 탭 다음 구간 | 수요 읽기 블로킹 발생 |
| **엔진 커버리지** | ExoPlayer 우선 경로 유지율 (로컬/SMB + 외부자막/지연/증폭/HW+/SW) | 외부 자막·지연·증폭 시 VLC 폴백 | — | **전체 ExoPlayer 처리** (`515b3ab`) | 미지원 코덱·예외 시에만 VLC 폴백 | 일반 MP4+ASS/지연/증폭에서 VLC 폴백 |
| **안정성 / 품질** | 빌드·단위 테스트·Android Lint · 런타임/코덱 오류 | — | — | **100% 통과 · 오류 `0건`** | 오류 `0건` | 테스트/Lint 실패 또는 `CodecException` |

---

## 2. 표준 측정 환경 및 테스트 자산

모든 실기기 KPI 측정은 아래 표준 환경에서 수행하여 기기 편차를 통제합니다.

### 2.1 기준 테스트 기기
- **기기**: Samsung Galaxy Tab S9+ (`SM-X810`, ADB Serial: `R54WC00CQ4Y`)
- **SoC / 디스플레이**: Snapdragon 8 Gen 2 / 120 Hz (`vsyncPeriod = 8.33 ms`) / 가로 해상도 `2800 × 1752`
- **OS**: Android 15 / 16 (API 35+, `BUFFER_FLAG_DECODE_ONLY` 및 `REQUESTED_FRAME_RATE_CATEGORY_HIGH` 활성)

### 2.2 표준 테스트 영상 (`/sdcard/Movies/`)

| 케이스 ID | 기기 경로 | 코덱 | 해상도 | 길이 | GOP 간격 | 측정 목적 |
| --- | --- | --- | --- | ---: | ---: | --- |
| `AV1-360p` | `/sdcard/Movies/jj-seek-lab-01a236-av1.mp4` | AV1 | `640 × 360` | 100초 | 6초 | AV1 디코더 라이브 스크러빙·역방향 탐색 |
| `H264-360p` | `/sdcard/Movies/jj-seek-lab-01a236-h264.mp4` | H.264 (AVC) | `640 × 360` | 100초 | 6초 | 저해상도 H.264 120Hz 한계 응답성 확인 |
| `4K-H264-150s` | `/sdcard/Movies/jj-4k-150s.mp4` | H.264 (AVC) | `3840 × 2160` | 150초 | 6초 | 고부하 4K GOP 디코딩·역방향 탐색·더블탭 정확도 |

### 2.3 표준 터치 좌표 (가로 `2800 × 1752`)
- **가로 스와이프 제스처**: `y = 876`, `x = 500 ↔ 2250`, 드래그 시간 `1,500 ms`
- **하단 재생바(SeekBar) 드래그**: `y = 1590`, `x = 500 ↔ 2250`, 드래그 시간 `1,500 ms`
- **더블탭 영역**: 좌측 `x = 500, y = 876` / 중앙 `x = 1400, y = 876` / 우측 `x = 2300, y = 876`

---

## 3. 벤치마크 1: 실시간 스크러빙 (`JJScrubBench`)

### 3.1 앱 내부 디버그 텔레메트리 규격 (`BuildConfig.DEBUG` 전용)

[ExoPlayerEngine.kt](../app/src/main/java/dev/jj/player/player/engine/ExoPlayerEngine.kt)는 디버그 빌드에서만 `JJScrubBench` 태그로 아래 이벤트를 기록합니다. **회귀 비교의 일관성을 위해 이 로그 포맷과 시점은 삭제·변조하지 않습니다.**

| 이벤트 | 로그 포맷 | 기록 시점 |
| --- | --- | --- |
| `begin` | `begin t=<elapsedRealtimeMs>` | `beginScrub()` 진입 |
| `input` | `input target=<targetMs> t=<elapsedRealtimeMs>` | `scrubTo()` 터치 입력 수신 |
| `frame` | `frame pts=<ptsMs> t=<elapsedRealtimeMs>` | `VideoFrameMetadataListener`에서 실제 `SurfaceView` 프레임 출력 직전 |
| `preview` | `preview pts=<ptsMs> w=<w> h=<h> t=<elapsedRealtimeMs>` | (선택적 프리뷰 레이어 사용 시) 실제 디코딩된 `≥ 320×180` 비트맵을 화면에 그린 직후 |
| `end` | `end target=<targetMs> t=<elapsedRealtimeMs>` | `endScrub()` 손 뗌 시점 |
| `resumed` | `resumed pts=<ptsMs> t=<elapsedRealtimeMs>` | 스크러빙 종료 후 실제 재생이 재개된 첫 프레임 |

### 3.2 12-케이스 매트릭스 및 지표 정의

3개 영상(`AV1-360p`, `H264-360p`, `4K-H264-150s`) × 2개 입력 경로(`gesture`, `seekbar`) × 2개 방향(`fwd`: `15s` 시작, `bwd`: `duration - 15s` 시작) = **총 12개 케이스**를 연속 실행합니다.

각 케이스에서 `t_start = inputs[0].t`, `t_end = ends[-1].t` 구간 내 출력 프레임(`t_start <= t <= t_end + 80ms`)을 수집하고, 직전 프레임과 PTS 차이가 `15 ms` 이상인 프레임만 고유 프레임(`distinct`)으로 집계합니다.

- **`first_ms`**: 첫 터치(`t_start`)부터 첫 고유 프레임 표시까지 걸린 시간(ms)
- **`visual_lag_ms`**: 각 고유 프레임 표시 시각 `tf`와, 손가락 입력 타임라인에서 해당 `pts_f`를 통과한 보간 시각 `t_at_pts`의 차이(`tf - t_at_pts`)의 중앙값(ms). 선행 예측(음수 지연)은 과도한 선행을 막기 위해 `min(80, |lag| × 0.5)`로 페널티 적용
- **`med_gap_ms`**: 연속된 고유 프레임 간 표시 간격의 중앙값(ms)
- **`max_freeze_ms`**: `max(최대 프레임 간격, first_ms, 마지막 프레임~t_end 정체 시간)`(ms)
- **`distinct` / `fps`**: 드래그 구간 내 고유 표시 프레임 수 및 유효 표시 FPS
- **`resume_ms`**: 손 뗌(`end`)부터 정상 재생 첫 프레임(`resumed`)까지 지연(ms)
- **`final_err_ms`**: 최종 목표(`end target`)와 재개 첫 프레임 PTS의 오차(ms)

### 3.3 점수 산식 (낮을수록 우수, 이론적 하한 `0.0`)

1. **스트림 점수 (`live` = `SurfaceView` 전용, `effective` = `SurfaceView ∪ preview`)**:
   - `shortfall_penalty = max(0, 10 - distinct) × 40.0` (1,500ms 드래그 중 최소 10개 고유 프레임 미만 시 페널티)
   - `stream_score = 0.25 × first_ms + 0.35 × visual_lag_ms + 0.25 × med_gap_ms + 0.15 × max_freeze_ms + shortfall_penalty`
2. **케이스 종합 점수**:
   - `err_penalty = max(0, (final_err_ms - 6500) / 50.0)`
   - `combined_score = 0.60 × effective.score + 0.40 × live.score + 0.10 × resume_ms + err_penalty`
3. **최종 KPI**:
   - **`SCRUB_SCORE`**: 12개 케이스의 `combined_score` 산술 평균
   - **`EFF_SCORE`**: 12개 케이스의 `effective.score` 산술 평균
   - **`LIVE_SCORE`**: 12개 케이스의 `live.score` 산술 평균

### 3.4 경쟁 기준선: Samsung Video Player (`com.samsung.android.video` / `APlayer`)

동일 기기(`SM-X810`) 및 동일 3개 영상에서 1,500ms 시크바 연속 드래그로 관측한 삼성 기본 플레이어 실측치입니다.

| 영상 / 방향 | 고유 프레임 (`n`) | 1st (ms) | med_gap (ms) | max_freeze (ms) | 유효 FPS |
| --- | ---: | ---: | ---: | ---: | ---: |
| `AV1-360p` / fwd | 65 | 22.0 | 15.5 | 87.0 | ~45 FPS |
| `AV1-360p` / bwd | 27 | 19.0 | 14.0 | 149.0 | ~33 FPS |
| `H264-360p` / fwd | 53 | 38.0 | 16.0 | 87.0 | ~41 FPS |
| `H264-360p` / bwd | 28 | 79.0 | 16.0 | 128.0 | ~32 FPS |
| `4K-H264-150s` / fwd | 18 | 59.0 | 57.0 | 256.0 | ~15 FPS |
| `4K-H264-150s` / bwd | 15 | 70.0 | 58.0 | 723.0 | ~10 FPS |

> **분석 시사점**: 삼성 `APlayer`는 스크러빙 중 오디오 비활성화, GOP 간 이동 시 `CLOSEST_SYNC`, 짧은 전방 이동(<2s) 시 flush 없는 `SMARTSEEK_FORWARD_ACCURATE`, 터치 시 120Hz 주사율 승격을 사용합니다. 반면 4K에서 동일 키프레임을 중복 디코딩하거나 정확 탐색 진입 시 256–723ms 멈춤이 발생했습니다.

### 3.5 최적화 라운드별 KPI 추이 (`996.82 → 49.97`, **19.9× 개선**)

| 단계 / 커밋 | 주요 최적화 내용 | `SCRUB_SCORE` | `EFF_SCORE` | `LIVE_SCORE` | 비고 |
| --- | --- | ---: | ---: | ---: | --- |
| **Baseline** (`301c8f8`) | 기존 `SeekParameters.EXACT` 매 이벤트 호출 (1–3장, 696–1,431ms 멈춤) | `996.82` | `968.40` | `968.40` | 기준선 |
| **Hillclimb R1** (`6fc3969`) | Media3 `ScrubbingModeParameters` 튜닝, 키프레임 중복 제거, 유계 sync-preroll 스케줄링 | `83.73` | `60.57` | `60.57` | 11.9× 개선 |
| **Hillclimb R2** (`2776067`) | 1ms `fastPollUntilMs` 렌더러 폴링, API 34+ `BUFFER_FLAG_DECODE_ONLY`, 빠른 커밋 핸드오프 | `71.76` | `66.10` | `66.10` | 전방 `~35`, 후방 병목 잔존 |
| **Hillclimb R3** (`1312318`) | 지연시간 적응형 GOP 스케줄러(역방향 키프레임 기아 해소), 4K 디코드 지연 선행 예측 보정 | `50.00` | `46.23` | `46.23` | 삼성 플레이어 전 구간 상회 |
| **Exact Seek** (`39f97bd`) | 정확 탐색 `fastPollUntilMs`, GOP 범위 캐시 워밍, `PlayerMessage` A-B 반복 | `53.77` | — | — | 회귀 게이트 이내 |
| **Double-Tap Exact** (`df4d636`) | 더블탭 정확화 + 정확 탐색 500ms `KEY_OPERATING_RATE` 부스트 + 일시정지 flush 생략 | `49.97` | `46.14` | `46.14` | 이전 최고 기록 |
| **Seek-Start Hillclimb R1** (`99f5a2d`) | MP4/fMP4 AVC·HEVC 의존성 플래그 + MKV Annex-B 비참조 분류기 + API 31+ Async MediaCodec + 시크바 직접 탭 경로 + `ExactSeekBoost` + HTTP 2-스트라이프 + `LocalSeekReadAhead` + 정지 오디오 선복구 | `43.08` | `39.77` | `39.77` | `SEEK_START_SCORE` `1000.05 → 324.93` |
| **Seek-Start Hillclimb R2** (`852830f`) | 재생 중 동일 GOP 무-플러시 전방 연속 탐색(`PlaybackAudioRenderer`+`DelayedTextRenderer`) + `1024fps` VPU 버스트 & `KEY_LOW_LATENCY=0` + HTTP 3-스트라이프 리드 워밍 + `SeekJoinFrames` 재개 프레임 보호 | **`40.55`** | **`37.75`** | **`37.75`** | **`SEEK_START_SCORE 254.64`** (`3.93×`, 1080p60 더블탭 `17.6×` 단축) |
| **Seek-Start Hillclimb R3** (저사양·공통) | SDK 31–35 HW `c2.*` `configure()` 시점 `getAchievableFrameRatesFor` 버스트 협상 + `ExactSeekBoost` 4프레임/250ms 조인 윈도우 지연 복귀 및 Async 콜백 인지 폴링 + `AnnexBPreroll` O(1) 헤더 조기 거부 + 롱GOP(`>6.5s`) 빠른 드래그 릴리즈 동기 프레임 재사용 | — | — | — | **QCOM `SM6450`**: `641.51 → 504.14` (`-21.4%`), **MTK `MT8775`**: `544.80 → 503.36–532.89` (4K HEVC `-575ms`, SW AV1 `-67~91ms`) |

### 3.6 최신 기준선 상세 성적표 (`df4d636`, 12/12 케이스)

| 케이스 | `effScore` | `1st` (ms) | `visual_lag` (ms) | `med_gap` (ms) | `max_freeze` (ms) | `distinct` (`n`) | `resume` (ms) | `combined` |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `AV1-360p/gesture/fwd` | 17.4 | 15.0 | 2.7 | 10.0 | 68.0 | 105 | 0.0 | 17.4 |
| `AV1-360p/gesture/bwd` | 70.9 | 94.0 | 23.2 | 63.0 | 157.0 | 20 | 50.0 | 75.9 |
| `AV1-360p/seekbar/fwd` | 48.7 | 105.0 | 8.3 | 15.0 | 105.0 | 70 | 61.0 | 54.8 |
| `AV1-360p/seekbar/bwd` | 43.6 | 38.0 | 10.2 | 32.0 | 150.0 | 37 | 46.0 | 48.2 |
| `H264-360p/gesture/fwd` | 12.4 | 16.0 | 2.3 | 9.0 | 36.0 | 130 | 40.0 | 16.4 |
| `H264-360p/gesture/bwd` | 62.2 | 71.0 | 26.6 | 53.0 | 146.0 | 24 | 45.0 | 66.7 |
| `H264-360p/seekbar/fwd` | 44.6 | 92.0 | 10.6 | 16.5 | 92.0 | 65 | 34.0 | 48.0 |
| `H264-360p/seekbar/bwd` | 44.9 | 31.0 | 13.0 | 40.0 | 151.0 | 36 | 32.0 | 48.1 |
| `4K-H264-150s/gesture/fwd` | 35.4 | 17.0 | 21.2 | 45.0 | 83.0 | 32 | 48.0 | 40.2 |
| `4K-H264-150s/gesture/bwd` | 73.4 | 52.0 | 18.0 | 62.0 | 257.0 | 17 | 5.0 | 73.9 |
| `4K-H264-150s/seekbar/fwd` | 48.0 | 60.0 | 10.9 | 44.0 | 121.0 | 31 | 66.0 | 54.6 |
| `4K-H264-150s/seekbar/bwd` | 52.2 | 17.0 | 25.4 | 53.5 | 171.0 | 23 | 32.0 | 55.4 |
| **12케이스 평균** | **46.14** | **50.7** | **14.4** | **35.7** | **129.3** | **49.2** | **38.3** | **`49.97`** |

> **설계 원칙 (Hillclimb R2 학습)**: 4K 구간에서 별도 백그라운드 `FrameExtractor`를 돌리면 주 HW 디코더와 경합해 `SCRUB_SCORE`가 오히려 악화(`77.99` vs 순수 라이브 `71.76` → `49.97`)되었습니다. 따라서 라이브 `SurfaceView` 파이프라인 자체(`LIVE_SCORE == EFF_SCORE`)를 최적화하는 방향을 원칙으로 유지합니다.

---

## 4. 벤치마크 2: 정확 탐색 · 연속 더블탭 · A-B 반복 · SMB 프리페치

스크러빙(드래그 미리보기)과 달리 **더블탭 건너뛰기, A-B 구간 반복, `+1프레임` 이동**은 키프레임 스냅 없이 **정확한 목표 타임스탬프(`SeekParameters.EXACT`)**에 빠르게 안착해야 합니다.

### 4.1 정확 탐색 KPI 검증 항목

| 검증 항목 | 테스트 방법 | 합격 기준 (KPI) | 현재 실측 (`df4d636`) |
| --- | --- | --- | --- |
| **연속 더블탭 정확도 (긴 GOP)** | 6초 GOP 4K 영상(`jj-4k-150s.mp4`), 5초 건너뛰기 설정, 일시정지 상태에서 우측 4연타(`+15s`) 후 좌측 2연타(`-5s`) | 키프레임에 정체되지 않고 오차 `≤ 1초`로 누적 이동 | `00:27` → **`00:42`** (`+15s`) → **`00:37`** (`-5s`), 오차 `0초` |
| **키프레임 스냅 옵션 격리** | `fastScrubPlayback` ON 상태에서도 더블탭 실행 | 드래그/시크바만 키프레임 스냅, 더블탭은 항상 정확 이동 | `GestureControllerTest` 및 실기기 확인 |
| **정확 탐색 HW 디코더 가속** | `PlaybackVideoRenderer.getCodecOperatingRateV23()` | 정확 탐색 후 500ms 동안 HW 최대 지원 FPS(최대 120fps) 부스트, 종료 후 정상 복귀 | 단위/실기기 `CodecException` 0건, `SCRUB_SCORE 49.97` |
| **일시정지 동일 GOP 전방 flush 생략** | 일시정지 중 동일 GOP 내 전방 정확 탐색 / `+1프레임` | `scrubbingModeEnabled` 일시 활성으로 MediaCodec flush 생략 | 코드 경로 및 일시정지 더블탭 무오류 검증 |
| **SMB/HTTP 전체 GOP 프리페치** | `SkipPrefetch.ranges()` + `HttpPageCache.prefetchRanges()` | `±skipDeltaMs` 및 연속 탭 다음 방향 전체 GOP(최대 4 MiB/범위, 8범위 상한) LRU 적재, 수요 읽기 우선 양보 | `SkipPrefetchTest` · `HttpPageCacheTest` 통과 |
| **A-B 구간 반복 정밀도** | `ExoPlayerEngine.setAbRepeat()` (`PlayerMessage` 기반) | `endMs` 도달 즉시 `startMs`로 정확 루프, 타임라인/시크바/ASS 타임스탬프 왜곡 없음 | `warmSeekGop(startMs)` 사전 적재 + 단위/빌드 통과 |

---

## 5. 벤치마크 3: ExoPlayer 경로 커버리지 및 안정성 게이트

과거 libVLC 폴백 시 발생하던 탐색 지연·SMB 초기 로딩 5초 지연을 방지하기 위해 아래 조건을 상시 회귀 게이트로 유지합니다.

1. **ExoPlayer 기본 경로 유지 (`515b3ab`)**
   - 로컬/SMB MP4·MKV에서 외부 텍스트 자막(`.ass`, `.ssa`, `.srt`, `.vtt`, `.ttml`, `.smi`), 자막 지연(`DelayedTextRenderer`/`DelayedSubtitleExtractor`), 오디오 지연(`ForwardingAudioSink`), 100–200% 볼륨 증폭(`VolumeBoostAudioProcessor`), `HW+`/`SW` 디코더 선택(`DecoderWarmup.selectorFor`) 모두 ExoPlayer로 처리합니다.
   - `dav1d`/`gles2` 또는 `mediacodec`/`android_display`(libVLC)로의 비의도적 폴백 발생 시 회귀로 간주합니다.
2. **초기 실행 및 안정성 로그 게이트**
   - `adb logcat -d -s JJExoPlayback:W ExoPlayerImplInternal:E AndroidRuntime:E MediaCodec:E` 출력이 **`0건`**이어야 합니다.
   - 앱 설치·재실행 시 크래시, `UnsafeOptInUsageError` Lint 오류, 단위 테스트 실패가 없어야 합니다.

---

## 6. 지속적 KPI 실행 및 회귀 검증 절차

성능에 영향을 줄 수 있는 변경(플레이어 엔진, 제스처/시크바 UI, 캐시/네트워크, Media3 버전 업그레이드) 후 아래 순서로 검증합니다.

### Step 1. 빌드 · 단위 테스트 · Android Lint (필수 게이트)
```powershell
.\scripts\build.ps1
```
- `:app:testDebugUnitTest`, `:app:assembleDebug`, `:app:lintDebug` 모두 성공해야 합니다.

### Step 2. 실기기 설치 및 KPI 통합 벤치마크 (`scripts/bench_scrub.py`)

[scripts/bench_scrub.py](../scripts/bench_scrub.py)는 `.tools/` 또는 `PATH`의 `adb`와 연결 기기, 화면 해상도를 자동 감지해 12개 스크러빙 케이스와 선택적 더블탭 정확도·오류 로그 검증을 한 번에 수행합니다.

```powershell
# 1) 빌드 + 설치 + 12케이스 스크러빙 + 더블탭 정확도 + KPI 회귀 게이트 판정 (원스톱)
python .\scripts\bench_scrub.py --verify-double-tap --check-kpi

# 2) 이미 설치된 디버그 APK로 빠르게 회귀 검증만 실행
python .\scripts\bench_scrub.py --skip-build --verify-double-tap --check-kpi

# 3) 특정 케이스만 부분 실행하거나 JSON 리포트 저장
python .\scripts\bench_scrub.py --skip-build --case 4K-H264 --json --output build\kpi-report.json
```

#### 주요 CLI 옵션 (`scripts/bench_scrub.py`)

| 옵션 | 설명 |
| --- | --- |
| `--serial <id>` | 대상 ADB 기기 시리얼 지정 (미지정 시 `JJ_BENCH_SERIAL` 환경변수 또는 단일 연결 기기 자동 선택) |
| `--skip-build` | Gradle 빌드 및 APK 설치를 건너뛰고 기기에 설치된 디버그 APK를 바로 측정 |
| `--mode {all,gesture,seekbar}` | 제스처 스와이프 / 재생바 드래그 / 전체 중 선택 |
| `--case <substring>` | 케이스 이름 부분 일치 필터 (예: `4K-H264`, `bwd`) |
| `--verify-double-tap` | 4K 6초 GOP 일시정지 연속 더블탭(`+3×` / `-1×`) 정확도 및 `logcat` 오류 0건 추가 검증 |
| `--check-kpi` | `SCRUB_SCORE > 60.0`, `LIVE_SCORE > 58.0`, 케이스별 `distinct < 10`, 더블탭/오류 실패 시 종료 코드 `2` 반환 |
| `--json` / `--output <path>` | 구조화된 JSON 결과 표준출력 또는 파일 저장 |
| `--timeout <sec>` | 개별 ADB 명령 타임아웃(기본 `20초`, `uiautomator dump`는 내부 7초 가드 + 자동 `pkill` 정리 적용) |

- **주의**:
  - `scripts/bench_scrub.py`는 ADB 디바이스 락 파일(`%TEMP%\jj_scrub_adb_bench.lock`)을 사용하므로 기기당 1회씩 순차 실행합니다.
  - 화면이 켜져 있고 잠금 해제된 가로 모드 상태에서 실행합니다.
  - `--skip-build` 없이 실행하면 신규 설치 직후 1회 예열을 자동 수행해 ART 클래스 검증 지연이 첫 케이스를 왜곡하지 않도록 합니다.

### Step 3. 수동 오류 로그 점검 (선택)
- `--verify-double-tap`에 오류 로그 검사가 포함되어 있으며, 수동으로 전체 로그를 확인할 때는 아래 명령을 사용합니다:
  ```powershell
  & .\.tools\android-sdk\platform-tools\adb.exe -s R54WC00CQ4Y logcat -d -s JJExoPlayback:W ExoPlayerImplInternal:E AndroidRuntime:E MediaCodec:E
  ```
- **자동화 참고**: `adb shell uiautomator dump`는 활성 `SurfaceView` 위에서 간헐적으로 무한 대기할 수 있으므로, `scripts/bench_scrub.py` 내부에서는 7초 타임아웃과 `pkill -f uiautomator` 정리를 기본 적용합니다.

### Step 4. KPI 이력 기록
- 유의미한 성능 변화(`SCRUB_SCORE ±5%` 이상 또는 신규 시나리오 추가)가 있으면 본 문서 **§1 요약 대시보드**와 **§3.5 추이 표**에 커밋 해시와 실측치를 누적 기록합니다.

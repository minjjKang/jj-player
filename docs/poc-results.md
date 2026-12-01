# Phase 0 PoC 검증 결과 기록 (`docs/poc-results.md`)

> 빌드 타깃: `dev.jj.player` (`0.1.0-poc`) · libVLC AAR: `org.videolan.android:libvlc-all:3.7.8`

---

## 1. 검증 체크리스트 (10항목)

| # | 검증 항목 | 상태 | 결과 / 메모 |
|---|---|---|---|
| 1 | 코덱 매트릭스 재생 (`자동` / `HW+` / `HW` / `SW` 전환) | **부분 완료** (iPlay 80 mini Turbo H.264 720p 확인) | `자동`/`HW+`는 `c2.mtk.avc.decoder` 정상 동작. `HW` (`:no-mediacodec-dr`)는 MTK에서 `AMediaCodec.configure` 실패 후 **SW 자동 폴백** 확인. `SW` 강제 전환 정상. (HEVC/AV1/Hi10P/S25U/TabS9는 미테스트) |
| 2 | SMI(CP949, KRCC+ENCC) libVLC 기본 처리 결과 | **완료 (이슈 확인)** | `KRCC`+`ENCC` 동시 포함 SMI를 libVLC가 단일 트랙(`Track 2 - [Korean]`)으로만 인식하고 **`ENCC`만 출력**(KRCC 누락). → **Phase 3 자체 `SamiParser` 필수 확정** |
| 3 | ASS: 폰트 내장 MKV / 폰트 없는 한글 ASS → 한글 깨짐 여부 | **부분 완료** (폰트 미지정 ASS 확인) | 미존재 폰트(`UnknownKoreanFont`) 지정 한글 ASS + `\pos`·색상 태그 정상 렌더링(두부/깨짐 없음). 첫 실행 시 fontconfig 캐시 생성에 약 17초 소요, 이후 웜 실행 즉시 재생. (폰트 내장 MKV 미테스트) |
| 4 | `setTime(fast=true)` 연속 호출 반응 속도 (1080p MP4·MKV, 4K HEVC) | **부분 완료** (720p MP4 확인) | 720p H.264 MP4 슬라이더 드래그 시 `setTime(ms, true)` 호출 지연 **`0ms`** 측정. (1080p/4K 고비트레이트는 미테스트) |
| 5 | `content://` URI 재생 (Google Files, Solid/MiXplorer, 메신저 공유) | 대기 (실기기 수동 확인 필요) | |
| 6 | `smb://` 직접 재생 + `Dialog.Callbacks` 로그인 다이얼로그 | 대기 (실기기 수동 확인 필요) | |
| 7 | HDR10 영상 출력 (SurfaceView + HW+) | 대기 (S25 Ultra / Tab S9 필요) | |
| 8 | 핀치/View 줌 (`1.0x ↔ 1.5x`) 시 자막 표시 영향 | **완료** | `VLCVideoLayout`에 `graphicsLayer(1.5x)` 적용 시 영상과 자막이 함께 정상 확대됨(분리·소실 없음) |
| 9 | libVLC AAR 실제 Java API 시그니처 확인 (`javap`) | **완료** | `setTime(long, boolean)` 지원 확인 / **`nextFrame()` 미존재** (아래 §3 상세) |
| 10 | 주력 3개 기기 `DeviceCodecInspector` 실측 덤프 | **부분 완료** (iPlay 80 mini Turbo 완료) | iPlay 80 mini Turbo는 MediaTek 칩셋이며 **AV1 HW 미지원(`HW=0`)** 실측 확인 (아래 §2 상세) |

---

## 2. 주력 3개 기기 실측 기록

| 기기 | Android SDK | AV1 HW (`video/av01`) | HEVC 10bit/HDR10 | 비고 (`DeviceCodecInspector` 리포트 요약) |
|---|---|---|---|---|
| **Galaxy S25 Ultra** | *(미연결)* | | | |
| **Galaxy Tab S9** | *(미연결)* | | | |
| **ALLDOCUBE iPlay 80 mini Turbo** | **16 (SDK 36)** | **미지원 (`HW=0`)** — SW만 2종 (`c2.android.av1-dav1d.decoder` 1920x1088, `c2.android.av1.decoder` 1920x1920) | **지원** (`c2.mtk.hevc.decoder`, max 4096x2176, 10bit/HDR) | MediaTek (`c2.mtk.*` / `OMX.MTK.*`): H.264·HEVC·VP9 각 HW=4(max 4096x2176). MPEG-2·AC3·EAC3 HW=0. PoC 중 발견된 오디오 코덱 10bit/HDR 오표기 버그는 `DeviceCodecInspector.kt`에서 MIME별 프로필 매칭으로 수정 완료. |

### iPlay 80 mini Turbo PoC에서 얻은 설계 시사점
1. **AV1 재생 정책**: iPlay 80 mini Turbo의 MediaCodec 목록은 AV1 HW 미지원(`HW=0`)을 보고했다. 1080p30 AV1 재생에서는 상세 로그로 `dav1d` 선택을 별도 확인했다. 기기 코덱 목록은 지원 현황 화면에서 계속 사용한다.
2. **MTK `HW` (`:no-mediacodec-dr`) 동작**: Direct Rendering을 끄면 `c2.mtk.avc.decoder`의 `AMediaCodec.configure`가 실패하고 libVLC가 자동으로 SW 폴백한다. 실제 UI 배지에도 `SW로 전환됨`을 실시간 반영해야 혼동이 없다 (Phase 1 반영).
3. **같은 폴더 자막 자동 감지와 외부 자막 충돌**: 동일 폴더에 `영상명.smi`가 있으면 libVLC 기본 자동 감지가 먼저 트랙을 잡아 intent로 넘긴 다른 자막보다 우선 선택될 수 있다. Phase 1/3에서 `--no-sub-autodetect-file` 또는 `:sub-language=none`을 적용하고 앱의 `SubtitleResolver`가 자막 선택을 일원화한다.
4. **첫 실행 fontconfig 캐시 지연**: 앱 설치 후 최초 재생 시 시스템 폰트 스캔으로 약 17초 지연이 관찰되었다(이후 웜 실행은 즉시 재생). 앱 첫 진입 시 백그라운드 사전 초기화 또는 안내 문구를 검토한다.

---

## 3. libVLC AAR 실제 API 검증 (`libvlc-all:3.7.8`)

`javap -cp classes.jar -public org.videolan.libvlc.MediaPlayer` 실행 결과:

- `setTime(long, boolean)` — **존재** (`fast=true` 키프레임 탐색 가능)
- `setPosition(float, boolean)` — **존재**
- `nextFrame()` — **미존재** (libvlc-all `3.7.8` Java 바인딩에 노출되지 않음 → `+1프레임`은 일시정지 후 `frameRateDen / frameRateNum` 기반 ms 단위 `setTime(t, false)` 근사 이동으로 대체, 또는 libVLC 4.0 / JNI 확장 시 검토)
- 트랙 API: `getVideoTracks()`, `getAudioTracks()`, `getSpuTracks()`, `setVideoTrack(int)`, `setAudioTrack(int)`, `setSpuTrack(int)`, `getCurrentVideoTrack()` — 모두 **존재**
- 자막/오디오 지연: `setSpuDelay(long)`, `setAudioDelay(long)` (마이크로초 단위) — **존재**
- 외부 자막: `addSlave(int, android.net.Uri, boolean)`, `addSlave(int, java.lang.String, boolean)` — **존재**
- 볼륨/배속/화면비: `setVolume(int)`, `setRate(float)`, `setAspectRatio(String)`, `setScale(float)`, `setVideoScale(MediaPlayer.ScaleType)` — **존재**
- 뷰 연결: `attachViews(VLCVideoLayout, DisplayManager, boolean, boolean)`, `detachViews()` — **존재**

---

## 4. Phase 6 릴리스 빌드 및 실기기 검증 (`v1.0.0`, `versionCode = 7`)

- 검증 기기: `ALLDOCUBE iPlay 80 mini Turbo` (Android 16 / SDK 36, `arm64-v8a`)
- 빌드 구성: `isMinifyEnabled = true`, `isShrinkResources = true`, `app/proguard-rules.pro` 적용, `abiFilters = ["arm64-v8a"]`
- 단위 테스트: **14개 테스트 스위트 38건 통과** (`0 failures`, `0 skipped`, `0 errors`)
- APK 크기: `app-debug.apk` `138,182,890 B` (~131.8 MiB) → `app-release.apk` **`57,325,306 B`** (~54.7 MiB)
- R8 릴리스 실기기 동작 확인:
  - 기존 데이터·설정 유지 업데이트 (`adb install -r`): 최근 재생 기록(Room) 및 설정(DataStore/kotlinx.serialization) 정상 로드 확인
  - 콜드 스타트 (`LauncherActivity`): `TotalTime = 241ms`, `WaitTime = 242ms`
  - 재생 메모리 (`PlayerActivity` / `sample.mp4` 3초 재생 시): `TOTAL PSS = 215,374 KB` (~210 MB, `Native Heap = 35,248 KB`, `Dalvik Heap = 14,300 KB`)
  - Home 이동 후 복귀(`onStop` → `onStart`) 시 영상 서피스 정상 복구 및 `AndroidRuntime:E` / `System.err:W` **0건** 확인

## 5. AV1 재생 진단 (iPlay 80 mini Turbo)

- 재생 화면의 **정보**에서 요청 모드, LibVLC 로그가 보고한 활성 디코더·영상 출력, 코덱·해상도·트랙 FPS, dav1d의 출력 비트 심도를 확인한다. 확인 가능한 데이터가 없으면 해당 필드를 확인 불가로 표시한다.
- VLC 카운터에는 디코딩, 출력, 손실이 포함된다. 디코딩 카운터는 3.7.8 실측에서 고유 영상 프레임 수와 다르게 증가했다. 출력 FPS는 `displayedPictures` 구간 증가량을 실경과 시간으로 나눈다. 손실률의 분모는 표시와 손실의 합이다. 앱 프로세스 CPU는 코어 하나를 100%로 표시하며 Thermal Status는 Android가 보고하는 열 상태 코드다.
- 구간 경고는 3회 연속 관측을 요구한다. 5% 이상의 VLC 프레임 손실 또는 원본 FPS와 배속 기준의 80% 미만인 출력을 각각 표시한다. 탐색, 버퍼링, 배속·트랙 변경, 일시정지 이후에는 구간 판정을 다시 시작한다. 가변 프레임 레이트 영상에서 공개된 트랙 FPS는 비교 기준이다.
- 앱의 **상세 로그**를 켜면 `adb logcat -s PlaybackDiagnostics:I`로 측정 기록을 읽을 수 있다. `--stats` 기본 통계가 제공되지 않거나 모듈 로그를 다른 로거로 보내는 구성에서는 항목별 측정값이 비어 있을 수 있다.
- [Big Buck Bunny 1080p30 AV1 8비트 샘플](https://test-videos.co.uk/bigbuckbunny/mp4-av1)에서 자동 8스레드·GLES2, 수동 4스레드·GLES2, 자동 8스레드·Android Display를 각각 확인했다. 세 단기 실행에서 관측된 VLC 손실 카운터는 0이었다. Android Display에서는 `I420 → RV16` 변환이 추가됐다. H.264 720p에서는 `mediacodec`과 `android_display`가 확인됐다.
- 위 10초 샘플을 재인코딩 없이 이어 붙인 620초 파일을 자동 8스레드·GLES2로 연속 재생했다. 마지막 표본인 재생 위치 619.410초에서 출력 카운터 18,582, 손실 0을 기록했다. Thermal Status는 617개 표본에서 모두 0이었다.

| 연속 재생 구간 | VLC 출력 FPS | 평균 앱 CPU |
| --- | ---: | ---: |
| 10–60초 | 30.18 | 142.6% |
| 550–610초 | 30.08 | 166.7% |

같은 620초 파일을 로컬에서 재생한 구버전과 진단 빌드를 Android SurfaceFlinger 표시 타임스탬프와 앱 프로세스 CPU 틱으로 비교했다. 각 빌드에서 재생 초기 3초 이후 약 22초를 한 번 측정했고, 상세 로그는 껐다. 두 실행의 시작과 종료 Thermal Status는 0이었다.

| 빌드 | Surface 출력 FPS | 앱 CPU |
| --- | ---: | ---: |
| JJ Player `46d0cc4` | 30.00 | 106.7% |
| JJ Player 진단 빌드 | 29.99 | 107.0% |

[공식 VLC 3.7.1](https://download.videolan.org/pub/videolan/vlc-android/3.7.1/)과는 같은 파일을 Range 요청을 지원하는 로컬 HTTP 서버에서 재생해 비교했다. SurfaceFlinger의 실제 표시 시각과 앱 프로세스 CPU로 동일하게 집계했다. 공식 VLC의 재생 팁 화면이 닫힌 상태에서 약 22초를 측정했다. 두 앱 모두 Thermal Status는 시작과 종료 시 0이었다.

| 앱 | HTTP Surface 출력 FPS | 앱 CPU |
| --- | ---: | ---: |
| JJ Player 진단 빌드 | 30.00 | 108.3% |
| 공식 VLC 3.7.1 | 30.01 | 103.0% |

위 비교에서 VLC 내부 손실 카운터를 확보한 대상은 진단 빌드다. 공식 VLC의 활성 디코더는 이 실행에서 확인되지 않았다.

### 단기 AV1 샘플 검증

자동 8스레드와 GLES2로 각 샘플을 한 번 재생했다. 구간 FPS와 CPU는 초기 준비 구간을 제외한 표본의 평균이고, 손실은 마지막 표본까지의 VLC 카운터다. 1080p60은 합성 패턴이고, 나머지는 같은 Big Buck Bunny 장면을 변환한 샘플이다.

| 샘플 | VLC 출력 FPS | 앱 CPU | VLC 손실 |
| --- | ---: | ---: | ---: |
| 720p30 8비트 | 28.58 | 125.1% | 0 |
| 1080p24 8비트 | 24.66 | 169.4% | 2 |
| 1080p24 10비트 | 16.00 | 177.3% | 77 |
| 1080p24 10비트, Film Grain 포함 | 23.83 | 253.4% | 15 |
| 1080p60 8비트 | 60.10 | 153.1% | 0 |

10비트 두 샘플에서 dav1d는 `I0AL`을 출력했고 GLES2 표시 전 `I420` 변환이 필요했다. 이 단기 실행에는 시작 시점과 집계 길이에 차이가 있어 디코딩 설정이나 Film Grain의 효과를 확정하려면 반복 측정이 필요하다. 전체 재생 설정의 기본값은 자동이다.

Film Grain이 없는 1080p24 10비트 샘플은 순서를 바꿔 각 설정을 두 번씩 다시 재생했다. 여섯 실행에서 관측된 손실은 모두 0이었다. 평균 앱 CPU 범위는 자동 8스레드·GLES2 127.3–182.1%, 수동 4스레드·GLES2 123.2–124.9%, 자동 8스레드·Android Display 142.8–143.0%였다. Android Display는 `I0AL → RV16` 변환을 사용했다.

재생 정보 화면에서 상세 로그를 끈 상태로 `dav1d`, `gles2`, 1920×1080, 8비트, 활성 외부 UTF-8 자막을 확인했다. 화면에서도 한글 자막이 렌더링됐다. 탐색 제스처로 약 34.7초에서 99.9초로 이동했고, 닫았다 다시 연 뒤 103.4초에서 재생을 확인했다. 로컬 HTTP로 연 AV1 샘플에서도 실제 출력이 있었다.

## 6. AV1 재생 시작 및 재생바 탐색

- 썸네일 디코더는 실제 드래그 중에 열고 백그라운드에서 해제한다. 한 번 탭해 시간만 이동할 때 썸네일을 추출하지 않는다.
- 로컬 AV1의 일반 재생바 이동은 LibVLC의 키프레임 탐색을 사용한다. 파일의 키프레임 간격에 따라 도착 위치가 달라진다. 재생바를 위로 끌어 세밀 모드에서 놓으면 정밀 탐색을 사용한다. AV1 미리보기는 키프레임을 사용한다.
- iPlay의 AAC 오디오가 포함된 1080p24 10비트 AV1 샘플에서 일반 재생바를 동일하게 1초간 가로로 드래그했다. 실행 3회씩 비교한 조작 전후 SurfaceFlinger 영상 표시의 최대 간격은 기존 0.38–3.96초, 변경 후 0.06–0.13초였다.
- 앱을 열어 영상이 5회 표시될 때까지 잰 시간은 처음부터 시작할 때 기존 2.14초, 변경 후 2.05초였다. 34초 위치에서 시작하는 두 실행은 기존 3.18–3.21초, 변경 후 3.22–3.58초였다. 이 표본에서는 초기 표시 시간의 개선이 확립되지 않았다.
- 위로 끌어 세밀 모드에서 놓는 동작도 확인했다. 이 실행에서는 39.96초에 도착했고 조작 전후 화면 출력 간격은 최대 2.18초였다. 화면 스와이프로 이동한 위치를 닫았다 다시 열었을 때 이어보기와 HTTP AV1 출력도 확인했다.

## 7. 좌우 스와이프와 이어보기

- 이전 구현에서는 좌우 스와이프의 마지막 요청이 정밀 탐색이었다. 로컬 AV1의 좌우 스와이프를 키프레임 탐색으로 확정하고, 취소할 때는 원래 위치를 정밀하게 복원한다. 재생바 세밀 모드의 정밀 탐색도 유지한다.
- 로컬 영상은 재생을 시작하기 전에 `:start-time`으로 밀리초 단위의 시작 시각을 전달한다. VLC가 입력을 초기화하며 이 시각을 적용하므로 `Playing` 이벤트에서 두 번째 탐색을 보내는 단계를 없앴다. 같은 영상을 반복 재생할 때는 0초에서 입력을 새로 연다.
- iPlay의 동일 1080p24 10비트 AV1/AAC 샘플을 34.350초에서 열고 화면 중앙을 가로로 스와이프하는 동작을 세 번씩 비교했다. 조작 전후 SurfaceFlinger 영상 표시의 최대 간격은 기존 1.41–2.56초, 변경 후 0.08–0.10초였다. 앱을 열어 영상이 5회 표시될 때까지의 시간은 기존 3.27–3.80초, 변경 후 3.19–3.39초로 범위가 겹쳤다.
- 저장한 위치에서 다시 열었을 때 VLC 로그의 초기 시작 시각과 해당 구간의 출력을 확인했다. 74.350초에서 80초 길이의 영상을 열어 반복 재생이 0초로 돌아가는 동작도 확인했다.

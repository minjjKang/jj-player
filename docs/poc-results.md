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
1. **AV1 재생 정책**: 실측으로 AV1 HW가 없음(`HW=0`)이 확인되었으므로, iPlay 80 mini Turbo에서 AV1 재생 시 자동으로 `dav1d` SW 경로가 사용됨을 전제로 Phase 1 `DeviceCodecInspector` 보조 분기에 반영한다.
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

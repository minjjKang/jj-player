# JJ Player 개발 계획서

> 개인용 Android 영상 플레이어 · 엔진: libVLC · 작성일 2026-11-30
> 원칙: **"영상 재생"이라는 본질에 집중** — 파일 탐색기·미디어 라이브러리 없이, 파일 연결(Intent)로 들어온 영상을 최고의 경험으로 재생한다.

---

## 0. 한눈에 보기

| 항목 | 결정 |
|---|---|
| 엔진 | VLC 앱을 **포크하지 않고**, libVLC AAR(`org.videolan.android:libvlc-all`, 3.x 안정판) 위에 새 앱을 작성. VLC 앱 소스는 "참고 구현"으로만 사용 |
| 언어/UI | Kotlin + Jetpack Compose (영상 표면만 `VLCVideoLayout`을 `AndroidView`로 삽입) |
| 진입 경로 | 파일 연결(ACTION_VIEW / SEND) 중심. 앱 아이콘 실행 시 "최근 재생 · URL 열기 · 설정"만 있는 최소 화면 (파일 탐색기 없음) |
| 차별점 | ① 연속 정밀도 조절 + 실시간 키프레임 미리보기가 있는 탐색 제스처 ② 한국어 자막(SMI·CP949) 전처리 파이프라인 ③ 다른 앱과의 Intent 연동(MX/VLC 호환) |
| 예상 기간 | 1인 기준 약 11~12주 (Phase 0~6) |

---

## 1. 목표 / 비목표

**목표**
- 로컬(content/file) 및 네트워크(HTTP/HLS/RTSP/SMB 등) 영상 재생
- H.264 / HEVC / AV1 / VP9 / MPEG-2 등 비디오, AAC / AC3 / E-AC3 / DTS / TrueHD / FLAC / Opus 등 오디오 지원 (HW 우선, SW 폴백)
- SMI · SRT · ASS/SSA · VTT · PGS · VobSub 자막 지원 (ASS는 libass로 효과까지 렌더링)
- MX Player 수준의 재생 중 제스처 (탐색·밝기·볼륨 + 정밀 탐색)
- 충실한 설정 페이지 (디코더 · 제스처 · 자막 · 재생 · 고급)

**비목표 (만들지 않음)**
- 자체 파일 탐색기, 미디어 스캔/라이브러리, 폴더 뷰
- 음악 플레이어 UI, 온라인 자막 검색, 온라인 콘텐츠, 다운로더, 프라이빗 폴더
- Android TV UI, 캐스팅(후순위 선택 기능으로만 보류), 광고/계정

---

## 2. VLC 오픈소스 분석

### 2.1 저장소 구성

| 저장소 | 내용 | 우리에게 의미 |
|---|---|---|
| `videolan/vlc` | C 코어. 디먹서·디코더(libavcodec, dav1d, MediaCodec)·자막(libass, freetype)·네트워크 모듈 | 직접 수정하지 않음. 필요 시에만 커스텀 빌드 |
| `videolan/libvlcjni` (code.videolan.org) | JNI 바인딩 + Java API (`LibVLC`, `Media`, `MediaPlayer`, `VLCVideoLayout`, `Dialog`), Maven Central에 AAR 배포 | **우리가 의존하는 대상** |
| `videolan/vlc-android` | VLC for Android 앱 | 기능 구현 참고서 |

`vlc-android` master 구조 (직접 확인):
- `application/vlc-android` — UI 본체 (플레이어, 브라우저, 다이얼로그, 서비스)
- `application/resources` — `VLCOptions.kt` 등 공용 리소스·옵션
- `application/app`, `television`, `mediadb`, `moviepedia`, `remote-access-client/server`, `donations`, `tools`, `live-plot-graph`
- `medialibrary` (vlc3 / vlc4 분기) — 미디어 스캔 DB (우리에겐 불필요)
- `buildsystem/compile.sh` — libvlcjni를 브랜치 `libvlcjni-3.x`(기본) 또는 `master`(`FORCE_VLC_4=1`)에서 **해시 고정**으로 가져와 네이티브 빌드

→ 결론: VLC 앱 코드의 대부분(미디어 라이브러리, 브라우저, TV, 원격 접속, 후원, 오디오 플레이어)은 우리 비목표 영역이다.

### 2.2 포크 vs AAR 의존

| 기준 | vlc-android 포크 | libVLC AAR + 신규 앱 (**채택**) |
|---|---|---|
| 초기 속도 | 바로 동작하는 앱 | PoC까지 1주 |
| 불필요 코드 | 막대함 (제거 작업이 신규 작성보다 큼) | 없음 |
| 빌드 환경 | Linux/WSL + NDK + 수 GB contrib 빌드 | Gradle 의존성 한 줄 |
| 업스트림 추적 | 머지 충돌 지속 | AAR 버전 업만 |
| 커스터마이즈 자유도 | VLC 구조에 종속 | 완전 자유 |

커스텀 libVLC 빌드는 Phase 0 PoC에서 꼭 필요하다고 확인될 때만 진행 (예: libass 한글 폰트 폴백 패치).

### 2.3 참고할 핵심 파일 (vlc-android master)

| 파일 | 배울 점 |
|---|---|
| `application/vlc-android/src/org/videolan/vlc/gui/video/VideoTouchDelegate.kt` | 제스처 판정·탐색·밝기·볼륨·더블탭·길게 누르기 배속 (§2.4) |
| `.../gui/video/VideoPlayerActivity.kt` | Intent 처리, 표면 연결, 몰입 모드, PiP, 트랙 선택 흐름 |
| `.../gui/video/VideoPlayerOverlayDelegate.kt` | 컨트롤 오버레이 표시/숨김, HUD 정보 표시 |
| `.../gui/video/VideoPlayerResizeDelegate.kt` | 화면비·줌 모드 |
| `.../gui/video/VideoPlayerOrientationDelegate.kt` | 화면 방향 정책 |
| `.../gui/helpers/PlayerOptionsDelegate.kt` | 재생 옵션 메뉴 구성 (속도·수면 타이머·A-B 반복 등) |
| `.../gui/dialogs/PlaybackSpeedDialog.kt`, `SleepTimerDialog.kt`, `JumpToTimeDialog.kt` | 보조 다이얼로그 |
| `application/vlc-android/src/org/videolan/vlc/PlaybackService.kt` | 포그라운드 서비스, MediaSession, 백그라운드 재생 |
| `.../media/PlayerController.kt` | libVLC `MediaPlayer` 래핑 (`setTime(time, fast)`, `addSlave`, `setSpuDelay`, `setVolume` 등) |
| `.../media/PlaylistManager.kt` | 재생 목록·이어보기 저장 |
| `application/vlc-android/src/org/videolan/vlc/StartActivity.kt` | 외부 Intent 진입 분기 |
| `application/resources/src/main/java/org/videolan/resources/VLCOptions.kt` | LibVLC 초기화 옵션 생성 (§2.5) |
| `application/vlc-android/res/xml/preferences_video.xml`, `preferences_subtitles.xml`, `preferences_audio.xml`, `preferences_adv.xml`, `preferences_video_controls.xml` | 설정 항목 구성 참고 |

### 2.4 VLC 제스처 구현 분석 (`VideoTouchDelegate.kt`, 약 720줄)

**구조**
- 기능별 비트 플래그: `VOLUME`, `BRIGHTNESS`, `DOUBLE_TAP_SEEK`, `PLAY`, `SWIPE_SEEK`, `SCREENSHOT`(세 손가락), `SCALE`(핀치), `FASTPLAY`(길게 눌러 배속) — 설정으로 개별 on/off
- 방향 판정: `coef = |dy/dx|`가 2보다 크면 수직 제스처. 수직은 화면 높이의 5% 이상 움직여야 활성화
- 영역: 화면 너비 기준 **좌 3/7 = 밝기, 우 3/7 = 볼륨, 가운데 1/7 = 무반응**
- 가장자리 안전 마진(`gestureSafetyMargin`) 안에서 시작한 터치는 무시
- 더블탭: 좌 1/4 → 뒤로, 우 1/4 → 앞으로 (설정 초 단위), 그 외 → 재생/일시정지
- 길게 누르기(250ms): 누르는 동안 `fastplaySpeed`로 배속

**탐색 알고리즘**
```
gesturesize(cm) = dx / xdpi * 2.54
deltaY          = max(1, (|y0 - y| / xdpi + 0.5) * 2)       // 시작점으로부터 수직 거리(inch)
jump(ms)        = sign * (600000 * (gesturesize/8)^4 + 3000) / deltaY
```
- 8cm 스와이프 = 최대 10분, 4차 곡선
- **VLC도 이미 "수직으로 벌어질수록 정밀해지는" 탐색을 구현**하고 있다 (HUD에 `x0.5` 등으로 표시)

**한계 → 우리 설계에서 개선할 점**
1. 실제 seek은 **손을 뗄 때 한 번만** 실행 → 탐색 중 영상 미리보기 없음 (시간 텍스트만 표시)
2. 목표 시간을 "총 수평 이동량 ÷ 수직 계수"로 매번 다시 계산 → 손가락을 위아래로 움직이는 순간 목표 시간이 **불연속적으로 튐**
3. 1cm 미만 이동은 무시하고 최소 점프가 3초 → 미세 조정 불가
4. 4차 곡선이라 중간 구간이 예측하기 어려움

→ §5.4의 "재기준(re-anchor) 방식 증분 탐색 + 실시간 fast seek 미리보기"로 해결한다.

### 2.5 `VLCOptions.kt` 분석 (LibVLC 초기화 옵션)

가져다 쓸 옵션:
- **HW 가속 4단계** (Media 단위 적용)
  - 자동(-1): 기본값
  - 끔(0): `media.setHWDecoderEnabled(false, false)`
  - 디코딩만(1): `setHWDecoderEnabled(true, true)` + `:no-mediacodec-dr` (direct rendering 끔)
  - 전체(2): `setHWDecoderEnabled(true, true)`
- 성능: `--avcodec-skiploopfilter <0~4>`(디블로킹 생략), `--avcodec-skip-frame`, `--avcodec-skip-idct`
- 자막: `--subsdec-encoding <인코딩>`, `--freetype-rel-fontsize`(VLC 4에서는 `--sub-text-scale`), `--freetype-bold`, `--freetype-color/opacity`, `--freetype-background-color/opacity`, `--freetype-shadow-color/opacity`, `--freetype-outline-thickness/color/opacity`
- 오디오: `--audio-time-stretch`(배속 시 음정 유지), `--audio-resampler soxr`
- 네트워크: `--network-caching=<ms>`
- 출력: `--vout=gles2,none` 또는 `--vout=android_display,none`
- 자격 증명: `--keystore file_crypt,none` + `--keystore-file`
- 로그: `-vv`(상세) / `-v`
- Media 옵션: `:start-paused`, `:sub-language=none`(자막 자동 선택 끔), `:no-video`

**시사점**: 자막 스타일·인코딩·디블로킹 등 상당수가 **LibVLC 인스턴스 생성 옵션**이다. 설정이 바뀌면 LibVLC를 다시 만들어야 하므로 "다음 재생부터 적용"(재생 중이면 위치 저장 후 재시작)으로 처리한다.

### 2.6 기능 ↔ libVLC Java API 매핑

| 기능 | API | 비고 |
|---|---|---|
| 재생 | `LibVLC(context, options)`, `Media(libVLC, uri / fd)`, `MediaPlayer.setMedia / play / pause / stop` | content URI는 `ContentResolver.openFileDescriptor` → fd로도 열 수 있음 |
| 화면 | `VLCVideoLayout` + `MediaPlayer.attachViews(layout, null, true /*자막*/, false /*TextureView 안 씀*/)` | SurfaceView 사용 (HDR·direct rendering·PiP에 유리) |
| 화면비/줌 | `setAspectRatio(String?)`, `setScale(Float)` (VLC 앱은 `setVideoScale`로 모드 처리) | |
| 탐색 | `setTime(ms, fast)` (VLC 앱 `PlayerController.setTime(time, fast)`에서 사용 확인), `setPosition` | fast=true는 키프레임 탐색 |
| 프레임 이동 | `nextFrame()` | PoC에서 확인 |
| 속도 | `setRate(Float)` | + `--audio-time-stretch` |
| 트랙 | 3.x: `getAudioTracks / getSpuTracks / getVideoTracks`, `setAudioTrack / setSpuTrack` | 4.x에서는 트랙 API가 바뀜 → 엔진 계층에서 격리 |
| 외부 자막 | `addSlave(IMedia.Slave.Type.Subtitle, uri, select)` | |
| 싱크 | `setSpuDelay(us)`, `setAudioDelay(us)` | **단위가 마이크로초**임에 주의 |
| 볼륨 부스트 | `setVolume(0..200)` | 100 초과 시 증폭 |
| 이벤트 | `MediaPlayer.EventListener` (Opening, Buffering, Playing, Paused, EndReached, EncounteredError, TimeChanged, LengthChanged, ESAdded, Vout) | |
| 인증/질문 | `Dialog.setCallbacks(libVLC, callbacks)` | SMB 로그인, 인증서 경고 등 |
| HTTP 헤더 | 미디어 옵션 `:http-user-agent=…`, `:http-referrer=…` | libVLC 3는 그 외 임의 헤더 미지원 |
| 밝기 | (Android) `WindowManager.LayoutParams.screenBrightness` | 권한 불필요 |
| 시스템 볼륨 | (Android) `AudioManager.setStreamVolume(STREAM_MUSIC, …)` | |

> [!NOTE]
> libvlcjni 원본 저장소(code.videolan.org)는 직접 조회가 막혀 있어, 위 API 중 `nextFrame`, 3.x에서의 `setTime(ms, fast)` 시그니처 등은 Phase 0에서 AAR을 열어 최종 확인한다.

### 2.7 라이선스
- libVLC: LGPL 2.1+ (AAR에 포함된 일부 모듈은 GPL일 수 있음)
- vlc-android 앱 코드: GPLv2+ → 코드를 복사·변형하면 우리 앱도 GPLv2+가 된다
- 개인용·비배포라면 문제 없음. GitHub 공개 시 GPLv2+(또는 GPLv3)로 공개한다고 가정하고 VLC 코드를 자유롭게 참고한다.

---

## 3. MX Player 기능 분석 및 채택표

범례: **필수**(MVP) / **권장**(1차 완성판) / **선택**(여유 시) / **제외**

### 3.1 재생·디코더
| MX 기능 | 채택 | 우리 구현 |
|---|---|---|
| HW / HW+ / SW 디코더, 재생 중 즉시 전환 버튼 | 필수 | VLC: 전체(≈HW+, VLC 자체 디먹서·오디오 + MediaCodec) / 디코딩만 / 끔(≈SW) / 자동. 상단 바 빠른 전환 + 파일별 기억 |
| 멀티코어 SW 디코딩 | 기본 제공 | libavcodec 스레드, dav1d(AV1) |
| 재생 속도 0.25~4x (음정 유지) | 필수 | `setRate` + time-stretch |
| 이어보기 (마지막 위치, 시작 시 묻기) | 필수 | Room DB |
| 파일별 트랙·싱크·화면비 기억 | 권장 | 같은 DB |
| 폴더 내 다음 파일 자동 재생 | 권장 | §4-3 |
| A-B 반복, 반복 모드 | 선택 | |
| 수면 타이머 | 선택 | |
| 오디오 트랙 선택 / 오디오 지연 | 필수 | |
| 볼륨 부스트(최대 200%) | 권장 | `setVolume` |
| 이퀄라이저 | 선택 | `MediaPlayer.Equalizer` |
| 오디오 패스스루(SPDIF/HDMI) | 선택 | |

### 3.2 화면
| MX 기능 | 채택 | 비고 |
|---|---|---|
| 화면비/크롭/줌 모드 (맞춤·채우기·늘리기·원본·16:9·4:3) | 필수 | |
| 핀치 줌 & 팬 | 권장 | |
| 화면 방향 (영상 비율 자동 / 센서 / 가로·세로 고정) + 잠금 버튼 | 필수 | |
| 화면(터치) 잠금 = 키즈 락 | 권장 | |
| PiP | 권장 | |
| 백그라운드 재생 (오디오만) | 권장 | |
| 노치 영역 사용, 몰입 모드 | 필수 | |
| 스크린샷 | 선택 | `PixelCopy` (SurfaceView) |
| 프레임 단위 이동 | 선택 | 정밀 탐색 보완 |
| 컨트롤 버튼 배치 커스터마이즈 | 선택 | |

### 3.3 제스처
| MX 기능 | 채택 |
|---|---|
| 좌우 스와이프 탐색, 좌측 상하 밝기, 우측 상하 볼륨 | 필수 |
| 더블탭: 좌/우 탐색, 가운데 재생/일시정지 | 필수 |
| 핀치 줌 | 권장 |
| 길게 눌러 일시 배속 (2x) | 권장 |
| 두 손가락 상하로 재생 속도 | 선택 |
| 자막 제스처 (자막 위 좌우 = 이전/다음 대사, 상하 = 위치, 핀치 = 크기) | 선택 |

### 3.4 자막
| MX 기능 | 채택 | 비고 |
|---|---|---|
| SRT·SMI·ASS·SSA·SUB·VTT·PGS·VobSub | 필수 | libVLC 기본 + SMI 전처리 |
| 인코딩 선택 / 자동 감지 | 필수 | §5.3 |
| 글꼴·크기·색·외곽선·그림자·배경·위치 | 필수 | freetype 옵션 (ASS는 원본 스타일 유지) |
| 싱크 조절 | 필수 | ±50ms / ±500ms 단계 |
| 외부 자막 수동 열기 | 필수 | 시스템 문서 선택기 |
| 두 자막 동시 표시 | 선택 | libVLC 3 미지원 → 4.0 이후 검토 |
| 온라인 자막 검색 (OpenSubtitles) | 제외 | |

### 3.5 네트워크·연동
| MX 기능 | 채택 | 비고 |
|---|---|---|
| URL 스트림 (HTTP/HTTPS/HLS/RTSP/RTMP 등) | 필수 | Intent + "URL 열기" |
| 로컬 네트워크(SMB/DLNA) 탐색 | 제외 | 파일 탐색기 성격. 외부 파일관리자 연동 또는 `smb://` URL 직접 재생으로 대체 |
| 외부 앱 연동 Intent API (자막·위치·제목 전달, 결과 반환) | 권장 | §5.1 |

### 3.6 제외
파일 탐색기·미디어 스캔, 프라이빗 폴더, 온라인/OTT 콘텐츠, 음악 플레이어, 다운로더, 파일 공유, 테마 스토어, 광고. (캐스팅은 후순위 선택)

---

## 4. 요구사항 보완 — 기존 계획에서 빠진 부분

1. **외부 자막 자동 로드 문제 (가장 중요)**
   파일 연결 방식에서는 대부분 `content://` URI만 넘어오므로, 같은 폴더의 `영상.smi`를 **볼 수 없다**. 대응:
   - 개인용 사이드로드 전제로 **"모든 파일 접근"(MANAGE_EXTERNAL_STORAGE)** 권한을 첫 실행 시 요청
   - URI → 실제 경로 변환 (MediaStore `DATA`, `DocumentsContract` 경로 파싱) 후 같은 폴더의 자막 탐색
   - 변환 실패 시: Intent extras로 받은 자막(MX `subs`, VLC `subtitles_location`) → 수동 선택 순으로 폴백
2. **이어보기 & 파일별 상태 기억** — 위치·오디오/자막 트랙·외부 자막·싱크·속도·화면비·디코더 모드
3. **같은 폴더 다음 파일 연속 재생** — 드라마 정주행 필수 기능. 1번의 경로 해석 재사용, 자연 정렬(`ep2 < ep10`)
4. **자막 인코딩 자동 감지** — 한국 SMI/SRT는 BOM 없는 CP949가 흔함. VLC 자동 감지는 로케일 의존이라 불안정
5. **한글 폰트** — 폰트가 지정되지 않았거나 없는 ASS에서 한글이 □(두부)로 나올 위험 → 한글 폰트 번들 + 사용자 폰트(ttf) 가져오기
6. **다른 앱과의 Intent 규약** — Jellyfin·Plex·파일관리자·브라우저가 "외부 플레이어"로 넘길 때 MX/VLC 호환 extras 지원, 종료 시 재생 위치 반환
7. **네트워크 진입점과 인증** — 파일 탐색기가 없으므로 진입은 ① 외부 앱 Intent ② "URL 열기" ③ 최근 재생. SMB 로그인·인증서 경고를 위해 libVLC `Dialog` 콜백 구현
8. **시스템 제스처 충돌** — 가장자리 뒤로가기, 상단 상태바, 하단 내비게이션 제스처와 겹치지 않도록 데드존 설정
9. **오디오 포커스·이어폰 분리·블루투스** — 전화/알림 시 일시정지, 이어폰 분리(`AUDIO_BECOMING_NOISY`) 시 일시정지, 블루투스 지연 보정용 오디오 지연
10. **백그라운드/PiP/MediaSession** — 알림 컨트롤, 블루투스 버튼(재생/일시정지/다음)
11. **화면 방향·노치·몰입 모드** — 영상 비율에 따른 자동 방향, 노치 영역 사용 옵션
12. **디코더 실패 대응** — HW 실패 시 SW 자동 폴백 + "SW로 전환됨" 안내, 해당 파일에 기억
13. **화면 잠금** — 주머니/아이 오조작 방지
14. **로그/진단** — libVLC 상세 로그를 파일로 저장·공유 (코덱 문제 분석용)
15. **설정 백업/복원** — JSON 내보내기/가져오기
16. **APK 크기** — libVLC는 ABI당 약 30MB대 → `arm64-v8a`만 빌드
17. **런처 최소 화면** — 아이콘을 눌렀을 때 빈 화면이 되지 않도록 "최근 재생 / URL 열기 / 파일 열기(시스템 선택기) / 설정"만 제공 (자체 탐색기 아님)

---

## 5. 상세 기능 명세

### 5.1 파일 연결 (Intent)

**Manifest 개요**
```xml
<activity
    android:name=".player.ui.PlayerActivity"
    android:exported="true"
    android:launchMode="singleTask"
    android:supportsPictureInPicture="true"
    android:resizeableActivity="true"
    android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|uiMode|density">

    <!-- 로컬 / 콘텐츠 URI -->
    <intent-filter>
        <action android:name="android.intent.action.VIEW" />
        <category android:name="android.intent.category.DEFAULT" />
        <category android:name="android.intent.category.BROWSABLE" />
        <data android:scheme="content" />
        <data android:scheme="file" />
        <data android:mimeType="video/*" />
        <data android:mimeType="application/x-mpegURL" />
        <data android:mimeType="application/vnd.apple.mpegurl" />
        <data android:mimeType="application/dash+xml" />
    </intent-filter>

    <!-- 네트워크 스트림 -->
    <intent-filter>
        <action android:name="android.intent.action.VIEW" />
        <category android:name="android.intent.category.DEFAULT" />
        <category android:name="android.intent.category.BROWSABLE" />
        <data android:scheme="http" />
        <data android:scheme="https" />
        <data android:scheme="rtsp" />
        <data android:scheme="rtmp" />
        <data android:scheme="mms" />
        <data android:scheme="smb" />
        <data android:scheme="ftp" />
        <data android:scheme="sftp" />
        <data android:mimeType="video/*" />
        <data android:mimeType="application/x-mpegURL" />
        <data android:mimeType="application/vnd.apple.mpegurl" />
    </intent-filter>

    <!-- MIME 없이 넘어오는 경우: 확장자(pathPattern) 필터를 별도로 추가 (mkv, mp4, avi, ts, webm, m2ts ...) -->

    <!-- 공유: URL 텍스트 / 영상 파일 -->
    <intent-filter>
        <action android:name="android.intent.action.SEND" />
        <category android:name="android.intent.category.DEFAULT" />
        <data android:mimeType="text/plain" />
        <data android:mimeType="video/*" />
    </intent-filter>
</activity>
```
- `singleTask` + `onNewIntent`: 재생 중 다른 영상이 들어오면 현재 상태 저장 후 새 영상 재생
- 외부 앱에서 열었을 때 종료하면 원래 앱으로 돌아가도록 `finish()` (태스크 분리 고려)

**지원할 Intent extras**
| 출처 | extra | 의미 |
|---|---|---|
| MX 호환 | `position` (int ms) | 시작 위치 |
| | `title` | 표시 제목 |
| | `subs` (Uri[]), `subs.name`, `subs.filename`, `subs.enable` | 외부 자막 목록 / 기본 선택 |
| | `video_list` (Uri[]), `video_list.name` | 재생 목록 |
| | `decode_mode` (1=HW, 2=SW, 4=HW+) | 디코더 강제 |
| | `headers` (String[] 키/값 쌍) | UA·Referer만 반영 (libVLC 3 한계) |
| | `return_result` (bool) | 종료 시 결과 반환: `position`, `duration`, `end_by`(`user` / `playback_completion`) |
| VLC 호환 | `subtitles_location`, `position`(long), `from_start`, `title` | |

### 5.2 코덱·디코더

#### ① MX 스타일 디코더 선택 (자동 / HW+ / HW / SW)
libVLC는 자체 디먹서·오디오 디코더를 사용하므로, VLC의 전체 가속 모드가 사실상 MX Player의 **HW+**에 해당한다.
- **자동 (기본)**: HW+ 우선 시도 → 기기 미지원 또는 실패 시 SW 자동 폴백 (HUD 안내 + 파일별 기억)
- **HW+ (전체 가속)**: `media.setHWDecoderEnabled(true, true)` — MediaCodec Direct Rendering. HDR10 출력 및 최고 배터리 효율
- **HW (디코딩만)**: `media.setHWDecoderEnabled(true, true)` + `:no-mediacodec-dr` — Direct Rendering 비활성화. 일부 기기에서 화면 깨짐·색 이상 회피용
- **SW (소프트웨어)**: `media.setHWDecoderEnabled(false, false)` — CPU 멀티코어 디코딩(libavcodec / dav1d). Hi10P, 구형/특수 코덱, AV1 HW 미지원 기기 대응
- 재생 화면 상단 바에 **현재 디코더 배지(`HW+` / `HW` / `SW`)**를 상시 표시하고, 탭하면 즉시 전환(현재 위치 유지 후 재오픈) + 파일별 기억

#### ② 기기 코덱 지원 조회 (`DeviceCodecInspector`)
Android 표준 `MediaCodecList(MediaCodecList.ALL_CODECS)` API를 사용해 권한 없이 실기기의 실제 하드웨어/소프트웨어 코덱 지원 현황을 조회한다.
- 조회 정보: `MediaCodecInfo.isHardwareAccelerated()` / `isSoftwareOnly()` (API 29+), `VideoCapabilities`(최대 해상도·프레임레이트), `profileLevels`(10-bit / HDR10 프로필 지원 여부)
- 대상 주요 MIME: `video/avc`(H.264), `video/hevc`(H.265), `video/av01`(AV1), `video/x-vnd.on2.vp9`(VP9), `video/mpeg2`, `audio/mp4a-latm`, `audio/ac3`, `audio/eac3`
- 활용:
  1. **설정 > 디코더 > "기기 코덱 지원 현황"** 화면에서 코덱별 HW 지원 여부·최대 해상도·디코더 이름을 표로 확인 및 텍스트 복사/공유
  2. **재생 정보 & 자동 모드 보조**: 기기가 HW 미지원인 코덱(예: AV1 HW 미지원 기기, H.264 Hi10P 등)을 열 때 불필요한 HW 실패 지연을 줄이고, 미디어 정보 팝업에 "기기 HW 미지원 → SW" 사유를 명확히 표시

#### ③ 코덱별 기대치 및 출력
- H.264 8bit, HEVC 8/10bit, VP9: HW+
- H.264 Hi10P: 대부분 HW 불가 → SW
- AV1: HW 지원 기기(S25 Ultra, Tab S9)는 HW+, 미지원 기기(iPlay 80 mini Turbo 등)는 dav1d SW (1080p 무난, 4K는 기기 성능 의존)
- MPEG-2, VC-1, MPEG-4 ASP: SW
- 오디오: 모두 VLC 자체 디코딩 (DTS/TrueHD 포함)
- HDR10: SurfaceView + HW+(direct rendering)에서만 HDR 출력 기대 (TextureView 사용 안 함). Dolby Vision은 미보장
- 고급 옵션: 디블로킹 생략 단계, 프레임 스킵, 비디오 출력 방식, 오디오 출력, 네트워크 캐싱

### 5.3 자막 파이프라인

```mermaid
flowchart TD
    A["영상 열림"] --> B{"자막 소스"}
    B -->|"내장 트랙 (MKV 등)"| E["libVLC가 직접 처리"]
    B -->|"외부: 같은 폴더 / Intent extras / 수동 선택"| C["원본 바이트 읽기"]
    C --> D["인코딩 감지: BOM, UTF-8 엄격 검증, ICU CharsetDetector, 실패 시 설정 기본값(CP949)"]
    D --> F{"형식"}
    F -->|"SMI / SAMI"| G["자체 SAMI 파서, 언어 클래스 선택(KRCC/ENCC), ASS로 변환"]
    F -->|"SRT / ASS / SSA / VTT / SUB"| H["UTF-8로 재인코딩만"]
    F -->|"SUP / IDX+SUB (이미지)"| K["그대로 전달"]
    G --> I["앱 캐시에 UTF-8 파일 저장"]
    H --> I
    I --> J["MediaPlayer.addSlave(Subtitle, uri, select)"]
    K --> J
```

- **같은 폴더 자막 탐색 규칙**: `영상명.{smi,sami,ass,ssa,srt,vtt,sub,idx,sup}`, `영상명.{ko,kor,kr,en,eng}.{ext}`, 하위 `Subs/` 폴더. 우선순위는 설정의 선호 언어 → 형식 우선순위(기본 ass > smi > srt)
- **인코딩 감지**: `android.icu.text.CharsetDetector`(API 24+, 추가 라이브러리 불필요)
- **SMI 파서**: `<SYNC Start=ms>` 단위 큐, `<P Class=…>` 언어 분리, `<br>`, `&nbsp;`, `<font color>`, `<b>`, `<i>` → ASS 태그로 변환. 끝 시간이 없는 큐는 다음 SYNC 시작 시각으로, `&nbsp;`만 있는 SYNC는 지우기 큐로 처리
- Phase 0에서 VLC 기본 SAMI 처리 품질을 먼저 확인하되, 다국어 클래스·색상 처리를 위해 자체 파서는 만드는 것을 기본으로 한다 (작고 결정적인 코드라 단위 테스트가 쉬움)
- **스타일**: SRT/SMI 계열은 freetype 옵션(폰트·크기·색·외곽선·그림자·배경)을 적용. ASS는 원본 스타일 유지가 기본
- **폰트**: 한글 폰트(예: Noto Sans KR 또는 Pretendard) 번들 + 사용자 ttf/otf 가져오기
- **싱크**: 자막 지연 ±50ms(짧게 누르기) / ±500ms(길게 누르기), 파일별 기억

### 5.4 제스처 설계

**영역 (가로 화면 기준, 비율은 설정 가능)**
```
┌─────────────── 상단 데드존 40dp (상태바) ───────────────┐
│ 16dp │   밝기 (0~45%)   │ 중앙 │   볼륨 (55~100%)   │ 16dp │
│ 엣지 │  상하: 밝기 조절  │(무반응│  상하: 볼륨 조절    │ 엣지 │
│데드존│                  │/설정) │                    │데드존│
│      │◀──── 좌우 스와이프: 탐색 (화면 어디서나) ────▶│      │
└─────────────── 하단 데드존 48dp (내비게이션) ───────────┘
```

**상태 머신** — 순수 Kotlin 클래스 `GestureController`로 구현 (Android View에 의존하지 않음 → JVM 단위 테스트)
```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Pending: DOWN (허용 영역 안)
    Idle --> Idle: DOWN (데드존 또는 잠금)
    Pending --> LongPressSpeed: 400ms 정지
    Pending --> Seeking: 12dp 이상, 수평 우세
    Pending --> Brightness: 12dp 이상, 수직 우세, 좌측
    Pending --> Volume: 12dp 이상, 수직 우세, 우측
    Pending --> Pinch: 두 번째 손가락
    Pending --> TapCandidate: UP (이동 없음)
    TapCandidate --> DoubleTap: 250ms 안에 다시 탭
    TapCandidate --> Idle: 시간 초과 (컨트롤 표시 토글)
    Seeking --> Idle: UP (정밀 seek 확정)
    Brightness --> Idle: UP
    Volume --> Idle: UP
    LongPressSpeed --> Idle: UP (원래 속도 복귀)
    Pinch --> Idle: 모든 손가락 UP
    DoubleTap --> Idle
```
- 방향 확정: 이동 거리 12dp 이상에서 `|dx| ≥ 1.5·|dy|` → 탐색, `|dy| ≥ 1.5·|dx|` → 수직. 한 번 정해지면 제스처가 끝날 때까지 유지

**① 탐색 (정밀도 조절 포함) — VLC 방식 개선**
- 기본 범위 `R` = 화면 너비만큼 드래그했을 때 이동하는 시간 (기본 120초, 30초~10분 설정)
- 정밀도 단계는 시작점으로부터의 **수직 오프셋** `|y − y0|`로 결정:

| 단계 | 수직 오프셋 | 배율 | 화면 너비당 이동 (R=120초) |
|---|---|---|---|
| L0 | 0~48dp | ×1 | 120초 |
| L1 | 48~112dp | ×0.25 | 30초 |
| L2 | 112dp 이상 | ×0.05 | 6초 |

- 설정 옵션: "대칭"(위아래 모두 정밀, 기본) / "위=고속(×4), 아래=정밀"
- **재기준(re-anchor)**: 단계가 바뀌는 순간 `anchorTime = 현재 목표 시간`, `anchorX = 현재 x`로 다시 잡는다. 그래서 단계를 바꿔도 목표 시간이 튀지 않음 (VLC 한계 2번 해결)
- 목표 시간 공식:

$$
target = \mathrm{clamp}\left(anchorTime + \frac{x - anchorX}{viewWidth} \cdot R \cdot m_{level},\ 0,\ duration\right)
$$

- 최소 이동 임계값 없음 → L2에서 1프레임 근처까지 접근 가능 (VLC 한계 3번 해결)
- 단계 전환·처음/끝 도달 시 햅틱
- HUD: `+00:32  [01:12:34 / 02:05:10]  정밀 ×0.25` + 단계 표시 막대

**② 탐색 중 키프레임 미리보기**
| 모드 | 동작 | 기본 적용 |
|---|---|---|
| A. 실화면 키프레임 | 탐색 중 실제 영상을 `setTime(target, fast=true)`로 이동. 요청은 한 번에 하나만 보내고(in-flight 1개), 최신 목표만 유지(latest-wins), 최소 간격 120ms. 탐색 중 오디오 음소거, 손을 떼면 `setTime(target, fast=false)`로 정밀 seek 후 원래 재생 상태 복귀 | 로컬 파일 |
| B. 썸네일 팝업 | `MediaMetadataRetriever.getScaledFrameAtTime(t, OPTION_CLOSEST_SYNC, w, h)`를 백그라운드 단일 스레드로 실행, 키프레임 단위 LRU 캐시. 로컬 파일 + Android가 디코딩 가능한 코덱만 | 설정 선택 |
| C. 끔 | 시간 텍스트만 | 네트워크 스트림 |

- 로컬이면 A, 네트워크면 C를 자동 선택 (설정으로 변경 가능)

**③ 밝기 (좌측 상하)**
- 화면 높이의 60%를 드래그하면 0→100%. `window.attributes.screenBrightness` 조절 (권한 불필요, 앱을 나가면 자동 원복)
- 시작값: 현재 창 밝기, 없으면(-1) 시스템 밝기를 읽어 근사
- 0% 아래로 더 내리면 "자동(시스템)"으로 전환. 설정: 마지막 밝기 기억

**④ 볼륨 (우측 상하)**
- 내부적으로 연속값 `level`(0~1, 부스트 켜면 0~2)을 유지하고, 시스템 볼륨 = `round(level × 최대 단계)` → 시스템 단계가 15단계뿐이어도 드래그가 부드러움
- `level > 1`이면 시스템 볼륨은 최대로 두고 libVLC `setVolume(100 + (level − 1) × 100)` (최대 200%). HUD에 `135% 부스트` 표시
- 시스템 볼륨 UI(볼륨 패널)는 표시하지 않음 (`flags = 0`)

**⑤ 기타 제스처**
- 더블탭: 좌 35% → −10초, 우 35% → +10초, 가운데 → 재생/일시정지. 600ms 안에 연속 탭하면 누적(−10, −20, …) + 물결 애니메이션
- 단일 탭: 컨트롤 표시/숨김 (더블탭 판정 때문에 약 250ms 지연)
- 길게 누르기(400ms): 누르는 동안 2.0x (1.25~3x 설정)
- 핀치: 1.0~4.0x 줌 + 두 손가락 팬, "화면 채우기" 배율 근처에서 스냅. 영상 View에 scale/translation 변환으로 구현 (자막 표시 영향은 PoC에서 확인)
- 잠금: 잠금 버튼 → 모든 제스처 비활성, 탭하면 잠금 해제 아이콘만 2초 표시

### 5.5 플레이어 UI
- 상단: 뒤로, 제목, 디코더 버튼(HW/SW), 자막 버튼, 오디오 버튼, 더보기(⋮)
- 하단: 탐색바(버퍼 표시), 현재/전체 시간(탭하면 남은 시간), 이전/재생/다음, 화면비, 방향 잠금, 화면 잠금, PiP
- 더보기 메뉴: 재생 속도, 자막 싱크, 오디오 지연, A-B 반복, 수면 타이머, 스크린샷, 이퀄라이저, 정보(코덱·해상도·비트레이트·디코더·드롭 프레임)
- 컨트롤 자동 숨김 3초(설정), 몰입 모드(`WindowInsetsControllerCompat`, 스와이프 시 일시 표시)

### 5.6 설정 페이지 구조
- **디코더**: 기본 디코더(자동/HW+/HW/SW), 파일별 디코더 기억, HW 실패 시 SW 자동 전환, **기기 코덱 지원 현황(MediaCodecList 진단)**, 디블로킹 생략(0~4), 프레임 스킵, 비디오 출력(자동/OpenGL/Android Display)
- **오디오**: 오디오 출력(AAudio/OpenSL ES/AudioTrack), 볼륨 부스트 허용·최대치, 배속 시 음정 유지, 패스스루, 기본 오디오 지연, 선호 오디오 언어
- **제스처**: 각 제스처 on/off, 밝기/볼륨 영역 비율, 데드존 크기, 탐색 기본 범위 R, 정밀도 단계 임계값·배율, 정밀도 방향 모드, 미리보기 모드(로컬/네트워크 각각), 더블탭 탐색 초, 길게 누르기 배속 값, 햅틱
- **자막**: 자동 로드, 기본 인코딩(자동 감지 실패 시 사용, 기본 CP949), 선호 언어, 형식 우선순위, 글꼴(번들/시스템/사용자 가져오기), 크기, 굵게, 색, 외곽선, 그림자, 배경, 하단 여백, SMI 언어 클래스 기본값
- **재생**: 이어보기(항상/묻기/안 함), 재생 끝 동작(닫기/다음 파일/반복), 기본 화면비, 방향(영상 비율 자동/센서/고정), 백그라운드 재생, 홈 버튼 시 PiP 자동 진입, 화면 켜짐 유지, 노치 영역 사용, 기본 속도, 컨트롤 자동 숨김 시간
- **네트워크**: 캐싱(ms), User-Agent
- **고급**: libVLC 추가 옵션(문자열), 상세 로그·로그 내보내기, 설정 백업/복원, 재생 기록 삭제, 저장소 권한 상태 확인
- **정보**: 앱 버전, libVLC 버전, 오픈소스 라이선스

---

## 6. 아키텍처

### 6.1 원칙
- **libVLC 의존은 `player/engine` 패키지 안에만** → libVLC 4.0 이행 시 교체 범위 최소화
- 엔진은 `PlaybackService`가 소유 → 회전·PiP·백그라운드 전환에도 재생이 끊기지 않음
- 제스처·자막 파서·Intent 파서·자연 정렬은 Android 의존 없는 순수 Kotlin → JVM 단위 테스트
- 처음에는 단일 `:app` 모듈 + 패키지 분리 (개인 프로젝트에 멀티모듈은 과함)

### 6.2 패키지 구조
```
app/src/main/java/<패키지>/
├─ JJApp.kt                      // LibVLC 지연 초기화, 로그 설정
├─ entry/
│  ├─ IntentParser.kt            // VIEW/SEND + MX/VLC extras → PlayRequest
│  └─ LauncherActivity.kt        // 최근 재생 / URL 열기 / 파일 열기 / 설정
├─ player/
│  ├─ engine/  PlayerEngine.kt(인터페이스) · VlcPlayerEngine.kt · VlcOptionsBuilder.kt
│  │           PlayerState.kt · TrackInfo.kt · VlcDialogHandler.kt · DeviceCodecInspector.kt
│  ├─ service/ PlaybackService.kt (포그라운드, MediaSession)
│  ├─ ui/      PlayerActivity.kt · PlayerViewModel.kt · PlayerScreen.kt(Compose 오버레이)
│  │           VideoSurface.kt(AndroidView + VLCVideoLayout) · dialogs/
│  └─ gesture/ GestureController.kt · SeekScrubber.kt · VolumeController.kt · BrightnessController.kt
├─ subtitle/   SubtitleResolver.kt · CharsetSniffer.kt · SamiParser.kt · AssWriter.kt · SubtitlePreprocessor.kt
├─ media/      UriResolver.kt(content → 실제 경로) · FolderPlaylist.kt(자연 정렬) · ThumbnailProvider.kt
├─ data/       AppDatabase.kt(Room) · MediaStateDao.kt · SettingsRepository.kt(DataStore)
└─ settings/   SettingsActivity.kt · 섹션별 화면
```

```mermaid
flowchart LR
    Ext["외부 앱 Intent"] --> IP["IntentParser"]
    Launcher["LauncherActivity"] --> IP
    IP --> PA["PlayerActivity / PlayerViewModel"]
    PA <--> GC["GestureController"]
    PA <--> SVC["PlaybackService"]
    SVC --> ENG["PlayerEngine (VlcPlayerEngine)"]
    ENG --> LIB["libVLC AAR"]
    PA --> SUB["SubtitlePreprocessor"]
    SUB --> ENG
    PA --> DB["Room: MediaState"]
    SET["SettingsRepository (DataStore)"] --> ENG
    SET --> GC
```

### 6.3 데이터
**MediaState (Room)**
| 필드 | 설명 |
|---|---|
| `key` (PK) | 정규화한 키: 실제 경로 우선, 없으면 URI, content URI가 바뀌는 경우 대비해 `표시이름+파일크기` 보조 키 |
| `title`, `durationMs`, `positionMs`, `finished`, `lastPlayedAt` | 이어보기·최근 목록 |
| `audioTrackId`, `spuTrackId`, `externalSubUri` | 트랙 기억 |
| `spuDelayUs`, `audioDelayUs`, `rate`, `aspectMode`, `zoom`, `decoderMode` | 파일별 상태 |

**설정**: DataStore Preferences + 내보내기용 kotlinx.serialization JSON

---

## 7. 기술 스택
- Kotlin 2.x, AGP 최신 안정판, JDK 17
- compileSdk/targetSdk 36, **minSdk 26** (Android 8.0)
- Jetpack Compose (BOM) + Material 3, Coroutines/Flow
- Room, DataStore Preferences, kotlinx.serialization
- androidx.media3-session (libVLC를 `SimpleBasePlayer`로 감싸 MediaSession 연결) — 복잡하면 MediaSessionCompat로 대체
- `org.videolan.android:libvlc-all` **3.x 최신 안정판** (Phase 0에서 Maven Central 확인. 2026-11 현재 4.0은 EAP 단계 → 정식 출시 후 이행 검토)
- ABI: `arm64-v8a` (디버그 빌드만 에뮬레이터용 `x86_64` 추가)
- 테스트: JUnit5, Turbine, (필요 시) Robolectric

---

## 8. 개발 단계 (1인 기준, 약 11~12주)

```mermaid
flowchart LR
    P0["Phase 0: PoC 1주"] --> P1["Phase 1: 코어 플레이어 2주"]
    P1 --> P2["Phase 2: 제스처 2주"]
    P2 --> P3["Phase 3: 자막 2주"]
    P3 --> P4["Phase 4: 설정 및 런처 1주"]
    P4 --> P5["Phase 5: 편의 기능 2주"]
    P5 --> P6["Phase 6: 안정화 1주 이상"]
```

### Phase 0 — 환경 구축 & 기술 검증 (1주)
- 프로젝트 생성, libVLC 의존, ABI 필터, 최소 `PlayerActivity`(ACTION_VIEW URI 재생)
- **검증 체크리스트** (결과는 `docs/poc-results.md`에 기록):
  1. 코덱 매트릭스(§9.1) 재생 — HW 자동/끔 각각
  2. SMI(CP949, KRCC+ENCC) VLC 기본 처리 결과
  3. ASS: 폰트 내장 MKV / 폰트 없는 한글 ASS → 한글 깨짐 여부
  4. `setTime(fast=true)` 연속 호출 반응 속도 (1080p H.264 MP4·MKV, 4K HEVC)
  5. content URI 재생 (Google Files, Solid Explorer/MiXplorer, 메신저 공유)
  6. `smb://` 직접 재생 + 로그인 다이얼로그
  7. HDR10 영상 출력
  8. 핀치 줌(View 변환) 시 자막 표시
  9. AAR 실제 API 확인 (`setTime(ms, fast)`, `nextFrame`, 트랙 API)
  10. 주력 3개 기기(S25 Ultra, Tab S9, iPlay 80 mini Turbo)에서 `DeviceCodecInspector` 실행 후 실제 HW 코덱 프로파일 덤프
- **완료 기준**: 10개 항목 결과 기록, 설계 변경점 반영 (특히 3·4번 결과에 따라 §5.3·§5.4 조정)

### Phase 1 — 코어 플레이어 MVP (2주)
- `PlayerEngine` 추상화 + `VlcPlayerEngine`, `VlcOptionsBuilder`, `PlaybackService`
- `IntentParser` (VIEW/SEND, MX/VLC extras), `singleTask` + `onNewIntent`
- 오버레이 컨트롤, 트랙 선택(오디오/자막/비디오), 디코더 빠른 전환
- 화면비/줌 모드, 방향 정책, 몰입 모드·노치
- 오디오 포커스, 이어폰 분리 시 일시정지, 에러 화면, libVLC Dialog 콜백
- 이어보기 DB + 시작 시 "이어서 보기 / 처음부터"
- **완료 기준**: 파일관리자에서 MKV를 열어 재생 → 회전해도 끊김 없음 → 다시 열면 이어보기 제안

### Phase 2 — 제스처 (2주)
- `GestureController` 상태 머신 + 단위 테스트
- 탐색 스크러버 (정밀도 단계, 재기준, 미리보기 모드 A), 밝기, 볼륨(+부스트)
- 더블탭(누적), 길게 누르기 배속, 핀치 줌/팬, 화면 잠금, 햅틱, HUD, 데드존
- **완료 기준**: §9.3 시나리오 전부 통과

### Phase 3 — 자막 (2주)
- 모든 파일 접근 권한 안내 흐름, `UriResolver`, `SubtitleResolver`(같은 폴더 탐색)
- 인코딩 감지/변환, `SamiParser` → `AssWriter`, 수동 자막 선택(ACTION_OPEN_DOCUMENT)
- 싱크 조절 UI, 스타일 설정 → LibVLC 옵션, 번들 한글 폰트, 파일별 자막 상태 기억
- **완료 기준**: §9.2 자막 매트릭스 통과

### Phase 4 — 설정 & 런처 (1주)
- §5.6 설정 화면 전체, DataStore 연동, LibVLC 재생성 정책
- 런처: 최근 재생(진행률 표시, 탭하면 이어보기, 스와이프 삭제), URL 열기, 파일 열기(시스템 선택기), 설정
- 설정 백업/복원

### Phase 5 — 편의 기능 (2주)
- 같은 폴더 다음/이전 파일 (`FolderPlaylist`), 재생 끝 동작
- 백그라운드 재생 + MediaSession 알림, PiP
- 재생 속도, A-B 반복, 수면 타이머, 프레임 이동, 스크린샷(PixelCopy), 오디오 지연
- 미리보기 모드 B(썸네일), `return_result`, HTTP UA/Referer

### Phase 6 — 안정화 & 배포 (1주 이상)
- 테스트 매트릭스 전체 재검증, 성능(시작 시간, 메모리, 배터리), 로컬 크래시 로그
- R8 규칙 (libVLC JNI 클래스 keep), 서명 릴리스 빌드
- (선택) GitHub Releases 기반 업데이트 확인

---

## 9. 테스트 계획

### 9.0 주력 기기 프로파일
| 기기 | 폼팩터 / 화면 | 예상 HW 코덱 특성 | 주요 테스트 포인트 |
|---|---|---|---|
| **Galaxy S25 Ultra** | 폰 (Dynamic AMOLED 2X, HDR10+) | Snapdragon 8 Elite — H.264 / HEVC 10bit / VP9 / **AV1 HW** + HDR10 | 4K AV1·HEVC HDR10 HW+, 엣지 제스처·펀치홀(노치) 데드존 |
| **Galaxy Tab S9** | 11" 태블릿 (AMOLED, HDR10+) | Snapdragon 8 Gen 2 — H.264 / HEVC 10bit / VP9 / **AV1 HW** + HDR10 | 대화면 제스처 감도·비율, 태블릿 오버레이 배치, HDR10 |
| **Alldocube iPlay 80 mini Turbo** | 8.8" 미니 태블릿 | 미드레인지 칩셋 — H.264 / HEVC / VP9 HW, **AV1 HW 미지원/제한적 가능성** (Phase 0에서 실측) | AV1 dav1d SW 성능(1080p/4K), HW→SW 폴백·빠른 전환, 소형 태블릿 UI |

### 9.1 코덱 매트릭스
| 샘플 | 기대 |
|---|---|
| H.264 8bit 1080p MP4 | HW |
| H.264 Hi10P MKV (애니) | SW 자동 폴백 |
| HEVC 10bit 4K HDR10 MKV | HW + HDR 출력 |
| AV1 10bit 1080p / 4K (MKV·MP4·WebM) | HW 지원 기기는 HW, 아니면 dav1d SW |
| VP9 WebM | HW/SW |
| MPEG-2 TS, VC-1, XviD AVI | SW |
| 오디오: AAC, AC3, E-AC3, DTS, DTS-HD MA, TrueHD, FLAC, Opus, MP3, PCM, 5.1/7.1 다운믹스 | 정상 출력 |
| 가변 프레임레이트, 60/120fps, 회전 메타데이터가 있는 폰 촬영본 | 정상 |

### 9.2 자막 매트릭스
- SMI: CP949 / UTF-8 / KRCC+ENCC 다국어 / `<font color>` 태그
- SRT: CP949 / UTF-8 BOM / UTF-16
- ASS: 폰트 내장 MKV / 폰트 없는 한글 / 카라오케·`\pos`·`\move` 효과 / 높은 PlayResX
- VTT, PGS(SUP), VobSub(IDX+SUB), MKV 내장 다중 자막

### 9.3 제스처 시나리오
- 탐색 중 정밀도 단계를 바꿔도 목표 시간이 튀지 않음
- L2에서 1~2프레임 단위로 접근 가능
- 손을 떼면 목표 시간에 정확히 멈춤 (fast seek 이후 정밀 seek)
- 가장자리 뒤로가기 / 상태바 내리기 / 내비게이션 제스처와 오작동 없음
- 잠금 중 무반응, 더블탭 누적 동작, 길게 누르기 배속 해제 시 원래 속도 복귀
- 볼륨 15단계 기기에서도 드래그가 부드러움, 부스트 진입/해제 정상

### 9.4 진입 경로
Google Files, Solid Explorer, MiXplorer(SMB 스트리밍), CX 파일탐색기, 브라우저 다운로드, Chrome의 mp4 링크, 카카오톡/텔레그램 동영상, Jellyfin/Plex "외부 플레이어로 재생"(MX extras)

### 9.5 자동화 테스트 대상
`GestureController`, `SamiParser`, `CharsetSniffer`, `IntentParser`, `FolderPlaylist`(자연 정렬), `VlcOptionsBuilder`

---

## 10. 리스크 & 대응

| 리스크 | 영향 | 대응 |
|---|---|---|
| libass 한글 폰트 폴백 실패 | ASS 한글 깨짐 | PoC 확인 → ASS 전처리로 폰트명을 번들 폰트로 바꾸고 폰트 디렉터리 제공 → 최후 수단으로 libVLC 커스텀 빌드 |
| VLC SAMI 처리 미흡 | SMI 표시 오류 | 자체 파서 (기본 계획) |
| fast seek 응답 느림 (긴 GOP, 네트워크) | 미리보기 끊김 | latest-wins 스로틀, 네트워크는 자동 끔, 썸네일 모드 |
| 기기별 HW 디코더 편차 (Hi10P, Dolby Vision) | 재생 실패·색 이상 | 자동 폴백 + 빠른 전환 + 파일별 기억 |
| content URI로 같은 폴더 접근 불가 | 자막 자동 로드·다음 파일 불가 | 모든 파일 접근 권한 → extras → 수동 선택 |
| libVLC 4.0 정식 출시 시 API 변경 | 트랙/seek 코드 수정 | 엔진 계층 격리 |
| APK 크기 | 설치·업데이트 부담 | arm64-v8a만 빌드 |
| Play 스토어 배포 시 모든 파일 접근 권한 정책 | 심사 거절 | 개인용 사이드로드 전제. 배포한다면 SAF 폴더 권한으로 대체 |
| 볼륨 부스트 클리핑·청력 | 음질·안전 | 최대 200%, 100% 초과 시 HUD 경고 색 |

---

## 11. 확정된 결정 사항

1. **배포 형태 & 권한**: 개인용 사이드로드 + `MANAGE_EXTERNAL_STORAGE`(모든 파일 접근 권한) 사용
2. **런처 최소 화면**: 포함 (최근 재생 / URL 열기 / 시스템 파일 선택기 / 설정 — 자체 파일 탐색기 없음)
3. **주력 기기**: Galaxy S25 Ultra, Galaxy Tab S9, Alldocube iPlay 80 mini Turbo (§9.0 반영)
4. **디코더 전략**: `MediaCodecList` 기반 **기기 코덱 지원 조회(진단 + 자동 보조)** 와 **MX 스타일 HW+ / HW / SW 수동 선택**을 모두 구현 (§5.2 반영)
5. **오디오 파일 연결**: 영상 MIME/확장자만 등록 (오디오 파일이 들어오면 재생은 가능)
6. **정밀 탐색 방향 모드**: 대칭(위아래 모두 정밀) 기본, 설정에서 비대칭 변경 가능
7. **앱 이름 / 패키지명**: JJ Player / `dev.jj.player`
8. **소스 공개 여부**: 비공개 개인용 (추후 공개 시 GPLv2+ 검토)

## Android 플레이어 비교와 다음 개발 순서 (2026-12-02)

JJ Player 소스 `16e9fa2`의 설정, 재생 화면, 엔진 호출 경로를 기준으로 비교했다. 배속, 정밀 탐색, 핀치 줌, 터치 잠금, PiP, 외부 자막, 오디오·자막 지연 조절, A–B 반복, 수면 타이머는 이미 구현 경로가 있다. 아래 순서는 한국어 자막을 자주 쓰고 외부 앱에서 영상을 여는 사용 흐름을 기준으로 잡았다.

| 순서 | 비교 기능과 현재 상태 | 구현 및 완료 기준 |
|---|---|---|
| 1 | **선호 음성·자막 언어 자동 선택.** 다국어 시리즈에서 회차마다 같은 트랙을 고르는 수고를 줄인다. 현재는 파일별 트랙 ID 복원, 외부 자막 파일명의 기본 언어 순위, SMI 언어 클래스 선택이 있다. 새 파일의 내장 트랙에 적용할 전역 언어 설정이 빠져 있다. [Just Player의 기본 오디오 언어 설정](https://github.com/moneytoo/Player/blob/master/README.md) | 먼저 libVLC에서 트랙 ID와 언어 태그를 대응시킬 수 있는지 다국어 MKV로 확인한다. 설정에서 음성과 자막을 따로 고르게 하고 외부 자막 검색에도 자막 선호도를 전달한다. 트랙 순서가 다른 두 회차, 언어 태그 누락, 기존 파일 재열기를 검사한다. 직접 고른 트랙과 명시적인 ‘자막 끄기’를 보존하고, 일치하는 언어가 없으면 기존 기본 선택을 따른다. |
| 2 | **특정 시각으로 이동.** 강의 노트에 적힌 1시간 12분 30초로 곧바로 갈 수 있다. 현재는 탐색 막대와 제스처로 위치를 찾는다. [VLC의 Jump to time](https://docs.videolan.me/vlc-android-user/video/video_player.html) | 현재 시간 표시에서 분·초 또는 시·분·초를 입력하고 기존 `seekTo`를 호출한다. 두 시간짜리 파일에서 목표 위치 이동, 일시정지 상태 유지, 영상 길이를 넘는 입력 거부, 탐색 불가능한 라이브 스트림에서 조작 비활성화를 확인한다. |
| 3 | **자막 글자색과 글꼴 선택.** 현재 크기·굵기·외곽선·배경 불투명도는 설정할 수 있다. §5의 자막 외형 계획에서 남은 항목이다. [MX Player 자막 외형 설정](https://support.mxplayer.in/support/solutions/articles/43000660739-how-to-change-the-subtitle-s-font-colour-etc-) | 먼저 텍스트 자막 색상 프리셋과 한글 미리보기를 제공한다. 이후 사용자 글꼴 가져오기를 추가한다. SRT와 ASS로 변환되는 SMI에서 각각 적용 범위를 확인하고, 원본 ASS 스타일 및 PGS 이미지 자막에서도 실제 적용 범위에 맞게 UI를 표시한다. |

**릴리스 범위.** 첫 릴리스 후보는 1·2번이다. 언어 메타데이터 검증이 길어지면 독립적으로 구현할 수 있는 시간 이동부터 제공한다. 기능별 JVM 테스트와 프로젝트 기본 빌드·lint를 실행한 뒤, 주력 기기에서 로컬 파일과 외부 앱의 content URI 진입을 각각 검증한다.

**후순위 후보.** Just Player의 자동 주사율 전환은 24fps 영화에서 화면 움직임이 불균일해 보일 때 검토할 만하다. 주력 기기에서 해당 현상을 재현하고 화면 모드 전환 효과를 확인한 뒤 도입을 결정한다. 온라인 자막 검색과 미디어 라이브러리는 §1에서 정한 제품 범위를 유지한다. [Just Player의 자동 주사율 전환](https://github.com/moneytoo/Player/blob/master/README.md)

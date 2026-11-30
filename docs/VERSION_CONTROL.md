# JJ Player Git 형상관리 가이드

`commit`은 변경 내용을 로컬 Git 이력에 저장하고, `push`는 저장한 이력을 GitHub에 올린다. `tag`는 특정 커밋에 버전 이름을 붙인다. Codex는 이 저장소에서 코드나 문서를 수정하는 작업을 맡으면 아래 기준에 따라 검증, 커밋, 푸시까지 처리한다. 사용자가 작업별로 정한 지시를 우선한다.

- GitHub 원격 저장소 `origin` → [minjjKang/jj-player](https://github.com/minjjKang/jj-player)
- 기본 브랜치 `main` → 검증이 끝난 변경을 모으는 브랜치

## 언제 커밋하고 푸시하는가

1. 시작할 때 `git status --short --branch`와 `git fetch origin`으로 로컬 변경과 원격 상태를 확인한다. 작업 폴더가 깨끗하고 원격에서 추가된 커밋만 있으면 `git pull --ff-only`로 갱신한다. 양쪽 이력이 갈라졌거나 충돌이 예상되면 기존 변경을 보존하면서 차이를 확인한다.
2. 구현과 검증이 끝난 기능, 버그 수정, 문서 변경을 각각 독립적으로 되돌릴 수 있는 단위로 커밋한다. 변경과 관련된 코드, 테스트, 문서는 함께 묶을 수 있다. 작업 범위의 파일이나 변경 부분만 스테이징한다. `git diff --cached`와 `git diff --cached --check`로 커밋에 들어갈 내용을 확인한다.
3. 앱 코드나 빌드 설정을 바꿨으면 저장소 루트의 PowerShell에서 `.\scripts\build.ps1`로 JVM 단위 테스트, 디버그 APK 빌드, Android lint를 실행한다. 문서만 바꿨으면 문서 내용, 링크와 변경 범위를 확인한다. 새로 생긴 오류를 해결한 뒤 푸시한다. 검증을 끝낼 수 없으면 원인과 확인한 범위를 보고한다.
4. 검증이 끝난 작업의 커밋은 해당 작업을 마칠 때 `git push`로 올린다. 단독 작업에서 작고 검증된 변경은 `main`에 올린다. 검토가 필요한 작업이나 여러 단계로 진행하는 변경은 `feat/subtitle-search`처럼 별도 브랜치를 사용하고 첫 푸시에 `git push -u origin <브랜치>`를 쓴다. 검토가 끝나면 PR을 통해 `main`에 반영한다.
5. 푸시 후 `git status --short --branch`로 원격 추적 상태를 확인하고 사용자에게 브랜치, 커밋, 검증 결과를 알린다. 푸시가 거절되면 원인을 확인하고 정상 푸시로 재시도한다. 원격에 공유한 변경을 되돌릴 때는 `git revert <커밋>`으로 기록을 남긴다. `main`과 게시된 태그에는 강제 푸시를 사용하지 않는다.

커밋 전에 로컬 설정, SDK와 빌드 캐시, APK, 서명 키, 자격 증명, 개인 기기 식별자가 스테이징되지 않았는지 확인한다. Gradle Wrapper의 `gradle/wrapper/gradle-wrapper.jar`는 프로젝트 빌드에 필요한 추적 파일이다.

## 커밋 메시지

제목은 `<type>(<scope>): <무엇을 했는지>` 형식으로 쓴다. 범위가 명확하지 않으면 `(scope)`를 생략한다. 제목은 짧은 영어 동사로 시작한다. 변경 이유나 호환성 영향을 남겨야 하면 빈 줄 뒤에 본문을 추가한다.

| 종류 | 사용 시점 | 예시 |
| --- | --- | --- |
| `feat` | 사용자 기능 추가 | `feat(subtitles): add external subtitle picker` |
| `fix` | 버그 수정 | `fix(playback): restore playback after returning to the app` |
| `docs` | 문서 변경 | `docs(git): document the release workflow` |
| `refactor` | 동작을 유지하면서 코드 구조 변경 | `refactor(gestures): simplify seek precision state` |
| `test` | 테스트만 추가하거나 수정 | `test(subtitles): cover invalid SMI timing` |
| `build` / `chore` | 빌드 설정 또는 저장소 관리 | `build(release): bump version to 1.0.1` |

## 앱 버전과 태그

- 배포 버전을 확정하는 시점에만 `main`의 해당 커밋에 설명이 있는 태그(`git tag -a`)를 붙인다. 일반 커밋마다 태그를 만들지 않는다.
- 앱 패키지의 `versionName`은 `MAJOR.MINOR.PATCH`를 사용한다. 호환성을 깨는 변경은 `MAJOR`, 하위 호환되는 기능 추가는 `MINOR`, 하위 호환되는 버그 수정은 `PATCH`를 올린다. 태그에는 `v`를 붙인다. `app/build.gradle.kts`에서 `versionName`과 `versionCode`를 함께 확인하고, 새 배포의 `versionCode`는 이전 배포보다 높게 설정한다.
- 배포용 커밋을 태그하기 전에 전체 빌드 검사와 `.\scripts\build.ps1 -Tasks ':app:assembleRelease'`를 실행하고 필요한 기기 동작을 확인한다. 실제 배포용 APK는 승인된 릴리스 서명 키로 서명한다.
- 태그 메시지 첫 줄에 버전과 용도를 쓴다. 주요 변경이 있으면 본문에 남긴다. 올릴 태그 이름을 지정해 푸시한다. 게시한 버전에 추가 수정이 필요하면 새 버전과 새 태그를 만든다.

예를 들어 `main`에 `1.0.1`의 버전 변경과 검증을 마친 배포 커밋이 있는 경우 다음과 같이 실행한다.

```powershell
git push origin main
git tag -a v1.0.1 -m "Release v1.0.1"
git push origin v1.0.1
git ls-remote --tags origin 'refs/tags/v1.0.1*'
```

GitHub에서 평소 코드 이력은 `main`의 **Commits**에서, 버전별 소스는 **Tags**에서 확인할 수 있다. APK 배포가 필요하면 해당 태그를 기준으로 GitHub Release를 만들고 배포용 APK를 첨부한다.

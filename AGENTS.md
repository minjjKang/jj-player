# Repository Guidelines

## Project Structure

- `app/src/main/java/dev/jj/player/` contains the Android application source code (entry/Intent parsing, player engine/UI, and diagnostics). Android resources live in `app/src/main/res/`.
- `docs/` contains the development plan (`DEVELOPMENT_PLAN.md`) and Phase 0 PoC checklist/results (`poc-results.md`).
- `scripts/` holds Windows setup and build scripts (`bootstrap.ps1`, `build.ps1`).

## Build and Development

Run these commands from the repository root in PowerShell. The project uses JDK 17 and Android SDK 36 (`minSdk = 26`, `targetSdk = 36`).

- `.\scripts\bootstrap.ps1` prepares the local JDK 17 and Android SDK in `.tools/` on a new workstation.
- `.\scripts\build.ps1` runs JVM unit tests, builds the debug APK, and runs Android lint. The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.
- `.\scripts\build.ps1 -Tasks ':app:testDebugUnitTest'` runs the JVM unit tests alone.

## Coding and Testing

- Use four-space indentation, Kotlin official style, `PascalCase` types, `lowerCamelCase` functions and properties, and `snake_case` Android resource IDs.
- Put user-facing strings in Android resources (`app/src/main/res/values/strings.xml`).
- Keep `.tools/`, `build/`, `.gradle/`, `local.properties`, and signing keys out of Git commits.

## Version Control

- Start and complete work on `main` unless the user requests a different branch.
- Follow [the Git workflow](docs/VERSION_CONTROL.md) for commits, pushes, and release tags.
- At the end of a completed repository task, review and verify the changes, then commit and push the changes within that task's scope unless the user requests otherwise.

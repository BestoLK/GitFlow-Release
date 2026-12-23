# GitFlow

**A local-first Git & GitHub client for Android** built with Kotlin, Jetpack Compose and Eclipse JGit.

[![GitFlow Web](https://img.shields.io/badge/GitFlow_Web-bestolk.github.io-0B0F14?style=for-the-badge&logo=googlechrome&logoColor=38BDF8)](https://bestolk.github.io/GitFlow-Release/)
[![Release](https://img.shields.io/github/v/release/BestoLK/GitFlow-Release?style=for-the-badge&logo=github&label=release&color=34D399)](https://github.com/BestoLK/GitFlow-Release/releases/latest)
[![License](https://img.shields.io/badge/License-Apache_2.0-FBBF24?style=for-the-badge&logo=apache&logoColor=white)](LICENSE)

[![Platform](https://img.shields.io/badge/Android-8.0%2B_%28API_26%29-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#tech-stack)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](#tech-stack)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](#tech-stack)
[![JGit](https://img.shields.io/badge/JGit-6.10.0-34D399?style=for-the-badge&logo=eclipse&logoColor=white)](#tech-stack)

[![Downloads](https://img.shields.io/github/downloads/BestoLK/GitFlow-Release/total?style=for-the-badge&logo=github&color=38BDF8)](https://github.com/BestoLK/GitFlow-Release/releases)
[![Stars](https://img.shields.io/github/stars/BestoLK/GitFlow-Release?style=for-the-badge&logo=github&color=FBBF24)](https://github.com/BestoLK/GitFlow-Release/stargazers)
[![Last commit](https://img.shields.io/github/last-commit/BestoLK/GitFlow-Release?style=for-the-badge&logo=git&color=A78BFA)](https://github.com/BestoLK/GitFlow-Release/commits/master)
[![Telegram](https://img.shields.io/badge/Telegram-LK_TEAM-26A5E4?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/lkteammm)

GitFlow stores your repositories directly on your device, encrypts credentials in the Android Keystore, needs no proprietary backend, and ships with both an approachable **Easy Mode** and a full-featured **Advanced Mode** — plus an optional bring-your-own-key AI assistant.

> Made by **PRINCE LK** · **LK-TEAM INC**
> Telegram channel: [https://t.me/lkteammm](https://t.me/lkteammm)

---

## 🌐 GitFlow Web

Try GitFlow on the web: **[bestolk.github.io/GitFlow-Release](https://bestolk.github.io/GitFlow-Release/)**

| | |
| --- | --- |
| 🌐 **GitFlow Web** | [https://bestolk.github.io/GitFlow-Release/](https://bestolk.github.io/GitFlow-Release/) |
| 📦 **Latest release** | [Releases](https://github.com/BestoLK/GitFlow-Release/releases/latest) |
| 📝 **Changelog** | [CHANGELOG.md](CHANGELOG.md) |
| 💬 **Telegram** | [t.me/lkteammm](https://t.me/lkteammm) |

---

## Screenshots

| Home | AI Assistant | Settings |
| --- | --- | --- |
| <img src="docs/screenshots/home.jpg" width="260" alt="GitFlow Home screen" /> | <img src="docs/screenshots/ai-assistant.jpg" width="260" alt="GitFlow AI Assistant screen" /> | <img src="docs/screenshots/settings.jpg" width="260" alt="GitFlow Settings screen" /> |

---

## Features

### Local-first Git engine
- Initialize, clone (with progress), import existing repositories, and delete repositories locally
- Stage, unstage, commit, amend, pull, push, and fetch
- Branches: create, switch, delete, merge
- Interactive merge conflict resolver
- Commit history with a visual commit graph rail and commit diff inspection
- Cherry-pick, revert, reset (`SOFT` / `MIXED` / `HARD`)
- Interactive rebase (`PICK` / `REWORD` / `SQUASH` / `DROP`)
- Tags, remotes, and repository Git config editors
- Powered by [Eclipse JGit](https://www.eclipse.org/jgit/) 6.10.0 — no native libraries required
- Inline text file editor and file browser with folder navigation

### SAF file & folder import
- Import individual files or entire folders through Android's Storage Access Framework (no broad storage permissions required)
- Recursive folder trees keep their nested structure, with a preview of destination paths, overwrites, and the 50 MB per-file size guard
- **Folder import option**: choose between
  - **Contents only** (default) — import just what is inside the selected folder (e.g. `Stats/app.py` becomes `app.py` at the repository root, matching the common GitHub layout), or
  - **Keep folder** — import everything inside a `Stats/` subfolder (e.g. `Stats/app.py`)
- Imported files are staged automatically, ready to commit and push

### Easy Mode & Advanced Mode
- **Easy Mode** (default): one-tap **Save & Push**, plain-English error messages with recovery actions (for example pulling before retrying a rejected push)
- **Advanced Mode**: hunk-level staging, commit graph, interactive rebase, cherry-pick, revert, reset, amend, custom commit author, merge conflict editor, and repository config
- Syntax-highlighted unified diff viewer

### GitHub integration
- Sign in with a Personal Access Token (stored encrypted in Android Keystore with AES-256-GCM) or GitHub OAuth Device Flow
- Multi-account switching
- Repository search, create (visibility, README, `.gitignore`, license), and delete
- Pull Requests, Issues, Releases, Contributors, and Notifications
- GitHub Actions workflow runs, job statuses, and logs viewer
- Optional periodic background fetch via WorkManager

### Self-updates (GitHub Releases)
- Checks the official GitHub Releases feed for this app (`BestoLK/GitFlow-Release`) for newer versions
- Version detection is driven by the Android `versionCode`, with semantic `versionName` as a fallback; already-installed or incompatible versions are never offered
- Update center shows the new version, publish date, release changelog, APK size and SHA-256, with clear checking / up-to-date / downloading / download-error states
- Downloads only the official GitHub release APK asset over HTTPS (never source archives), with byte progress, cancel support, and app-private temporary storage
- Every download is verified before install: SHA-256 digest from GitHub asset metadata, package-name match, signing-certificate continuity, version-code match, and `minSdk` compatibility
- Installs through Android's native package installer (no silent install), preserving app data, with the "install unknown apps" permission flow handled in-app
- Checks automatically every time the app is opened (and when it returns to the foreground): if a newer version exists, an update dialog appears immediately showing the new version, publish date, changelog and a Download & Install button with live progress - no need to open Settings
- Dismissed versions are remembered, so the same prompt never repeats; a newer release prompts again, and manual "Check Now" in Settings stays available
- **Beta channel toggle** (enabled by default) in Settings → App Updates and in the update dialog: include pre-releases from the GitHub releases feed, or keep to stable releases only; beta updates are labelled in the dialog and Update Center
- WorkManager periodic checks with configurable frequency, plus a single notification per new version that opens the update center directly

### AI writing, safety & Git power tools
- **AI commit & PR writing** — generate a Conventional Commit message from the staged/working diff, and a PR title + Markdown description from the branch diff and recent commits, using your configured AI provider
- **Secret scanner before commit/push** — flags GitHub/AWS/OpenAI/Anthropic/Google/Stripe/Slack tokens, JWTs, private keys, credentials in URLs and sensitive files (`.env`, `*.pem`, `*.key`, `*.jks`, `id_rsa`, ...) with redacted previews and asks for confirmation before they reach GitHub
- **Git stash** — save (optional message, untracked files included), list, view diff, apply, pop and drop stashes from the Changes screen
- **Undo & reflog** — "Undo Last Operation" restores the previous HEAD state from the Git reflog (with confirmation), and a Reflog viewer lets you restore any recorded HEAD state
- **Git blame & file history** — per-line blame with tap-through to that commit's diff, and a single file's commit history with rename following, from the repository Files tab

### Optional AI assistant
- Disabled by default — bring your own API key and opt in to the data-sharing notice
- Providers: OpenAI-compatible, Anthropic (Claude), Google Gemini, DeepSeek, and custom endpoints
- Streaming responses and tool calling
- 18 app-level Git/GitHub tools gated by 3 permission tiers: **Read-only**, **Assisted**, **Controlled execution**
- Sensitive/credential files (`.env`, `.git/*`, `*.pem`, `*.key`, `*.keystore`, `*.jks`) are blocked from AI tools
- Prompt-injection delimiters around repository data and explicit approval cards before any write or sensitive action

### Design & privacy
- Custom dark developer design system using Space Grotesk, Inter, and JetBrains Mono
- Adaptive navigation for phones, foldables, and tablets (bottom bar / navigation rail)
- No telemetry, no proprietary backend — repos stay on your device and only talk to the remotes and AI endpoints you configure
- Path-traversal and symlink-escape protection on file operations and SAF imports

---

## Tech stack

- **Language:** Kotlin 2.4.21
- **UI:** Jetpack Compose + Material 3, Navigation Compose
- **Git engine:** Eclipse JGit 6.10.0
- **Persistence:** Room, Jetpack DataStore, Android Keystore (AES-256-GCM)
- **Networking:** OkHttp, Retrofit, Moshi, kotlinx.serialization
- **Background work:** WorkManager
- **Build:** Gradle 9.3.1 (wrapper included), Android Gradle Plugin 9.1.1
- **SDK:** `minSdk 26` (Android 8.0), `targetSdk` / `compileSdk` 36, `applicationId com.gitflow`

---

## Building

### Requirements
- **JDK 21** (Java 11 source/target compatibility)
- **Android SDK** with Platform 36 and Build-Tools 36.0.0
- Either:
  - [Android Studio](https://developer.android.com/studio) (open the project folder), or
  - Android command-line tools with `ANDROID_HOME` / `ANDROID_SDK_ROOT` set

No signing keys are included in this repository.

### Build a debug APK (no keys needed)
```bash
git clone https://github.com/BestoLK/GitFlow-Release.git
cd GitFlow-Release
./gradlew :app:assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk`

When no custom keystore is configured, both debug and release builds fall back to Android's standard debug signing key, so the project compiles and installs out of the box. Builds signed with the debug key are for personal testing only and are not suitable for publishing.

### Build a signed release APK (your own keystore)
For a release you control, create your own keystore and pass it through environment variables:

```bash
keytool -genkeypair -v \
  -keystore my-upload-key.jks \
  -storetype PKCS12 \
  -alias upload \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass "$STORE_PASSWORD" -keypass "$KEY_PASSWORD" \
  -dname "CN=GitFlow Release, OU=Release, O=GitFlow, L=Unknown, ST=Unknown, C=US"

export KEYSTORE_PATH="$PWD/my-upload-key.jks"
export STORE_PASSWORD="your-keystore-password"
export KEY_PASSWORD="your-key-password"

./gradlew :app:assembleRelease
```
Output: `app/build/outputs/apk/release/app-release.apk`

Notes:
- The key alias must be `upload` (matching `app/build.gradle.kts`).
- Alternatively place the keystore at the project root as `my-upload-key.jks`; `KEYSTORE_PATH` is optional then.
- Never commit keystores or passwords — `.gitignore` already excludes `*.jks`, `*.keystore`, `my-upload-key.jks`, and `.env*`.
- Optional `.env` / `.env.example` files are read by the Gradle secrets plugin; placeholders are fine for local builds.

### Run unit tests
```bash
./gradlew :app:testDebugUnitTest \
  --tests "com.example.benchmark.*" \
  --tests "com.example.git.*" \
  --tests "com.example.github.*" \
  --tests "com.example.ai.*" \
  --tests "com.example.security.*" \
  --tests "com.example.update.*"
```

### Releases
Release APKs are **not** built from this repository. They are built in the maintainers' private working repository (where the signing key is kept) and then published manually on the [Releases](https://github.com/BestoLK/GitFlow-Release/releases) page.

This repository contains only the source code for building locally — no signing keys, keystores, signing passwords, or release automation are included.

---

## Project structure

```
.
├── app/                         # Android application module
│   └── src/main/java/com/example/
│       ├── core/                # common, database, network, security, filesystem, designsystem
│       ├── domain/              # models & repository interfaces
│       ├── data/                # JGit engine, GitHub API, local Room/DataStore repos, sync worker
│       ├── ai/                  # providers, permissions, tools, conversation orchestrator
│       ├── feature/             # home, repositories, changes, ai, settings
│       └── ui/theme/            # Compose theme
├── docs/                        # architecture, security & privacy, Git engine evaluation
├── gradle/                      # version catalog + wrapper
├── CHANGELOG.md
├── LICENSE                      # Apache License 2.0
└── README.md
```

More documentation:
- [Architecture](docs/ARCHITECTURE.md)
- [Security & Privacy](docs/SECURITY_AND_PRIVACY.md)
- [Git Engine Evaluation (JGit vs libgit2)](docs/GIT_ENGINE_EVALUATION.md)
- [Changelog](CHANGELOG.md)

---

## License

Licensed under the **Apache License, Version 2.0** — see [LICENSE](LICENSE).
You are free to use, modify, and distribute this software, including for commercial purposes, subject to the terms of the license (including attribution and preserving the license/notice).

---

## Credits

Made by **PRINCE LK**

**LK-TEAM INC**

Telegram channel: [https://t.me/lkteammm](https://t.me/lkteammm)

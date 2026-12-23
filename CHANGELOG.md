# Changelog

## v1.2.0 — AI Writing, Secret Scanner, Stash, Reflog Undo, Blame & Beta Channel

- **AI commit & PR writing**: "AI Commit Message" button in the Changes composer turns the staged/working diff into a Conventional Commit message; "Generate with AI" in the Create Pull Request dialog writes a PR title and Markdown description from the branch diff and recent commits.
- **Secret scanner before commit/push**: detects GitHub/AWS/OpenAI/Anthropic/Google/Stripe/Slack tokens, JWTs, private key blocks, credentials in URLs, generic hardcoded secrets and sensitive files (`.env`, `*.pem`, `*.key`, `*.jks`, `id_rsa`, ...) before committing or pushing. Findings are shown with redacted previews in a confirmation dialog; `.env.example`/sample files are ignored.
- **Git stash**: save (optional message, includes untracked files), list, view diff, apply, pop and drop stashes from the Changes screen.
- **Undo / reflog safety net**: Commits panel now shows "Undo Last Operation" (restores the previous HEAD state from the reflog with confirmation) and a Reflog viewer to restore any recorded HEAD state.
- **Git blame & file history**: per-line blame (tap a line to open that commit's diff) and single-file history with rename following, available from the Files tab.
- **Beta release channel**: new "Receive beta releases" toggle (enabled by default) in Settings -> App Updates and in the update dialog. When enabled, the updater checks all GitHub releases (including pre-releases) and picks the highest version; beta updates are labelled in the update dialog/Update Center. When disabled, only stable releases via `releases/latest` are used.
- Bumped version to `1.2.0` (`versionCode 10200`).

## v1.1.1 — Automatic update dialog

- Added an automatic update check every time the app is opened (or returns to the foreground), gated by the "Automatic update checks" setting and a short debounce.
- When a newer version is available, an update dialog appears automatically - no need to open Settings. It shows the new version, publish date, changelog, APK size and a Download & Install button with live progress.
- The dialog never appears when the app is up to date or the check fails.
- Dismissed/acknowledged versions are remembered, so the same version is never prompted again; a newer release prompts again. Downloading, installing or tapping "Later" all count as acknowledged, and background notifications are skipped for dismissed versions.
- The manual "Check Now" control in Settings and the Update Center remain available.

## v1.1.0 — Built-in Self-Updater

- Added a GitHub Releases–based self-updater that checks `BestoLK/GitFlow-Release` for the latest published release.
- Version detection uses Android `versionCode` as the primary check (with semantic `versionName` fallback) and never offers to install an already-installed or incompatible version.
- Update screen shows the app name, installed version, new version, publish date, release changelog, APK size and SHA-256, with explicit up-to-date, checking, update-available, downloading, downloaded, check-error and download-error states.
- APK downloads come exclusively from the official GitHub release asset URL (never source archives), show byte progress, can be cancelled, and are stored in app-private temporary storage.
- Security checks before install: SHA-256 digest from the GitHub asset `digest` (fallback `SHA-256:` in release notes), package name match, signing-certificate continuity with the installed app, version-code match and `minSdk` compatibility.
- Installation uses Android's native package installer via `FileProvider` (no silent install), preserving app data, with the "install unknown apps" permission flow handled in-app.
- Added WorkManager periodic update checks with configurable frequency, a single notification per newly discovered version that opens the update screen directly, and update controls/status in Settings.
- Bumped app version to `1.1.0` (`versionCode 10100`).
- Added unit tests for version resolution, checksum parsing, APK asset selection, GitHub release parsing and error handling.

## v1.0.0

### Milestone 0 — Research & Architecture
- Evaluated Eclipse JGit 6.10.0 vs libgit2 and executed 12-operation benchmark suite (`JGitBenchmarkTest`).
- Defined engine-agnostic `GitRepositoryManager` boundary and layered package architecture.
- Built custom obsidian developer design system with `Space Grotesk`, `Inter`, and `JetBrains Mono`.

### Milestone 1 — MVP
- Implemented adaptive 5-tab navigation (`Home`, `Repos`, `Changes`, `AI`, `Settings`).
- Built local repository lifecycle (create, clone with progress, import existing, delete).
- Built SAF file & recursive folder importer with directory structure preservation and preview dialog.
- Built staging, unstaging, committing, pushing, pulling, and inline text editor.
- Built GitHub PAT and OAuth Device Flow authentication with Android Keystore AES-256-GCM vault.

### Milestone 2 — Developer Experience
- Added Easy Mode vs Advanced Mode toggle.
- Added unified syntax-highlighted diff viewer with hunk-level staging.
- Added commit graph rail, commit diff inspection, cherry-pick, revert, reset (`SOFT`/`MIXED`/`HARD`), and interactive rebase.
- Added branch management, merge execution, and interactive merge conflict resolver.
- Added remote, tag, and repository Git config editors.

### Milestone 3 — GitHub Features
- Added GitHub repository search, creation (visibility, README, `.gitignore`, license), and deletion.
- Added Pull Requests, Issues, Releases, Contributors, Notifications, and GitHub Actions workflow runs & job log viewer.
- Added optional WorkManager periodic background fetch (`GitSyncWorker`).

### Milestone 4 — AI Assistant
- Added configurable multi-provider adapters (OpenAI-compatible, Anthropic, Gemini, DeepSeek, Custom) with streaming and tool calling.
- Added 18 application-level Git/GitHub tools governed by 3-tier `AIToolPermissionManager`, secret blocking, prompt-injection wrapping, and explicit UI approval cards.

### Milestone 5 — Release & Verification
- Added automated unit/integration tests for JGit, GitHub MockWebServer, AI providers/permissions, and path/symlink security.
- Added Apache 2.0 `LICENSE`, `README.md`, architecture, security, and Git engine evaluation docs.

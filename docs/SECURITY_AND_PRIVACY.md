# Security & Privacy

1. **No Proprietary Backend or Telemetry**: GitFlow communicates exclusively with user-selected Git remotes (e.g., GitHub) and user-configured AI endpoints. Repository contents are never uploaded to any third-party GitFlow server.
2. **Encrypted Credential Storage**: GitHub Personal Access Tokens, OAuth Device Flow tokens, and AI API keys are encrypted using an AES-256-GCM key generated and stored inside `AndroidKeyStore`. Secrets are never persisted in Room, DataStore, or plain-text preferences.
3. **Zero Credential Logging**: `NetworkClientFactory` redacts `Authorization`, `x-api-key`, `x-goog-api-key`, and `Cookie` headers. `JGitRepositoryManager` sanitizes remote config values.
4. **No Embedded OAuth Client Secret**: OAuth Device Flow uses only a user-provided public OAuth App Client ID.
5. **Path Traversal & Symlink Safety**: `PathSafety.resolveSafe` normalizes paths, rejects `..` segments and null bytes, blocks direct tampering with `.git/`, and validates `Files.isSymbolicLink` targets so symlinks cannot escape the repository root.
6. **SAF Storage Minimization**: Uses zero-permission Android Storage Access Framework (`OpenMultipleDocuments`, `OpenDocumentTree`) without requesting `READ_EXTERNAL_STORAGE` or broad media permissions.
7. **AI Governance & Prompt Injection Defense**:
   - AI is disabled until the user configures a provider and explicitly accepts the data-sharing notice.
   - `AIToolPermissionManager` enforces `Read-only`, `Assisted`, and `Controlled execution` tiers.
   - All Write and Sensitive tools (`stage_files`, `create_commit`, `edit_file`, `push_changes`, `merge_branch`, `reset_repository`, `delete_branch`, `create_pull_request`) pause for explicit user tap approval.
   - Credential/secret files (`.env`, `.git/*`, `*.pem`, `*.key`, `*.keystore`, `*.jks`) are strictly blocked from AI tools.
   - Repository file contents, diffs, and commit logs are wrapped in `<untrusted_repository_data>` delimiters with suspicious-directive detection.
8. **Verified Self-Updates**: The built-in updater only talks to `https://api.github.com/repos/BestoLK/GitFlow-Release/releases/latest` and downloads `.apk` assets from the official GitHub release URL over HTTPS (never source archives). Every downloaded APK is checked against the SHA-256 digest published in the GitHub release asset metadata (or an explicit `SHA-256:` line in the release notes) before installation, and is deleted on mismatch. Before handing the file to Android's native package installer it also verifies the package name, signing-certificate continuity with the installed app, matching `versionCode`, and `minSdk` compatibility. Temporary APKs live in app-private storage exposed only through a non-exported `FileProvider`; installation always requires explicit user confirmation and the platform unknown-sources permission.
9. **Explicit Destructive Confirmations**: Hard resets, branch deletions, repository deletions, and discarding uncommitted file edits explain their consequences and require explicit confirmation.

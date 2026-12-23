# GitFlow Architecture

## Layered Package Structure

```
com.example/
├── core/
│   ├── common/          # AppDispatchers, AppResult, GitFlowError user-friendly mapper
│   ├── database/        # Room entities, DAOs, GitFlowDatabase (metadata only)
│   ├── network/         # OkHttp (header-redacting) & Retrofit factories
│   ├── security/        # CredentialVault, PathSafety, SecretScanner
│   ├── filesystem/      # FileOperations, SafImportManager (SAF recursive tree import)
│   └── designsystem/    # GitFlowTheme (Space Grotesk, Inter, JetBrains Mono), DiffFileCard, CommitGraphRail
├── domain/
│   ├── models/          # Repository, GitAccount, GitStatus, GitDiff, GitCommit, PullRequest, Issue, AIProviderConfig, AppSettings
│   └── repositories/    # GitRepositoryManager, GitHubRepository, AccountRepository, AIConfigRepository, SettingsRepository, UpdateRepository
├── data/
│   ├── git/             # JGitRepositoryManager, DiffParser
│   ├── github/          # GitHubApiService, GitHubAuthApi, GitHubRepositoryImpl, GitSyncWorker (WorkManager)
│   ├── local/           # Room & DataStore repository implementations
│   └── update/          # UpdateApiClient, UpdateRepositoryImpl, ApkVerifier, UpdateCheckWorker, UpdateScheduler, UpdateInstaller, UpdateNotificationHelper
├── ai/
│   ├── providers/       # AIProvider interface + OpenAICompatibleProvider, AnthropicProvider, GeminiProvider
│   ├── generation/      # AIWritingAssistant (commit messages, PR descriptions, diff prompt text)
│   ├── permissions/     # AIToolPermissionManager (3 tiers, secret blocking, prompt-injection defense)
│   ├── tools/           # GitToolRegistry (18 read-only, write, and sensitive tools)
│   └── conversation/    # AIConversationOrchestrator (streaming + explicit approval loop)
└── feature/
    ├── home/            # HomeScreen & HomeViewModel
    ├── repositories/    # RepositoriesScreen, RepositoryWorkspaceScreen, WorkspacePanels, RepositoriesViewModel
    ├── changes/         # ChangesScreen & ChangesViewModel (Easy Save & Push, Advanced hunk staging, SAF upload)
    ├── ai/              # AIAssistantScreen & AIAssistantViewModel
    ├── update/          # UpdateScreen & UpdateViewModel (self-updater UI)
    └── settings/        # SettingsScreen & SettingsViewModel
```

## Storage Strategy

- **Local Git repositories** (`filesDir/repositories/<name>/.git`) remain the authoritative source of truth for commits, branches, staging index, and working-tree files.
- **Room (`gitflow.db`)** stores lightweight app metadata (catalog, account profiles without tokens, AI provider configs without keys, AI chat history).
- **Android Keystore (`KeystoreCredentialVault`)** encrypts GitHub tokens and AI provider API keys with AES-256-GCM.
- **Jetpack DataStore (`gitflow_settings`)** stores user preferences (`advancedModeEnabled`, `themeMode`, default author identity, background sync flag, AI disclosure consent).

## Navigation

Type-safe `@Serializable` Navigation Compose routes adapt dynamically via `BoxWithConstraints`:
- Compact (`< 600dp`): Bottom `NavigationBar` with 5 primary destinations (`Home`, `Repos`, `Changes`, `AI`, `Settings`).
- Medium / Expanded (`>= 600dp`): Side `NavigationRail` for foldables and tablets.
- Dedicated `WorkspaceRoute(repoId, initialTab)` with `BackHandler` hierarchy for file editing and directory navigation.

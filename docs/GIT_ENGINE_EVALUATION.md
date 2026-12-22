# Git Engine Evaluation: JGit vs libgit2

## Executive Summary & Decision (ADR)

**Decision:** Adopt **Eclipse JGit 6.10.0 (`org.eclipse.jgit:6.10.0.202406032230-r`)** behind the engine-agnostic `GitRepositoryManager` interface for GitFlow v1.0.

## Measured Benchmark Results (JGit 6.10.0)

Executed via `JGitBenchmarkTest` against real Git repositories on JVM (Small = 15 files x 25 lines; Medium = 200 files x 80 lines):

| Operation | Small (ms) | Medium (ms) | Peak Heap Delta (KB) |
|---|---:|---:|---:|
| 1. Initialize repository | 13 | 3 | 512 |
| 2. Clone repository | 84 | 106 | 7,027 |
| 3. Add files | 15 | 13 | 5,120 |
| 4. Stage changes | 101 | 125 | 5,103 |
| 5. Create commits | 53 | 9 | 2,560 |
| 6. Create branches | 11 | 9 | 778 |
| 7. Checkout branches | 15 | 13 | 1,024 |
| 8. Merge branches | 26 | 16 | 1,527 |
| 9. Fetch and pull | 52 | 56 | 3,481 |
| 10. Push changes | 20 | 18 | 2,048 |
| 11. Generate diffs | 28 | 2 | 1,536 |
| 12. Resolve merge conflicts | 56 | 42 | 3,899 |

## Comparative Analysis

| Criterion | Option A: JGit 6.10.0 (Selected) | Option B: libgit2 (JNI / CMake) |
|---|---|---|
| **Language & Build** | Pure Java/Kotlin; single Gradle dependency | Requires Android NDK, CMake, OpenSSL/libssh2 cross-compilation, and JNI bindings |
| **ARM64 / ABI Packaging** | Architecture-independent DEX bytecode | Must ship `.so` binaries per ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`) |
| **Android Compatibility** | Java 11 `java.nio.file` supported natively on `minSdk = 26+` | Requires custom `errno`/FS wrappers and careful scoped storage path handling |
| **Operation Coverage** | Init, clone, add, stage, hunk index manipulation (`DirCache`), commit, branch, checkout, merge, conflict markers, cherry-pick, revert, reset, interactive rebase (`InteractiveHandler`), diff, fetch/pull/push | Full C API coverage, but interactive rebase & Java callback bridging require extensive JNI boilerplate |
| **Peak Memory** | 0.5–7.0 MB delta on small/medium repos | Lower native heap for multi-gigabyte monorepos, higher JNI boundary complexity |
| **Stability & Maintenance** | Zero native segfault risk; deterministic JVM exceptions mapped to `GitFlowError` | Risk of native memory leaks / SIGSEGV across Android OEM libc variations |

## Mitigation & Future-Proofing

- All Git operations are isolated behind `com.example.domain.repositories.GitRepositoryManager` in `data/git/JGitRepositoryManager.kt`.
- If future enterprise workloads require native C performance for multi-GB repositories, a `LibGit2RepositoryManager` can be plugged in behind `GitRepositoryManager` without modifying any UI, AI, or domain code.

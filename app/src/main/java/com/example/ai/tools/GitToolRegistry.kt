package com.example.ai.tools

import com.example.ai.permissions.AIToolPermissionManager
import com.example.ai.providers.AIToolSpec
import com.example.core.common.AppResult
import com.example.core.common.GitHubUrlParser
import com.example.core.filesystem.FileOperations
import com.example.domain.models.AIPermissionLevel
import com.example.domain.models.Repository
import com.example.domain.models.ResetMode
import com.example.domain.repositories.AccountRepository
import com.example.domain.repositories.GitAuthor
import com.example.domain.repositories.GitHubRepository
import com.example.domain.repositories.GitRepositoryManager
import com.example.domain.repositories.RepositoryCatalogRepository
import com.example.domain.repositories.SettingsRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class GitToolRegistry(
  private val gitManager: GitRepositoryManager,
  private val fileOperations: FileOperations,
  private val permissionManager: AIToolPermissionManager,
  private val accountRepository: AccountRepository,
  private val gitHubRepository: GitHubRepository,
  private val settingsRepository: SettingsRepository,
  private val catalogRepository: RepositoryCatalogRepository? = null,
  private val onRepositoryMutated: (suspend (String) -> Unit)? = null,
) {
  private val json = Json { ignoreUnknownKeys = true }

  fun getAllowedToolSpecs(level: AIPermissionLevel): List<AIToolSpec> {
    return allSpecs.filter { spec ->
      val perm = permissionManager.registry[spec.name] ?: return@filter false
      level.ordinal >= perm.requiredLevel.ordinal
    }
  }

  fun summarizeToolCall(toolName: String, argumentsJson: String): String {
    val args = runCatching { json.parseToJsonElement(argumentsJson).jsonObject }.getOrNull()
    return when (toolName) {
      "create_branch" -> "Create branch '${args?.str("name")}'"
      "stage_files" -> "Stage files: ${args?.strList("paths")?.joinToString(", ") ?: "all"}"
      "unstage_files" -> "Unstage files: ${args?.strList("paths")?.joinToString(", ") ?: "selected"}"
      "create_commit" -> "Commit changes with message: \"${args?.str("message")}\""
      "edit_file" -> "Edit file '${args?.str("path")}'"
      "create_file" -> "Create file '${args?.str("path")}'"
      "push_changes" -> "Push branch '${args?.str("branch")?.takeIf { it.isNotBlank() } ?: "current"}' to '${args?.str("remote")?.takeIf { it.isNotBlank() } ?: "origin"}' on GitHub"
      "merge_branch" -> "Merge branch '${args?.str("branch")}' into current branch"
      "reset_repository" -> "Reset repository to '${args?.str("ref") ?: "HEAD"}' (${args?.str("mode") ?: "MIXED"})"
      "delete_branch" -> "Delete branch '${args?.str("name")}'"
      "create_pull_request" -> "Open Pull Request '${args?.str("title")}' (${args?.str("head")} -> ${args?.str("base")})"
      else -> "Run $toolName"
    }
  }

  suspend fun executeTool(
    toolName: String,
    argumentsJson: String,
    repository: Repository,
  ): String {
    val args =
      runCatching { json.parseToJsonElement(argumentsJson).jsonObject }
        .getOrElse { buildJsonObject {} }
    val repoPath = repository.localPath

    return when (toolName) {
      "git_status" -> {
        when (val res = gitManager.status(repoPath)) {
          is AppResult.Success -> {
            val s = res.data
            buildString {
              appendLine("Branch: ${s.currentBranch} (ahead=${s.aheadCount}, behind=${s.behindCount})")
              appendLine("Staged (${s.staged.size}): ${s.staged.joinToString { "${it.type}:${it.path}" }}")
              appendLine("Unstaged (${s.unstaged.size}): ${s.unstaged.joinToString { "${it.type}:${it.path}" }}")
              appendLine("Untracked (${s.untracked.size}): ${s.untracked.joinToString { it.path }}")
              if (s.conflicting.isNotEmpty()) {
                appendLine("Conflicting: ${s.conflicting.joinToString { it.path }}")
              }
            }
          }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "git_diff" -> {
        val path = args.str("path")?.takeIf { it.isNotBlank() }
        if (path != null && permissionManager.isSensitiveFilePath(path)) {
          return "Blocked: Access to sensitive credential or internal file '$path' is prohibited."
        }
        val staged = args["staged"]?.jsonPrimitive?.booleanOrNull ?: false
        when (val res = gitManager.getDiff(repoPath, path, staged)) {
          is AppResult.Success -> {
            val raw =
              res.data.files
                .filterNot { permissionManager.isSensitiveFilePath(it.filePath) }
                .joinToString("\n\n") { f ->
                  if (f.rawPatch.isNotBlank()) f.rawPatch
                  else f.hunks.joinToString("\n") { h ->
                    h.lines.joinToString("\n") { l -> l.content }
                  }
                }
            if (raw.isBlank()) "No ${if (staged) "staged" else "unstaged"} diff found."
            else permissionManager.wrapUntrustedRepositoryData("git_diff", raw)
          }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "git_log" -> {
        val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 15).coerceIn(1, 50)
        when (val res = gitManager.getHistory(repoPath, limit)) {
          is AppResult.Success -> {
            val text =
              res.data.joinToString("\n") { c ->
                "${c.shortSha} | ${c.authorName} | ${c.message} ${if (c.refs.isNotEmpty()) "[${c.refs.joinToString()}]" else ""}"
              }
            permissionManager.wrapUntrustedRepositoryData("git_log", text.ifBlank { "No commits yet." })
          }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "list_files" -> {
        val dir = args.str("directory").orEmpty()
        when (val res = fileOperations.listAllFilesRecursive(repoPath, dir, maxResults = 200)) {
          is AppResult.Success ->
            res.data.filterNot { permissionManager.isSensitiveFilePath(it) }.joinToString("\n")
              .ifBlank { "Directory is empty." }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "read_file" -> {
        val path = args.str("path") ?: return "Error: 'path' parameter is required."
        if (permissionManager.isSensitiveFilePath(path)) {
          return "Blocked: Reading '$path' is prohibited for credential protection."
        }
        when (val res = fileOperations.readTextFile(repoPath, path)) {
          is AppResult.Success -> permissionManager.wrapUntrustedRepositoryData("file:$path", res.data)
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "get_current_branch" -> {
        when (val res = gitManager.status(repoPath)) {
          is AppResult.Success -> "Current branch: ${res.data.currentBranch}"
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "list_branches" -> {
        when (val res = gitManager.listBranches(repoPath)) {
          is AppResult.Success ->
            res.data.joinToString("\n") { b ->
              val marker = if (b.isCurrent) "* " else "  "
              "$marker${b.name}${if (b.isRemote) " (remote)" else ""}"
            }.ifBlank { "No branches found." }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "list_remotes" -> {
        when (val res = gitManager.listRemotes(repoPath)) {
          is AppResult.Success ->
            if (res.data.isEmpty()) "No Git remotes configured for this repository."
            else res.data.joinToString("\n") { r -> "${r.name}: ${r.fetchUrl}" }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "create_branch" -> {
        val name = args.str("name") ?: return "Error: 'name' parameter is required."
        val checkout = args["checkout"]?.jsonPrimitive?.booleanOrNull ?: true
        when (val res = gitManager.createBranch(repoPath, name, checkout)) {
          is AppResult.Success -> {
            notifyChanged(repository)
            "Created branch '${res.data.name}' (checkedOut=$checkout)."
          }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "stage_files" -> {
        val paths = args.strList("paths").ifEmpty { listOf(".") }
        when (val res = gitManager.stage(repoPath, paths)) {
          is AppResult.Success -> {
            notifyChanged(repository)
            "Staged: ${paths.joinToString(", ")}"
          }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "unstage_files" -> {
        val paths = args.strList("paths")
        if (paths.isEmpty()) return "Error: 'paths' list is required."
        when (val res = gitManager.unstage(repoPath, paths)) {
          is AppResult.Success -> {
            notifyChanged(repository)
            "Unstaged: ${paths.joinToString(", ")}"
          }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "create_commit" -> {
        val message = args.str("message") ?: return "Error: 'message' is required."
        val settings = settingsRepository.getSettings()
        val account = accountRepository.getActiveAccount()
        val author =
          GitAuthor(
            name = account?.displayName ?: settings.defaultAuthorName,
            email = account?.email ?: settings.defaultAuthorEmail,
          )
        when (val res = gitManager.commit(repoPath, message, author)) {
          is AppResult.Success -> {
            notifyChanged(repository)
            "Created commit ${res.data.shortSha}: ${res.data.message}"
          }
          is AppResult.Failure -> {
            val hint = res.error.recoveryHint?.let { " ($it)" }.orEmpty()
            "Error: ${res.error.message}$hint"
          }
        }
      }
      "edit_file",
      "create_file" -> {
        val path = args.str("path") ?: return "Error: 'path' is required."
        if (permissionManager.isSensitiveFilePath(path)) {
          return "Blocked: Modifying '$path' is prohibited."
        }
        val content = args.str("content") ?: return "Error: 'content' is required."
        when (val res = fileOperations.writeTextFile(repoPath, path, content)) {
          is AppResult.Success -> {
            notifyChanged(repository)
            "Saved '$path' (${content.length} chars)."
          }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "push_changes" -> {
        val remotes = (gitManager.listRemotes(repoPath) as? AppResult.Success)?.data.orEmpty()
        val requestedRemote = args.str("remote")?.takeIf { it.isNotBlank() }
        val remote =
          requestedRemote
            ?: remotes.firstOrNull { it.name == "origin" }?.name
            ?: remotes.firstOrNull()?.name
            ?: "origin"
        val liveBranch =
          (gitManager.status(repoPath) as? AppResult.Success)?.data?.currentBranch
            ?: repository.currentBranch
        val branch = args.str("branch")?.takeIf { it.isNotBlank() } ?: liveBranch
        val creds = accountRepository.getActiveCredentials()
        when (val res = gitManager.push(repoPath, remote, branch, creds)) {
          is AppResult.Success -> {
            notifyChanged(repository, syncedNow = true)
            "Pushed changes on branch '$branch' to '$remote'."
          }
          is AppResult.Failure -> {
            val hint = res.error.recoveryHint?.let { " Hint: $it" }.orEmpty()
            "Error: ${res.error.message}$hint"
          }
        }
      }
      "merge_branch" -> {
        val branch = args.str("branch") ?: return "Error: 'branch' is required."
        when (val res = gitManager.merge(repoPath, branch)) {
          is AppResult.Success -> {
            notifyChanged(repository)
            res.data.summary
          }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "reset_repository" -> {
        val ref = args.str("ref") ?: "HEAD"
        val modeStr = args.str("mode")?.uppercase() ?: "MIXED"
        val mode = runCatching { ResetMode.valueOf(modeStr) }.getOrDefault(ResetMode.MIXED)
        when (val res = gitManager.reset(repoPath, ref, mode)) {
          is AppResult.Success -> {
            notifyChanged(repository)
            "Reset repository to '$ref' ($mode)."
          }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "delete_branch" -> {
        val name = args.str("name") ?: return "Error: 'name' is required."
        val force = args["force"]?.jsonPrimitive?.booleanOrNull ?: false
        when (val res = gitManager.deleteBranch(repoPath, name, force)) {
          is AppResult.Success -> {
            notifyChanged(repository)
            "Deleted branch '$name'."
          }
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      "create_pull_request" -> {
        val remotes = (gitManager.listRemotes(repoPath) as? AppResult.Success)?.data.orEmpty()
        val originUrl =
          remotes.firstOrNull { it.name == "origin" }?.fetchUrl?.takeIf { it.isNotBlank() }
            ?: remotes.firstOrNull()?.fetchUrl?.takeIf { it.isNotBlank() }
            ?: repository.remoteUrl
        val parsed = GitHubUrlParser.parse(originUrl)
        val owner = parsed?.owner ?: repository.owner
          ?: return "Error: Repository has no GitHub owner configured."
        val repoName = parsed?.repoName ?: repository.name
        val title = args.str("title") ?: return "Error: 'title' is required."
        val body = args.str("body").orEmpty()
        val head = args.str("head") ?: repository.currentBranch
        val base = args.str("base") ?: repository.defaultBranch
        val creds = accountRepository.getActiveCredentials()
          ?: return "Error: Connect a GitHub account in Settings first."
        when (
          val res =
            gitHubRepository.createPullRequest(
              token = creds.token,
              owner = owner,
              repo = repoName,
              title = title,
              body = body,
              head = head,
              base = base,
            )
        ) {
          is AppResult.Success -> "Created PR #${res.data.number}: ${res.data.htmlUrl}"
          is AppResult.Failure -> "Error: ${res.error.message}"
        }
      }
      else -> "Error: Unknown tool '$toolName'"
    }
  }

  private suspend fun notifyChanged(repository: Repository, syncedNow: Boolean = false) {
    if (catalogRepository != null) {
      val remotes = (gitManager.listRemotes(repository.localPath) as? AppResult.Success)?.data.orEmpty()
      val originUrl =
        remotes.firstOrNull { it.name == "origin" }?.fetchUrl?.takeIf { it.isNotBlank() }
          ?: remotes.firstOrNull()?.fetchUrl?.takeIf { it.isNotBlank() }
      val branch =
        (gitManager.status(repository.localPath) as? AppResult.Success)?.data?.currentBranch
          ?: repository.currentBranch
      val parsed = GitHubUrlParser.parse(originUrl)
      val current = catalogRepository.getRepository(repository.id) ?: repository
      catalogRepository.upsertRepository(
        current.copy(
          currentBranch = branch,
          remoteUrl = originUrl,
          owner = if (originUrl == null) null else (parsed?.owner ?: current.owner),
          lastSyncedAt = if (syncedNow) System.currentTimeMillis() else current.lastSyncedAt,
        )
      )
    }
    onRepositoryMutated?.invoke(repository.id)
  }

  private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

  private fun JsonObject.strList(key: String): List<String> =
    runCatching { this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty() }
      .getOrDefault(emptyList())

  private val allSpecs: List<AIToolSpec> =
    listOf(
      toolSpec("git_status", "Get current branch, staged, unstaged, untracked, and conflicting files."),
      toolSpec(
        "git_diff",
        "Inspect unified diff for working tree or staged changes.",
        props =
          mapOf(
            "path" to prop("string", "Optional relative file path"),
            "staged" to prop("boolean", "True to inspect staged diff, false for unstaged"),
          ),
      ),
      toolSpec(
        "git_log",
        "Get recent commit history.",
        props = mapOf("limit" to prop("integer", "Number of commits to return (1-50)")),
      ),
      toolSpec(
        "list_files",
        "List files in the repository.",
        props = mapOf("directory" to prop("string", "Optional relative directory")),
      ),
      toolSpec(
        "read_file",
        "Read the text contents of a repository file.",
        props = mapOf("path" to prop("string", "Relative file path")),
        required = listOf("path"),
      ),
      toolSpec("get_current_branch", "Get the currently checked out branch name."),
      toolSpec("list_branches", "List local and remote branches."),
      toolSpec("list_remotes", "List configured Git remotes and their URLs."),
      toolSpec(
        "create_branch",
        "Create a new Git branch.",
        props =
          mapOf(
            "name" to prop("string", "New branch name"),
            "checkout" to prop("boolean", "Checkout immediately after creating"),
          ),
        required = listOf("name"),
      ),
      toolSpec(
        "stage_files",
        "Stage specific file paths for commit.",
        props = mapOf("paths" to arrayProp("List of relative file paths, or ['.'] for all")),
        required = listOf("paths"),
      ),
      toolSpec(
        "unstage_files",
        "Unstage specific file paths.",
        props = mapOf("paths" to arrayProp("List of relative file paths")),
        required = listOf("paths"),
      ),
      toolSpec(
        "create_commit",
        "Create a Git commit from currently staged changes.",
        props = mapOf("message" to prop("string", "Commit message")),
        required = listOf("message"),
      ),
      toolSpec(
        "edit_file",
        "Replace text contents of an existing file.",
        props =
          mapOf(
            "path" to prop("string", "Relative file path"),
            "content" to prop("string", "Full updated file text"),
          ),
        required = listOf("path", "content"),
      ),
      toolSpec(
        "create_file",
        "Create a new file with text contents.",
        props =
          mapOf(
            "path" to prop("string", "Relative file path"),
            "content" to prop("string", "File text"),
          ),
        required = listOf("path", "content"),
      ),
      toolSpec(
        "push_changes",
        "Push local commits to remote GitHub repository.",
        props =
          mapOf(
            "remote" to prop("string", "Remote name, usually 'origin'"),
            "branch" to prop("string", "Branch name to push"),
          ),
      ),
      toolSpec(
        "merge_branch",
        "Merge a branch into the current branch.",
        props = mapOf("branch" to prop("string", "Branch to merge")),
        required = listOf("branch"),
      ),
      toolSpec(
        "reset_repository",
        "Reset repository HEAD to a target ref (SOFT, MIXED, or HARD).",
        props =
          mapOf(
            "ref" to prop("string", "Target ref or commit SHA"),
            "mode" to prop("string", "SOFT, MIXED, or HARD"),
          ),
      ),
      toolSpec(
        "delete_branch",
        "Delete a local Git branch.",
        props =
          mapOf(
            "name" to prop("string", "Branch name"),
            "force" to prop("boolean", "Force delete unmerged branch"),
          ),
        required = listOf("name"),
      ),
      toolSpec(
        "create_pull_request",
        "Create a GitHub Pull Request.",
        props =
          mapOf(
            "title" to prop("string", "Pull Request title"),
            "body" to prop("string", "Pull Request description"),
            "head" to prop("string", "Source branch"),
            "base" to prop("string", "Target base branch"),
          ),
        required = listOf("title", "head", "base"),
      ),
    )

  private fun toolSpec(
    name: String,
    description: String,
    props: Map<String, JsonObject> = emptyMap(),
    required: List<String> = emptyList(),
  ): AIToolSpec =
    AIToolSpec(
      name = name,
      description = description,
      parametersSchema =
        buildJsonObject {
          put("type", "object")
          put(
            "properties",
            buildJsonObject {
              props.forEach { (k, v) -> put(k, v) }
            },
          )
          if (required.isNotEmpty()) {
            put(
              "required",
              buildJsonArray { required.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } },
            )
          }
        },
    )

  private fun prop(type: String, description: String): JsonObject =
    buildJsonObject {
      put("type", type)
      put("description", description)
    }

  private fun arrayProp(description: String): JsonObject =
    buildJsonObject {
      put("type", "array")
      put("items", buildJsonObject { put("type", "string") })
      put("description", description)
    }
}

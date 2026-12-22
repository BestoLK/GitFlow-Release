package com.example.core.common

/**
 * Extracts GitHub owner and repository name from HTTPS or SSH remote URLs.
 */
object GitHubUrlParser {
  data class OwnerAndRepo(val owner: String, val repoName: String)

  private val githubRegex =
    Regex("""github\.com[:/]([^/\s]+)/([^/\s]+?)(?:\.git)?/?$""", RegexOption.IGNORE_CASE)

  fun parse(url: String?): OwnerAndRepo? {
    val clean = url?.trim()?.substringBefore('?')?.substringBefore('#')?.trimEnd('/') ?: return null
    if (clean.isEmpty()) return null
    val match = githubRegex.find(clean) ?: return null
    val owner = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
    val repo = match.groupValues.getOrNull(2)?.removeSuffix(".git")?.takeIf { it.isNotBlank() } ?: return null
    return OwnerAndRepo(owner = owner, repoName = repo)
  }

  fun extractOwner(url: String?): String? = parse(url)?.owner
}

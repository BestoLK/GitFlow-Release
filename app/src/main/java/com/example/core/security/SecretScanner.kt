package com.example.core.security

/**
 * A potential secret detected in a file or in added diff lines before a commit/push.
 * [preview] is redacted so the secret value itself is never shown in full or logged.
 */
data class SecretFinding(
  val path: String,
  val lineNumber: Int? = null,
  val rule: String,
  val message: String,
  val preview: String,
)

/**
 * Lightweight, offline secret scanner used to warn users before credentials or private keys
 * get committed or pushed to GitHub. It never blocks on its own - the UI asks for confirmation.
 */
object SecretScanner {

  private data class Rule(val name: String, val message: String, val regex: Regex)

  private const val MAX_SCAN_LINES = 4000
  private const val MAX_LINE_LENGTH = 4000

  private val contentRules =
    listOf(
      Rule(
        "Private Key",
        "Private key block",
        Regex("-----BEGIN (?:RSA |EC |DSA |OPENSSH |PGP |ENCRYPTED )?PRIVATE KEY-----"),
      ),
      Rule(
        "GitHub Token",
        "GitHub access token",
        Regex("""\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{36,}\b|\bgithub_pat_[A-Za-z0-9_]{20,}\b"""),
      ),
      Rule("AWS Access Key", "AWS access key ID", Regex("""\b(?:AKIA|ASIA)[0-9A-Z]{16}\b""")),
      Rule("Anthropic Key", "Anthropic API key", Regex("""\bsk-ant-[A-Za-z0-9_-]{20,}\b""")),
      Rule("OpenAI Key", "OpenAI-style API key", Regex("""\bsk-(?:proj-)?[A-Za-z0-9_-]{20,}\b""")),
      Rule("Slack Token", "Slack token", Regex("""\bxox[baprs]-[A-Za-z0-9-]{10,}\b""")),
      Rule("Google API Key", "Google API key", Regex("""\bAIza[0-9A-Za-z_-]{35}\b""")),
      Rule("Stripe Key", "Stripe secret key", Regex("""\bsk_live_[0-9A-Za-z]{16,}\b""")),
      Rule(
        "JWT",
        "JSON Web Token",
        Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\b"""),
      ),
      Rule(
        "Credentials in URL",
        "Password embedded in URL",
        Regex("""https?://[^/\s:@]+:[^/\s:@]+@[^\s]+"""),
      ),
      Rule(
        "Generic Secret",
        "Possible hardcoded secret",
        Regex(
          """(?i)\b(?:api[_-]?key|secret|password|passwd|auth[_-]?token|access[_-]?token)\b\s*[:=]\s*["'][^"'\s]{8,}["']"""
        ),
      ),
    )

  private val sensitiveFileNames =
    listOf(".env", "id_rsa", "id_dsa", "id_ecdsa", "id_ed25519", ".netrc", ".npmrc", "credentials.json")

  private val sensitiveExtensions =
    listOf(".pem", ".key", ".p12", ".pfx", ".jks", ".keystore", ".ppk")

  fun isSensitiveFile(path: String): Boolean {
    val name = path.substringAfterLast('/').lowercase()
    if (name.endsWith(".env.example") || name.endsWith(".env.sample") || name.endsWith(".env.template")) {
      return false
    }
    if (name == ".env" || name.startsWith(".env.")) return true
    if (name in sensitiveFileNames) return true
    if (sensitiveExtensions.any { name.endsWith(it) }) return true
    if (name.startsWith("service-account") && name.endsWith(".json")) return true
    return false
  }

  fun scanFile(path: String, content: String): List<SecretFinding> {
    val lines = content.lineSequence().take(MAX_SCAN_LINES).mapIndexed { idx, line -> (idx + 1) to line }.toList()
    return scan(path, lines, includeSensitivePath = true)
  }

  fun scanAddedLines(path: String, addedLines: List<String>): List<SecretFinding> {
    val lines = addedLines.take(MAX_SCAN_LINES).map { null to it }
    return scan(path, lines, includeSensitivePath = addedLines.isNotEmpty())
  }

  private fun scan(
    path: String,
    lines: List<Pair<Int?, String>>,
    includeSensitivePath: Boolean,
  ): List<SecretFinding> {
    val findings = mutableListOf<SecretFinding>()
    if (includeSensitivePath && isSensitiveFile(path)) {
      findings.add(
        SecretFinding(
          path = path,
          rule = "Sensitive File",
          message = "Sensitive configuration or key file",
          preview = "File path: $path",
        )
      )
    }
    for ((lineNumber, rawLine) in lines) {
      if (rawLine.isEmpty() || rawLine.contains('\u0000') || rawLine.length > MAX_LINE_LENGTH) continue
      for (rule in contentRules) {
        val match = rule.regex.find(rawLine) ?: continue
        val masked =
          rule.regex.replace(rawLine.trim()) { m ->
            val value = m.value
            if (value.length <= 8) "••••" else value.take(4) + "…" + value.takeLast(2)
          }
        findings.add(
          SecretFinding(
            path = path,
            lineNumber = lineNumber,
            rule = rule.name,
            message = rule.message,
            preview = masked.take(140),
          )
        )
        break
      }
    }
    return findings
  }
}

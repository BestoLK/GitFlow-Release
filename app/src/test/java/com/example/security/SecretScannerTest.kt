package com.example.security

import com.example.core.security.SecretScanner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretScannerTest {

  private val githubToken = "ghp_" + "a".repeat(36)

  @Test
  fun `detects github token aws key and private key without leaking secret`() {
    val content =
      """
      val token = "$githubToken"
      val aws = "AKIAABCDEFGHIJKLMNOP"
      -----BEGIN RSA PRIVATE KEY-----
      """.trimIndent()
    val findings = SecretScanner.scanFile("src/Config.kt", content)
    assertTrue(findings.any { it.rule == "GitHub Token" })
    assertTrue(findings.any { it.rule == "AWS Access Key" })
    assertTrue(findings.any { it.rule == "Private Key" })
    assertTrue(findings.any { it.lineNumber == 1 })
    assertFalse(findings.any { it.preview.contains(githubToken) })
  }

  @Test
  fun `flags sensitive files but ignores env example and normal code`() {
    assertTrue(SecretScanner.scanFile(".env", "DEBUG=true").any { it.rule == "Sensitive File" })
    assertTrue(SecretScanner.isSensitiveFile("config/server.pem"))
    assertTrue(SecretScanner.isSensitiveFile("keys/id_rsa"))
    assertTrue(SecretScanner.isSensitiveFile("app/upload.jks"))
    assertFalse(SecretScanner.isSensitiveFile(".env.example"))
    assertFalse(SecretScanner.isSensitiveFile("src/Main.kt"))
    assertFalse(SecretScanner.isSensitiveFile("service-account-README.md"))
  }

  @Test
  fun `clean code produces no findings`() {
    val findings =
      SecretScanner.scanFile(
        "src/App.kt",
        "fun main() { println(\"hello\") }\nval displayName = \"GitFlow\"\nval port = 8080",
      )
    assertTrue(findings.isEmpty())
  }

  @Test
  fun `detects secrets in added diff lines`() {
    val findings =
      SecretScanner.scanAddedLines("README.md", listOf("normal line", "token: $githubToken"))
    assertTrue(findings.any { it.rule == "GitHub Token" })
    assertTrue(findings.isEmpty() || findings.all { it.lineNumber == null })
    assertTrue(SecretScanner.scanAddedLines("notes.txt", listOf("hello world")).isEmpty())
  }
}

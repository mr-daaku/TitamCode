package com.example

import com.example.editor.DiagnosticSeverity
import com.example.editor.DiagnosticsAnalyzer
import com.example.editor.SymbolExtractor
import com.example.editor.SyntaxHighlighter
import com.example.fs.CodeLanguage
import com.example.fs.FileTypeCatalog
import com.example.fs.NameValidator
import com.example.fs.ValidationResult
import com.example.fs.WorkspaceRepository
import com.example.settings.TitanShellProfile
import com.example.terminal.AnsiTerminalBuffer
import com.example.terminal.LocalShellBackend
import com.example.terminal.NodeInterceptRequest
import com.example.terminal.TitanShellBackend
import com.example.terminal.TitanShellHost
import com.example.ui.theme.DarkPlusTokens
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TitanCodeCoreTest {

  @Test
  fun syntaxHighlighterProducesSpanStylesWithoutFilledBracketBox() {
    val code = "function greet() { return \"hi\"; }"
    val activeBrackets = SyntaxHighlighter.findMatchingBracketPair(code, 18)
    val annotated = SyntaxHighlighter.highlight(
      text = code,
      language = CodeLanguage.JAVASCRIPT,
      tokens = DarkPlusTokens,
      activeBracketOffsets = activeBrackets,
    )
    assertEquals(code, annotated.text)
    assertTrue(annotated.spanStyles.isNotEmpty())
    assertTrue(annotated.spanStyles.none { it.item.background == DarkPlusTokens.bgSelection })
  }

  @Test
  fun dotenvMaskingPreservesLengthAndExtractsKeyNamesOnly() {
    val raw = "# API keys\nOPENAI_KEY=sk-secret-12345\nexport PORT=8080\n"
    val masked = SyntaxHighlighter.maskDotenvTextSameLength(raw)
    assertEquals(raw.length, masked.length)
    assertTrue(masked.contains("# API keys"))
    assertTrue(masked.contains("OPENAI_KEY="))
    assertFalse(masked.contains("sk-secret-12345"))
    assertTrue(masked.contains("•••••••••••••••"))

    val symbols = SymbolExtractor.extract(raw, CodeLanguage.DOTENV)
    assertEquals(listOf("OPENAI_KEY", "PORT"), symbols.map { it.name })
    assertTrue(symbols.all { it.kind == "env" })
  }

  @Test
  fun fileTypeCatalogResolvesSpecialFilenamesFirst() {
    val env = FileTypeCatalog.resolveFile(".env.production")
    assertEquals(CodeLanguage.DOTENV, env.language)
    assertTrue(env.isEnvFile)
    assertEquals("🔐", env.emoji)

    val gitIgnore = FileTypeCatalog.resolveFile(".gitignore")
    assertEquals(CodeLanguage.GIT_IGNORE, gitIgnore.language)
    assertEquals("🙈", gitIgnore.emoji)

    val pkg = FileTypeCatalog.resolveFile("package.json")
    assertEquals("NPM", pkg.badge)
    assertEquals(CodeLanguage.JSON, pkg.language)
  }

  @Test
  fun nameValidatorEnforcesProjectAndFolderUniqueness() {
    val existingProjects = listOf("My App", "API Server")
    val dupProj = NameValidator.validateProjectName("  my app ", existingProjects)
    assertTrue(dupProj is ValidationResult.Invalid)
    assertEquals("my app (2)", (dupProj as ValidationResult.Invalid).suggestion)

    assertTrue(NameValidator.validateEntryName("..") is ValidationResult.Invalid)
    assertTrue(NameValidator.validateEntryName("CON.txt") is ValidationResult.Invalid)
    assertTrue(NameValidator.validateEntryName("a/b") is ValidationResult.Invalid)

    val folderEntries = listOf("src", "README.md")
    val crossTypeCollision = NameValidator.validateUniqueEntryInFolder("src", folderEntries)
    assertTrue(crossTypeCollision is ValidationResult.Invalid)
    assertEquals("src copy", (crossTypeCollision as ValidationResult.Invalid).suggestion)
  }

  @Test
  fun workspaceHelpersStripWrapperFolderAndNaturalSort() {
    val zipped = listOf(
      "my-repo-main/package.json" to "{}".toByteArray(),
      "my-repo-main/src/index.js" to "console.log(1);".toByteArray(),
      "__MACOSX/._pkg" to ByteArray(4),
    )
    val unwrapped = WorkspaceRepository.stripSingleTopFolder(zipped)
    assertEquals(listOf("package.json", "src/index.js"), unwrapped.map { it.first })

    val names = listOf("file10.js", "file2.js", "file1.js")
    val sorted = names.sortedWith(WorkspaceRepository::compareNaturalStrings)
    assertEquals(listOf("file1.js", "file2.js", "file10.js"), sorted)
  }

  @Test
  fun diagnosticsDetectsUnclosedBracketsAndInvalidJson() {
    val badJson = "{\"name\": \"TitanCode\""
    val jsonDiags = DiagnosticsAnalyzer.analyze("package.json", badJson, CodeLanguage.JSON)
    assertTrue(jsonDiags.any { it.severity == DiagnosticSeverity.ERROR })

    val todoCode = "// TODO: add tests"
    val infoDiags = DiagnosticsAnalyzer.analyze("app.js", todoCode, CodeLanguage.JAVASCRIPT)
    assertTrue(infoDiags.any { it.severity == DiagnosticSeverity.INFO })
  }

  @Test
  fun ansiBufferParsesSgrColorsAndClearScreen() {
    val buffer = AnsiTerminalBuffer(maxScrollback = 5000)
    buffer.append("\u001b[32mHello\u001b[0m World\nLine 2")
    val text = buffer.toAnnotatedString(DarkPlusTokens)
    assertTrue(text.text.contains("Hello World"))
    assertTrue(text.text.contains("Line 2"))
    assertTrue(text.spanStyles.isNotEmpty())

    buffer.append("\u001b[2JAfterClear")
    assertEquals("AfterClear", buffer.toPlainText())
  }

  @Test
  fun symbolExtractorFindsFunctionsAndHeadings() {
    val js = "function initDemo() {}\nclass EditorCore {}"
    val jsSymbols = SymbolExtractor.extract(js, CodeLanguage.JAVASCRIPT)
    assertEquals(2, jsSymbols.size)
    assertEquals("initDemo", jsSymbols[0].name)
    assertEquals("EditorCore", jsSymbols[1].name)

    val md = "# Title\n## Setup"
    val mdSymbols = SymbolExtractor.extract(md, CodeLanguage.MARKDOWN)
    assertEquals(2, mdSymbols.size)
  }

  @Test
  fun localShellBackendInterceptsNodeCommand() {
    val intercepted = mutableListOf<NodeInterceptRequest>()
    val tmpDir = File(System.getProperty("java.io.tmpdir"), "titancode_test_ws").apply { mkdirs() }
    val backend = LocalShellBackend(
      workspaceDir = tmpDir,
      onInterceptNode = { intercepted.add(it) },
    )
    backend.write("node first.mjs --flag\r")
    assertEquals(1, intercepted.size)
    assertEquals("first.mjs", intercepted[0].filePath)
    assertEquals(listOf("--flag"), intercepted[0].args)
    backend.dispose()
    tmpDir.deleteRecursively()
  }

  @Test
  fun titanShellExecutesPowerShellBashPipesRedirectsGitAndCompletion() = runBlocking {
    val root = File(System.getProperty("java.io.tmpdir"), "titancode_shell_test_${System.nanoTime()}").apply {
      mkdirs()
    }
    try {
      var commits = 0
      val host = object : TitanShellHost {
        override fun projectName(): String = "demo"
        override fun projectRoot(): File = root
        override fun envVars(): Map<String, String> = mapOf("API_ENV" to "staging")
        override fun gitBranch(): String = "main"
        override fun changedFiles(): List<Pair<String, String>> = listOf("hello.txt" to "A")
        override fun gitCommit(message: String): String {
          commits++
          return "[main abc1234] $message"
        }
        override fun gitLog(): List<String> = listOf("abc1234 initial")
        override fun gitDiff(filePath: String?): String = ""
        override fun gitCheckoutBranch(branch: String, create: Boolean): String = branch
        override fun runNodeFile(relPath: String, args: List<String>, stripTs: Boolean) {}
        override fun runPackFile(packId: String, relPath: String) {}
        override fun listLanguagePacks(): List<String> = listOf("javascript   Built-in")
        override suspend fun installLanguagePack(packId: String) = Result.success("ok")
        override suspend fun removeLanguagePack(packId: String) = "removed"
        override suspend fun cloneGitRepo(url: String) = "cloned"
        override fun refreshTree() {}
      }

      val shell = TitanShellBackend(TitanShellProfile.POWERSHELL, host)
      assertTrue(shell.promptString().contains("PS C:\\TitanCode\\demo>"))

      shell.executeCommandLine("echo \"hello world\" > hello.txt && echo \"second line\" >> hello.txt")
      val content = File(root, "hello.txt").readText()
      assertTrue(content.contains("hello world"))
      assertTrue(content.contains("second line"))

      val (grepOut, _) = shell.executeCommandLine("cat hello.txt | grep second")
      assertTrue(grepOut.contains("second line"))

      val (envOut, _) = shell.executeCommandLine("echo \$API_ENV")
      assertTrue(envOut.contains("staging"))

      val (gitOut, _) = shell.executeCommandLine("git commit -m \"feat: add hello\"")
      assertEquals(1, commits)
      assertTrue(gitOut.contains("feat: add hello"))

      val (completed, _) = shell.tabComplete("cat hel")
      assertEquals("cat hello.txt", completed)

      val (suggestOut, _) = shell.executeCommandLine("gitt status")
      assertTrue("Expected git suggestion in: $suggestOut", suggestOut.contains("git"))

      shell.switchProfile(TitanShellProfile.BASH)
      assertTrue(shell.promptString().contains("user@titan"))
      shell.dispose()
    } finally {
      root.deleteRecursively()
    }
  }
}

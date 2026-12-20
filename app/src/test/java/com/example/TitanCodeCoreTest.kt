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
import com.example.terminal.AnsiTerminalBuffer
import com.example.terminal.TerminalThemes
import com.example.ui.theme.DarkPlusTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
  fun ansiBufferParsesSgrColorsClearScreenAndSearch() {
    val buffer = AnsiTerminalBuffer(maxScrollback = 10_000)
    buffer.append("\u001b[32mHello\u001b[0m World\nLine 2 needle")
    val text = buffer.toAnnotatedString(TerminalThemes.Campbell)
    assertTrue(text.text.contains("Hello World"))
    assertTrue(text.text.contains("Line 2 needle"))
    assertTrue(text.spanStyles.isNotEmpty())
    assertEquals(1, buffer.searchLines("needle").size)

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
}

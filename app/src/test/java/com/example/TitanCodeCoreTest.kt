package com.example

import com.example.editor.DiagnosticSeverity
import com.example.editor.DiagnosticsAnalyzer
import com.example.editor.SymbolExtractor
import com.example.editor.SyntaxHighlighter
import com.example.fs.CodeLanguage
import com.example.terminal.AnsiTerminalBuffer
import com.example.ui.theme.DarkPlusTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TitanCodeCoreTest {

  @Test
  fun syntaxHighlighterProducesSpanStylesForJavaScript() {
    val code = "const x = 42; // comment\nfunction greet(name) { return \"hi\"; }"
    val annotated = SyntaxHighlighter.highlight(code, CodeLanguage.JAVASCRIPT, DarkPlusTokens)
    assertEquals(code, annotated.text)
    assertTrue(annotated.spanStyles.isNotEmpty())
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
}

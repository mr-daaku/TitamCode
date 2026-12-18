package com.example.editor

import com.example.fs.CodeLanguage
import org.json.JSONArray
import org.json.JSONObject

enum class DiagnosticSeverity { ERROR, WARNING, INFO }

data class DiagnosticItem(
  val filePath: String,
  val line: Int,
  val column: Int,
  val severity: DiagnosticSeverity,
  val message: String,
)

object DiagnosticsAnalyzer {
  fun analyze(filePath: String, content: String, language: CodeLanguage): List<DiagnosticItem> {
    val results = mutableListOf<DiagnosticItem>()
    if (content.length > 200_000) return results

    // 1. JSON validation
    if (language == CodeLanguage.JSON) {
      val trimmed = content.trim()
      if (trimmed.isNotEmpty()) {
        try {
          if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
        } catch (e: Exception) {
          results.add(
            DiagnosticItem(
              filePath = filePath,
              line = 1,
              column = 1,
              severity = DiagnosticSeverity.ERROR,
              message = e.message ?: "Invalid JSON syntax",
            )
          )
        }
      }
    }

    // 2. Bracket balance check (outside strings/comments simplified)
    if (language in setOf(CodeLanguage.JAVASCRIPT, CodeLanguage.TYPESCRIPT, CodeLanguage.REACT_JSX, CodeLanguage.REACT_TSX, CodeLanguage.KOTLIN, CodeLanguage.CSS, CodeLanguage.JSON)) {
      val stack = ArrayDeque<Triple<Char, Int, Int>>()
      var line = 1
      var col = 1
      var inSingle = false
      var inDouble = false
      var escaped = false

      for (ch in content) {
        if (ch == '\n') {
          line++
          col = 1
          inSingle = false
          inDouble = false
          escaped = false
          continue
        }
        if (escaped) {
          escaped = false
          col++
          continue
        }
        if (ch == '\\' && (inSingle || inDouble)) {
          escaped = true
          col++
          continue
        }
        if (ch == '\'' && !inDouble) inSingle = !inSingle
        else if (ch == '"' && !inSingle) inDouble = !inDouble
        else if (!inSingle && !inDouble) {
          when (ch) {
            '(', '[', '{' -> stack.addLast(Triple(ch, line, col))
            ')', ']', '}' -> {
              val expected = when (ch) {
                ')' -> '('
                ']' -> '['
                else -> '{'
              }
              val top = stack.lastOrNull()
              if (top == null || top.first != expected) {
                results.add(
                  DiagnosticItem(
                    filePath = filePath,
                    line = line,
                    column = col,
                    severity = DiagnosticSeverity.ERROR,
                    message = "Unexpected '$ch'",
                  )
                )
              } else {
                stack.removeLast()
              }
            }
          }
        }
        col++
      }
      if (stack.isNotEmpty()) {
        val unclosed = stack.last()
        results.add(
          DiagnosticItem(
            filePath = filePath,
            line = unclosed.second,
            column = unclosed.third,
            severity = DiagnosticSeverity.ERROR,
            message = "Unclosed '${unclosed.first}'",
          )
        )
      }
    }

    // 3. Scan TODO / FIXME comments
    content.lineSequence().forEachIndexed { idx, text ->
      val todoIdx = text.indexOf("TODO", ignoreCase = false)
      if (todoIdx >= 0) {
        results.add(
          DiagnosticItem(
            filePath = filePath,
            line = idx + 1,
            column = todoIdx + 1,
            severity = DiagnosticSeverity.INFO,
            message = text.substring(todoIdx).trim().take(80),
          )
        )
      }
      val fixmeIdx = text.indexOf("FIXME", ignoreCase = false)
      if (fixmeIdx >= 0) {
        results.add(
          DiagnosticItem(
            filePath = filePath,
            line = idx + 1,
            column = fixmeIdx + 1,
            severity = DiagnosticSeverity.WARNING,
            message = text.substring(fixmeIdx).trim().take(80),
          )
        )
      }
    }

    return results
  }
}

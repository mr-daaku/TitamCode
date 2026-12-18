package com.example.fs

import java.text.Normalizer

sealed interface ValidationResult {
  data object Valid : ValidationResult
  data class Invalid(val reason: String, val suggestion: String? = null) : ValidationResult
}

enum class ConflictResolution {
  REPLACE,
  KEEP_BOTH,
  SKIP,
}

object NameValidator {
  private val forbiddenChars = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
  private val windowsReserved = setOf(
    "CON", "PRN", "AUX", "NUL",
    "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
    "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
  )

  fun validateEntryName(rawName: String): ValidationResult {
    val trimmed = rawName.trim()
    if (trimmed.isEmpty()) {
      return ValidationResult.Invalid("Name cannot be empty.")
    }
    if (trimmed == "." || trimmed == ".." || trimmed.all { it == '.' }) {
      return ValidationResult.Invalid("Dot-only names ('.' or '..') are not allowed.")
    }
    if (trimmed.length > 255) {
      return ValidationResult.Invalid("Name must be 255 characters or fewer.")
    }
    for (ch in trimmed) {
      if (ch.code < 32 || ch in forbiddenChars) {
        return ValidationResult.Invalid("Name contains invalid character: ${if (ch.code < 32) "control char" else ch}")
      }
    }
    val upperBase = trimmed.substringBefore('.').uppercase()
    if (upperBase in windowsReserved) {
      return ValidationResult.Invalid("'$trimmed' is a reserved system name.")
    }
    return ValidationResult.Valid
  }

  fun validateProjectName(
    rawName: String,
    existingProjectNames: Collection<String>,
    ignoreCurrentName: String? = null,
  ): ValidationResult {
    when (val base = validateEntryName(rawName)) {
      is ValidationResult.Invalid -> return base
      ValidationResult.Valid -> Unit
    }
    val candidate = normalizeForCompare(rawName)
    val ignored = ignoreCurrentName?.let { normalizeForCompare(it) }
    val taken = existingProjectNames.map { normalizeForCompare(it) }.toSet()
    if (candidate in taken && candidate != ignored) {
      val clean = rawName.trim()
      val suggested = suggestUniqueProjectName(clean, existingProjectNames)
      return ValidationResult.Invalid(
        reason = "A project named '$clean' already exists.",
        suggestion = suggested,
      )
    }
    return ValidationResult.Valid
  }

  fun suggestUniqueProjectName(baseName: String, existingNames: Collection<String>): String {
    val taken = existingNames.map { normalizeForCompare(it) }.toSet()
    val cleanBase = baseName.trim().ifEmpty { "project" }
    var idx = 2
    while (true) {
      val candidate = "$cleanBase ($idx)"
      if (normalizeForCompare(candidate) !in taken) return candidate
      idx++
    }
  }

  fun validateUniqueEntryInFolder(
    candidateName: String,
    existingSiblingNames: Collection<String>,
    ignoreName: String? = null,
  ): ValidationResult {
    when (val base = validateEntryName(candidateName)) {
      is ValidationResult.Invalid -> return base
      ValidationResult.Valid -> Unit
    }
    val clean = candidateName.trim()
    val ignored = ignoreName?.trim()
    // Block exact collision (and cross-type file/folder collision because sibling names cover BOTH files and folders)
    val hasConflict = existingSiblingNames.any { sibling ->
      sibling != ignored && sibling == clean
    }
    if (hasConflict) {
      return ValidationResult.Invalid(
        reason = "'$clean' already exists in this folder.",
        suggestion = makeCopyName(clean, existingSiblingNames),
      )
    }
    return ValidationResult.Valid
  }

  fun makeCopyName(originalName: String, existingNames: Collection<String>): String {
    val dotIdx = originalName.lastIndexOf('.')
    val hasExt = dotIdx > 0
    val stem = if (hasExt) originalName.substring(0, dotIdx) else originalName
    val ext = if (hasExt) originalName.substring(dotIdx) else ""
    var idx = 1
    while (true) {
      val suffix = if (idx == 1) " copy" else " copy $idx"
      val candidate = "$stem$suffix$ext"
      if (candidate !in existingNames) return candidate
      idx++
    }
  }

  fun sanitizeFolderSlug(raw: String): String {
    val decomposed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFKC)
    val slug = decomposed.lowercase()
      .replace(Regex("[^a-z0-9._-]+"), "-")
      .trim('-', '.')
    return slug.ifEmpty { "project" }.take(40)
  }

  fun normalizeForCompare(name: String): String =
    Normalizer.normalize(name.trim(), Normalizer.Form.NFKC).lowercase()
}

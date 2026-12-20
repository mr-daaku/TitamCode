package com.example.terminal

/**
 * Sticky modifier state machine for touch Ctrl / Alt / Shift keys (Section 6.2 & 6.3, T11).
 * Tap once = LATCHED (applies to next character then resets).
 * Double-tap = LOCKED (stays active until tapped again).
 */
enum class StickyModifierState {
  OFF,
  LATCHED,
  LOCKED,
}

data class TerminalModifiers(
  val ctrl: StickyModifierState = StickyModifierState.OFF,
  val alt: StickyModifierState = StickyModifierState.OFF,
  val shift: StickyModifierState = StickyModifierState.OFF,
) {
  val ctrlActive: Boolean get() = ctrl != StickyModifierState.OFF
  val altActive: Boolean get() = alt != StickyModifierState.OFF
  val shiftActive: Boolean get() = shift != StickyModifierState.OFF

  fun toggleCtrl(doubleTap: Boolean = false): TerminalModifiers =
    copy(ctrl = nextState(ctrl, doubleTap))

  fun toggleAlt(doubleTap: Boolean = false): TerminalModifiers =
    copy(alt = nextState(alt, doubleTap))

  fun toggleShift(doubleTap: Boolean = false): TerminalModifiers =
    copy(shift = nextState(shift, doubleTap))

  fun consumeLatched(): TerminalModifiers = copy(
    ctrl = if (ctrl == StickyModifierState.LATCHED) StickyModifierState.OFF else ctrl,
    alt = if (alt == StickyModifierState.LATCHED) StickyModifierState.OFF else alt,
    shift = if (shift == StickyModifierState.LATCHED) StickyModifierState.OFF else shift,
  )

  private fun nextState(cur: StickyModifierState, doubleTap: Boolean): StickyModifierState = when {
    doubleTap && cur != StickyModifierState.LOCKED -> StickyModifierState.LOCKED
    cur == StickyModifierState.OFF -> StickyModifierState.LATCHED
    cur == StickyModifierState.LATCHED -> StickyModifierState.OFF
    else -> StickyModifierState.OFF
  }
}

enum class TitanInputType {
  INSERT_TEXT,
  INSERT_COMPOSITION_TEXT,
  COMPOSITION_END,
  DELETE_CONTENT_BACKWARD,
  DELETE_WORD_BACKWARD,
  DELETE_CONTENT_FORWARD,
  INSERT_LINE_BREAK,
  INSERT_PARAGRAPH,
}

/**
 * Clean interface separating terminal input handling (TitanInput) from rendering,
 * allowing future Plan B (native Termux TerminalView) swap-in (Section 6.3, F6).
 */
interface TerminalInput {
  fun attach(onEmitBytes: (String) -> Unit, onModifiersChanged: (TerminalModifiers) -> Unit = {})
  fun focus()
  fun setModifiers(modifiers: TerminalModifiers)
  fun dispatchInputEvent(type: TitanInputType, data: String? = null, timestampMs: Long = System.currentTimeMillis()): String?
  fun dispatchKeyDown(key: String, keyCode: Int = 0, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false, timestampMs: Long = System.currentTimeMillis()): String?
}

/**
 * Mandatory Android IME hardening layer (F6, Section 6.3, T08–T11):
 * - Phantom zero-width char (U+200B) so Android long-press backspace keeps repeating.
 * - inputType dispatch table (insertText, composition buffer, backspace, word-delete, enter).
 * - keyCode 229 & 50 ms deduplication window preventing double characters from keydown + input.
 * - Sticky Ctrl/Alt/Shift applied to soft-keyboard characters (Ctrl+c -> \x03).
 * - Hardware keyboard mapping (arrows, Home/End/PgUp/PgDn, F1–F12, Esc).
 */
class TitanInput(
  private val dedupWindowMs: Long = 50L,
) : TerminalInput {
  private var onEmit: ((String) -> Unit)? = null
  private var onModChanged: ((TerminalModifiers) -> Unit)? = null
  private var modifiers = TerminalModifiers()
  private var compositionBuffer = StringBuilder()
  private var lastHandledKeyDownMs = -10_000L
  private var lastHandledKeyDownText: String? = null

  /**
   * Exposed backing text containing the phantom U+200B sentinel so soft keyboards
   * always have a deletable character for repeated long-press backspace (T09).
   */
  var backingBuffer: String = PHANTOM_CHAR
    private set

  override fun attach(onEmitBytes: (String) -> Unit, onModifiersChanged: (TerminalModifiers) -> Unit) {
    onEmit = onEmitBytes
    onModChanged = onModifiersChanged
  }

  override fun focus() {
    resetBackingBuffer()
  }

  override fun setModifiers(modifiers: TerminalModifiers) {
    this.modifiers = modifiers
    onModChanged?.invoke(modifiers)
  }

  fun currentModifiers(): TerminalModifiers = modifiers

  fun resetBackingBuffer() {
    backingBuffer = PHANTOM_CHAR
  }

  /**
   * Processes a Compose/TextField value diff against the phantom-guarded backing buffer (T09).
   */
  fun handleTextBufferChange(newValue: String, timestampMs: Long = System.currentTimeMillis()): String? {
    if (newValue.isEmpty()) {
      // Phantom U+200B was deleted -> treat as Backspace and restore phantom!
      resetBackingBuffer()
      return dispatchInputEvent(TitanInputType.DELETE_CONTENT_BACKWARD, timestampMs = timestampMs)
    }
    if (newValue.contains('\n')) {
      val clean = newValue.replace(PHANTOM_CHAR, "").replace("\n", "")
      resetBackingBuffer()
      val out = buildString {
        if (clean.isNotEmpty()) append(dispatchInputEvent(TitanInputType.INSERT_TEXT, clean, timestampMs).orEmpty())
        append(dispatchInputEvent(TitanInputType.INSERT_LINE_BREAK, timestampMs = timestampMs).orEmpty())
      }
      return out.takeIf { it.isNotEmpty() }
    }
    val withoutPhantom = newValue.replace(PHANTOM_CHAR, "")
    resetBackingBuffer()
    if (withoutPhantom.isEmpty()) return null
    return dispatchInputEvent(TitanInputType.INSERT_TEXT, withoutPhantom, timestampMs)
  }

  override fun dispatchInputEvent(type: TitanInputType, data: String?, timestampMs: Long): String? {
    val emitted: String? = when (type) {
      TitanInputType.INSERT_TEXT -> {
        val text = data.orEmpty().replace(PHANTOM_CHAR, "")
        if (text.isEmpty()) return null
        // De-duplicate against a keydown handled within the last 50 ms (T10)
        if (lastHandledKeyDownText == text && (timestampMs - lastHandledKeyDownMs) in 0..dedupWindowMs) {
          return null
        }
        applyModifiersToText(text)
      }
      TitanInputType.INSERT_COMPOSITION_TEXT -> {
        compositionBuffer.clear()
        compositionBuffer.append(data.orEmpty().replace(PHANTOM_CHAR, ""))
        return null // wait for COMPOSITION_END so text is sent exactly once (T08)
      }
      TitanInputType.COMPOSITION_END -> {
        val finalText = (data ?: compositionBuffer.toString()).replace(PHANTOM_CHAR, "")
        compositionBuffer.clear()
        if (finalText.isEmpty()) return null
        applyModifiersToText(finalText)
      }
      TitanInputType.DELETE_CONTENT_BACKWARD -> "\u007f"
      TitanInputType.DELETE_WORD_BACKWARD -> "\u0017" // Ctrl+W
      TitanInputType.DELETE_CONTENT_FORWARD -> "\u001b[3~"
      TitanInputType.INSERT_LINE_BREAK, TitanInputType.INSERT_PARAGRAPH -> "\r"
    }
    if (emitted != null) onEmit?.invoke(emitted)
    return emitted
  }

  override fun dispatchKeyDown(
    key: String,
    keyCode: Int,
    ctrl: Boolean,
    alt: Boolean,
    shift: Boolean,
    timestampMs: Long,
  ): String? {
    // keyCode 229 is Android IME "process key"; defer to InputEvent so we never emit duplicates.
    if (keyCode == 229) return null

    val seq = when (key) {
      "Enter" -> "\r"
      "Backspace" -> "\u007f"
      "Delete" -> "\u001b[3~"
      "Tab" -> if (shift || modifiers.shiftActive) "\u001b[Z" else "\t"
      "Escape" -> "\u001b"
      "ArrowUp" -> "\u001b[A"
      "ArrowDown" -> "\u001b[B"
      "ArrowRight" -> "\u001b[C"
      "ArrowLeft" -> "\u001b[D"
      "Home" -> "\u001b[H"
      "End" -> "\u001b[F"
      "PageUp" -> "\u001b[5~"
      "PageDown" -> "\u001b[6~"
      "F1" -> "\u001bOP"
      "F2" -> "\u001bOQ"
      "F3" -> "\u001bOR"
      "F4" -> "\u001bOS"
      "F5" -> "\u001b[15~"
      "F6" -> "\u001b[17~"
      "F7" -> "\u001b[18~"
      "F8" -> "\u001b[19~"
      "F9" -> "\u001b[20~"
      "F10" -> "\u001b[21~"
      "F11" -> "\u001b[23~"
      "F12" -> "\u001b[24~"
      else -> {
        if (key.length == 1) {
          val effCtrl = ctrl || modifiers.ctrlActive
          val effAlt = alt || modifiers.altActive
          val effShift = shift || modifiers.shiftActive
          val out = encodeSingleChar(key[0], effCtrl, effAlt, effShift)
          if (modifiers.ctrl == StickyModifierState.LATCHED || modifiers.alt == StickyModifierState.LATCHED || modifiers.shift == StickyModifierState.LATCHED) {
            modifiers = modifiers.consumeLatched()
            onModChanged?.invoke(modifiers)
          }
          lastHandledKeyDownMs = timestampMs
          lastHandledKeyDownText = key
          onEmit?.invoke(out)
          return out
        }
        return null
      }
    }

    lastHandledKeyDownMs = timestampMs
    lastHandledKeyDownText = key
    onEmit?.invoke(seq)
    return seq
  }

  private fun applyModifiersToText(text: String): String {
    if (!modifiers.ctrlActive && !modifiers.altActive && !modifiers.shiftActive) return text
    val out = if (text.length == 1) {
      encodeSingleChar(text[0], modifiers.ctrlActive, modifiers.altActive, modifiers.shiftActive)
    } else {
      val c = encodeSingleChar(text[0], modifiers.ctrlActive, modifiers.altActive, modifiers.shiftActive)
      c + text.substring(1)
    }
    modifiers = modifiers.consumeLatched()
    onModChanged?.invoke(modifiers)
    return out
  }

  private fun encodeSingleChar(ch: Char, ctrl: Boolean, alt: Boolean, shift: Boolean): String {
    val c = if (shift && ch.isLetter()) ch.uppercaseChar() else ch
    val core = if (ctrl) {
      when {
        c.uppercaseChar() in 'A'..'Z' -> (c.uppercaseChar().code - 'A'.code + 1).toChar().toString()
        c == '[' -> "\u001b"
        c == '\\' -> "\u001c"
        c == ']' -> "\u001d"
        c == ' ' -> "\u0000"
        else -> c.toString()
      }
    } else {
      c.toString()
    }
    return if (alt) "\u001b$core" else core
  }

  /**
   * Formats arbitrary text as a bracketed paste sequence when terminal supports it (Section 6.2, T17).
   */
  fun formatPaste(text: String, bracketedPaste: Boolean): String {
    val normalized = text.replace("\r\n", "\r").replace("\n", "\r")
    return if (bracketedPaste) "\u001b[200~$normalized\u001b[201~" else normalized
  }

  companion object {
    const val PHANTOM_CHAR = "\u200B"
  }
}

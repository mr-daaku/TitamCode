package com.example.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.CodeFontId
import com.example.ui.theme.TitanThemeId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.titanDataStore by preferencesDataStore(name = "titancode_settings")

class SettingsRepository(private val context: Context) {
  private object Keys {
    val THEME_ID = stringPreferencesKey("theme_id")
    val FONT_SIZE = intPreferencesKey("font_size")
    val FONT_FAMILY = stringPreferencesKey("font_family")
    val TAB_SIZE = intPreferencesKey("tab_size")
    val WORD_WRAP = booleanPreferencesKey("word_wrap")
    val MINIMAP = booleanPreferencesKey("minimap")
    val AUTO_SAVE = booleanPreferencesKey("auto_save")
    val HAPTIC = booleanPreferencesKey("haptic")
    val TERMINAL_BACKEND = stringPreferencesKey("terminal_backend")
    val TERMINAL_WS_URL = stringPreferencesKey("terminal_ws_url")
    val TERMINAL_TOKEN = stringPreferencesKey("terminal_token")
    val RUN_MODE = stringPreferencesKey("run_mode")
    val RUNNER_TIMEOUT_SEC = intPreferencesKey("runner_timeout_sec")
    val ENV_VARS_JSON = stringPreferencesKey("env_vars_json")
  }

  val settingsFlow: Flow<TitanSettings> = context.titanDataStore.data.map { prefs ->
    decodeSettings(prefs)
  }

  private fun decodeSettings(prefs: Preferences): TitanSettings {
    val envMap = prefs[Keys.ENV_VARS_JSON]?.let { raw ->
      runCatching {
        val obj = JSONObject(raw)
        buildMap {
          val keys = obj.keys()
          while (keys.hasNext()) {
            val k = keys.next()
            put(k, obj.optString(k, ""))
          }
        }
      }.getOrDefault(emptyMap())
    } ?: emptyMap()

    return TitanSettings(
      themeId = prefs[Keys.THEME_ID]?.let { runCatching { TitanThemeId.valueOf(it) }.getOrNull() }
        ?: TitanThemeId.DARK_PLUS,
      fontSizeSp = (prefs[Keys.FONT_SIZE] ?: 14).coerceIn(10, 24),
      fontFamily = prefs[Keys.FONT_FAMILY]?.let { runCatching { CodeFontId.valueOf(it) }.getOrNull() }
        ?: CodeFontId.JETBRAINS_MONO,
      tabSize = (prefs[Keys.TAB_SIZE] ?: 2).let { if (it == 4) 4 else 2 },
      wordWrap = prefs[Keys.WORD_WRAP] ?: false,
      minimapEnabled = prefs[Keys.MINIMAP] ?: false,
      autoSave = prefs[Keys.AUTO_SAVE] ?: true,
      hapticFeedback = prefs[Keys.HAPTIC] ?: true,
      terminalBackend = prefs[Keys.TERMINAL_BACKEND]?.let {
        runCatching { TerminalBackendType.valueOf(it) }.getOrNull()
      } ?: TerminalBackendType.PTY_WEBSOCKET,
      terminalWsUrl = prefs[Keys.TERMINAL_WS_URL] ?: "ws://10.0.2.2:7070",
      terminalToken = prefs[Keys.TERMINAL_TOKEN] ?: "titancode-dev-token",
      runMode = prefs[Keys.RUN_MODE]?.let { runCatching { RunMode.valueOf(it) }.getOrNull() }
        ?: RunMode.AUTO,
      runnerTimeoutSec = (prefs[Keys.RUNNER_TIMEOUT_SEC] ?: 30).coerceIn(5, 300),
      envVars = envMap,
    )
  }

  suspend fun update(transform: (TitanSettings) -> TitanSettings) {
    context.titanDataStore.edit { prefs ->
      val current = decodeSettings(prefs)
      val next = transform(current)
      prefs[Keys.THEME_ID] = next.themeId.name
      prefs[Keys.FONT_SIZE] = next.fontSizeSp.coerceIn(10, 24)
      prefs[Keys.FONT_FAMILY] = next.fontFamily.name
      prefs[Keys.TAB_SIZE] = next.tabSize
      prefs[Keys.WORD_WRAP] = next.wordWrap
      prefs[Keys.MINIMAP] = next.minimapEnabled
      prefs[Keys.AUTO_SAVE] = next.autoSave
      prefs[Keys.HAPTIC] = next.hapticFeedback
      prefs[Keys.TERMINAL_BACKEND] = next.terminalBackend.name
      prefs[Keys.TERMINAL_WS_URL] = next.terminalWsUrl
      prefs[Keys.TERMINAL_TOKEN] = next.terminalToken
      prefs[Keys.RUN_MODE] = next.runMode.name
      prefs[Keys.RUNNER_TIMEOUT_SEC] = next.runnerTimeoutSec.coerceIn(5, 300)
      val envObj = JSONObject()
      next.envVars.forEach { (k, v) -> envObj.put(k, v) }
      prefs[Keys.ENV_VARS_JSON] = envObj.toString()
    }
  }
}

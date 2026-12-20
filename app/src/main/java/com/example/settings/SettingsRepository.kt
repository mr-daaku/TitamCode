package com.example.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.runtime.GuestShellProfile
import com.example.terminal.TerminalThemeId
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
    val DEFAULT_SHELL_PROFILE = stringPreferencesKey("default_shell_profile")
    val TERMINAL_THEME_ID = stringPreferencesKey("terminal_theme_id")
    val TERMINAL_FONT_SIZE = intPreferencesKey("terminal_font_size")
    val TERMINAL_SCROLLBACK = intPreferencesKey("terminal_scrollback")
    val SHOW_COMPOSE_BAR = booleanPreferencesKey("show_compose_bar")
    val KEYBOARD_COMPAT_MODE = booleanPreferencesKey("keyboard_compat_mode")
    val SHOW_REAL_LINUX_PATH = booleanPreferencesKey("show_real_linux_path")
    val KEEP_CPU_AWAKE = booleanPreferencesKey("keep_cpu_awake")
    val VOLUME_KEYS_AS_CTRL = booleanPreferencesKey("volume_keys_as_ctrl")
    val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
    val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    val WORKSPACE_NAV_POS = stringPreferencesKey("workspace_nav_pos")
    val SWIPE_WORKSPACE_TABS = booleanPreferencesKey("swipe_workspace_tabs")
    val LANDSCAPE_SPLIT_VIEW = booleanPreferencesKey("landscape_split_view")
    val PACKS_WIFI_ONLY = booleanPreferencesKey("packs_wifi_only")
    val PACKAGE_MIRROR_URL = stringPreferencesKey("package_mirror_url")
    val PIP_NO_CACHE_DIR = booleanPreferencesKey("pip_no_cache_dir")
    val CUSTOM_RUN_MAPPINGS_JSON = stringPreferencesKey("custom_run_mappings_json")
    val ENV_VARS_JSON = stringPreferencesKey("env_vars_json")
  }

  val settingsFlow: Flow<TitanSettings> = context.titanDataStore.data.map { prefs ->
    decodeSettings(prefs)
  }

  private fun decodeMap(raw: String?): Map<String, String> = raw?.let {
    runCatching {
      val obj = JSONObject(it)
      buildMap {
        val keys = obj.keys()
        while (keys.hasNext()) {
          val k = keys.next()
          put(k, obj.optString(k, ""))
        }
      }
    }.getOrDefault(emptyMap())
  } ?: emptyMap()

  private fun encodeMap(map: Map<String, String>): String {
    val obj = JSONObject()
    map.forEach { (k, v) -> obj.put(k, v) }
    return obj.toString()
  }

  private fun decodeSettings(prefs: Preferences): TitanSettings = TitanSettings(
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
    defaultShellProfile = prefs[Keys.DEFAULT_SHELL_PROFILE]?.let {
      runCatching { GuestShellProfile.valueOf(it) }.getOrNull()
    } ?: GuestShellProfile.POWERSHELL,
    terminalThemeId = prefs[Keys.TERMINAL_THEME_ID]?.let {
      runCatching { TerminalThemeId.valueOf(it) }.getOrNull()
    } ?: TerminalThemeId.CAMPBELL,
    terminalFontSizeSp = (prefs[Keys.TERMINAL_FONT_SIZE] ?: 13).coerceIn(8, 32),
    terminalScrollback = (prefs[Keys.TERMINAL_SCROLLBACK] ?: 10_000).coerceIn(1_000, 50_000),
    showComposeBar = prefs[Keys.SHOW_COMPOSE_BAR] ?: false,
    keyboardCompatMode = prefs[Keys.KEYBOARD_COMPAT_MODE] ?: false,
    showRealLinuxPath = prefs[Keys.SHOW_REAL_LINUX_PATH] ?: false,
    keepCpuAwake = prefs[Keys.KEEP_CPU_AWAKE] ?: true,
    volumeKeysAsCtrl = prefs[Keys.VOLUME_KEYS_AS_CTRL] ?: false,
    reduceMotion = prefs[Keys.REDUCE_MOTION] ?: false,
    onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
    workspaceNavPosition = prefs[Keys.WORKSPACE_NAV_POS]?.let {
      runCatching { WorkspaceNavPosition.valueOf(it) }.getOrNull()
    } ?: WorkspaceNavPosition.BOTTOM,
    swipeWorkspaceTabs = prefs[Keys.SWIPE_WORKSPACE_TABS] ?: true,
    landscapeSplitView = prefs[Keys.LANDSCAPE_SPLIT_VIEW] ?: true,
    downloadPacksWifiOnly = prefs[Keys.PACKS_WIFI_ONLY] ?: false,
    packageMirrorUrl = prefs[Keys.PACKAGE_MIRROR_URL] ?: "http://deb.debian.org/debian",
    pipNoCacheDir = prefs[Keys.PIP_NO_CACHE_DIR] ?: true,
    customRunMappings = decodeMap(prefs[Keys.CUSTOM_RUN_MAPPINGS_JSON]),
    envVars = decodeMap(prefs[Keys.ENV_VARS_JSON]),
  )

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
      prefs[Keys.DEFAULT_SHELL_PROFILE] = next.defaultShellProfile.name
      prefs[Keys.TERMINAL_THEME_ID] = next.terminalThemeId.name
      prefs[Keys.TERMINAL_FONT_SIZE] = next.terminalFontSizeSp.coerceIn(8, 32)
      prefs[Keys.TERMINAL_SCROLLBACK] = next.terminalScrollback.coerceIn(1_000, 50_000)
      prefs[Keys.SHOW_COMPOSE_BAR] = next.showComposeBar
      prefs[Keys.KEYBOARD_COMPAT_MODE] = next.keyboardCompatMode
      prefs[Keys.SHOW_REAL_LINUX_PATH] = next.showRealLinuxPath
      prefs[Keys.KEEP_CPU_AWAKE] = next.keepCpuAwake
      prefs[Keys.VOLUME_KEYS_AS_CTRL] = next.volumeKeysAsCtrl
      prefs[Keys.REDUCE_MOTION] = next.reduceMotion
      prefs[Keys.ONBOARDING_COMPLETED] = next.onboardingCompleted
      prefs[Keys.WORKSPACE_NAV_POS] = next.workspaceNavPosition.name
      prefs[Keys.SWIPE_WORKSPACE_TABS] = next.swipeWorkspaceTabs
      prefs[Keys.LANDSCAPE_SPLIT_VIEW] = next.landscapeSplitView
      prefs[Keys.PACKS_WIFI_ONLY] = next.downloadPacksWifiOnly
      prefs[Keys.PACKAGE_MIRROR_URL] = next.packageMirrorUrl
      prefs[Keys.PIP_NO_CACHE_DIR] = next.pipNoCacheDir
      prefs[Keys.CUSTOM_RUN_MAPPINGS_JSON] = encodeMap(next.customRunMappings)
      prefs[Keys.ENV_VARS_JSON] = encodeMap(next.envVars)
    }
  }
}

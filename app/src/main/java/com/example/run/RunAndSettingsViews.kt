package com.example.run

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.fs.CodeLanguage
import com.example.fs.EditorTab
import com.example.fs.FsNode
import com.example.runtime.GuestShellProfile
import com.example.settings.TitanSettings
import com.example.settings.WorkspaceNavPosition
import com.example.terminal.RunCommandMapper
import com.example.terminal.TerminalThemeId
import com.example.ui.theme.CodeFontId
import com.example.ui.theme.TitanBrandLogoMark
import com.example.ui.theme.TitanTheme
import com.example.ui.theme.TitanThemeId
import java.io.File

@Composable
fun RunSidebarView(
  activeTab: EditorTab?,
  nodes: List<FsNode>,
  customRunMappings: Map<String, String>,
  onRunActiveFile: () -> Unit,
  onRunHtml: (String) -> Unit,
  onOpenTerminal: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  val htmlFiles = nodes.filter { !it.isDirectory && it.language == CodeLanguage.HTML }
  val runCmd = activeTab?.let { RunCommandMapper.resolve(it.path, customRunMappings).command }

  Column(
    modifier = modifier.fillMaxSize().background(tokens.bgSidebar).verticalScroll(rememberScrollState()),
  ) {
    SectionHeader("RUN AND DEBUG")
    Column(modifier = Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      if (activeTab != null) {
        RunActionCard(
          title = "Run ${activeTab.name}",
          subtitle = runCmd ?: "Preview or open in Terminal",
          icon = Icons.Filled.PlayArrow,
          onClick = onRunActiveFile,
          tag = "run_active_file_btn",
        )
      }
      htmlFiles.forEach { htmlNode ->
        RunActionCard(
          title = "Preview ${htmlNode.name}",
          subtitle = "Local HTML/CSS/JS preview",
          icon = Icons.Filled.Public,
          onClick = { onRunHtml(htmlNode.path) },
          tag = "run_html_${htmlNode.name}",
        )
      }
      RunActionCard(
        title = "Open Linux Terminal",
        subtitle = "PowerShell 7 / Bash interactive PTY",
        icon = Icons.Filled.Terminal,
        onClick = onOpenTerminal,
        tag = "run_open_terminal_btn",
      )
    }
  }
}

@Composable
private fun RunActionCard(
  title: String,
  subtitle: String,
  icon: ImageVector,
  onClick: () -> Unit,
  tag: String,
) {
  val tokens = TitanTheme.tokens
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(6.dp))
      .background(tokens.bgInput)
      .border(1.dp, tokens.border, RoundedCornerShape(6.dp))
      .clickable(onClick = onClick)
      .padding(12.dp)
      .testTag(tag),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(icon, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(22.dp))
    Spacer(Modifier.width(10.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(title, color = tokens.fgActive, fontSize = 13.sp, fontWeight = FontWeight.Medium)
      Text(subtitle, color = tokens.fgMuted, fontSize = 11.sp)
    }
    Icon(Icons.Filled.PlayArrow, contentDescription = "Run", tint = tokens.ansiBrightGreen, modifier = Modifier.size(20.dp))
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlPreviewDialog(
  title: String,
  htmlContent: String,
  workspaceRoot: File,
  onConsoleLog: (String, String) -> Unit,
  onDismiss: () -> Unit,
) {
  val tokens = TitanTheme.tokens
  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier.fillMaxSize().padding(12.dp),
      shape = RoundedCornerShape(8.dp),
      color = tokens.bgEditor,
    ) {
      Column(modifier = Modifier.fillMaxSize()) {
        Row(
          modifier = Modifier.fillMaxWidth().background(tokens.bgTitleBar).padding(horizontal = 12.dp, vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Public, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(18.dp))
            Text("Preview: $title", color = tokens.fgActive, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
          }
          IconButton(onClick = onDismiss, modifier = Modifier.testTag("preview_close_btn")) {
            Icon(Icons.Filled.Close, contentDescription = "Close preview", tint = tokens.fg, modifier = Modifier.size(20.dp))
          }
        }
        AndroidView(
          factory = { context ->
            WebView(context).apply {
              settings.javaScriptEnabled = true
              settings.domStorageEnabled = true
              settings.allowFileAccess = true
              webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                  onConsoleLog("HTML:${msg.messageLevel().name}", msg.message())
                  return true
                }
              }
              loadDataWithBaseURL(workspaceRoot.toURI().toString(), htmlContent, "text/html", "utf-8", null)
            }
          },
          update = { webView ->
            webView.loadDataWithBaseURL(workspaceRoot.toURI().toString(), htmlContent, "text/html", "utf-8", null)
          },
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
  }
}

@Composable
fun LanguageManagerView(
  packs: List<LanguagePackInfo>,
  wifiOnly: Boolean,
  totalEstimatedMb: Int,
  onToggleWifiOnly: (Boolean) -> Unit,
  onInstallPack: (String) -> Unit,
  onRemovePack: (String) -> Unit,
  onImportTitanPack: () -> Unit,
  onExportTitanPack: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  var query by remember { mutableStateOf("") }
  val filtered = remember(packs, query) {
    val q = query.trim().lowercase()
    if (q.isEmpty()) packs else packs.filter {
      it.name.lowercase().contains(q) || it.id.lowercase().contains(q) ||
        it.category.lowercase().contains(q) || it.description.lowercase().contains(q)
    }
  }
  val grouped = remember(filtered) { filtered.groupBy { it.category } }

  Column(modifier = modifier.fillMaxSize().background(tokens.bgSidebar)) {
    SectionHeader("LANGUAGES & TOOLS (~$totalEstimatedMb MB)")

    // Search + offline pack controls
    Column(modifier = Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(6.dp))
          .background(tokens.bgInput)
          .border(1.dp, tokens.border, RoundedCornerShape(6.dp))
          .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = tokens.fgMuted, modifier = Modifier.size(16.dp))
        Box(modifier = Modifier.weight(1f)) {
          if (query.isEmpty()) Text("Search Node, Python, Rust, Go…", color = tokens.fgMuted, fontSize = 12.sp)
          BasicTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            cursorBrush = SolidColor(tokens.accent),
            textStyle = TextStyle(color = tokens.fg, fontSize = 12.sp),
            modifier = Modifier.fillMaxWidth().testTag("lang_search_input"),
          )
        }
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onImportTitanPack, modifier = Modifier.weight(1f).testTag("lang_import_pack_btn")) {
          Icon(Icons.Filled.Unarchive, null, modifier = Modifier.size(15.dp))
          Spacer(Modifier.width(4.dp))
          Text("Import .titanpack", fontSize = 11.sp)
        }
      }
      SettingsSwitchRow("Wi-Fi only installs", wifiOnly, onToggleWifiOnly)
    }

    HorizontalDivider(color = tokens.border, modifier = Modifier.padding(vertical = 6.dp))

    Column(
      modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      grouped.forEach { (category, items) ->
        Text(category.uppercase(), color = tokens.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp)
        items.forEach { pack ->
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(6.dp))
              .background(tokens.bgInput)
              .border(1.dp, tokens.border, RoundedCornerShape(6.dp))
              .padding(10.dp)
              .testTag("lang_card_${pack.id}"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Column(modifier = Modifier.weight(1f)) {
                Text("${pack.name} · v${pack.version}", color = tokens.fgActive, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(pack.estimatedSizeLabel, color = tokens.fgMuted, fontSize = 10.sp)
              }
              if (pack.installed) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  IconButton(onClick = { onExportTitanPack(pack.id) }) {
                    Icon(Icons.Filled.Archive, contentDescription = "Export .titanpack", tint = tokens.fgMuted, modifier = Modifier.size(16.dp))
                  }
                  if (pack.tier == PackTier.OPTIONAL) {
                    TextButton(onClick = { onRemovePack(pack.id) }) {
                      Text("Remove", color = tokens.error, fontSize = 11.sp)
                    }
                  } else {
                    Text("Preinstalled", color = tokens.ansiBrightGreen, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 6.dp))
                  }
                }
              } else {
                TextButton(
                  onClick = { onInstallPack(pack.id) },
                  modifier = Modifier.testTag("lang_install_${pack.id}"),
                ) {
                  Text("Install", color = tokens.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
              }
            }
            Text(pack.description, color = tokens.fgMuted, fontSize = 11.sp)
          }
        }
        Spacer(Modifier.height(4.dp))
      }
      Spacer(Modifier.height(16.dp))
    }
  }
}

@Composable
fun SettingsSidebarView(
  settings: TitanSettings,
  activeProjectName: String?,
  projectEnvVars: Map<String, String>,
  onUpdateSettings: ((TitanSettings) -> TitanSettings) -> Unit,
  onUpdateProjectEnvVars: (Map<String, String>) -> Unit,
  onOpenDoctor: () -> Unit,
  onOpenLanguages: () -> Unit,
  onImportThemeJson: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  var envKey by remember { mutableStateOf("") }
  var envVal by remember { mutableStateOf("") }
  var showEnvValues by remember { mutableStateOf(false) }

  Column(
    modifier = modifier.fillMaxSize().background(tokens.bgSidebar).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
  ) {
    SectionHeader("SETTINGS")

    Column(modifier = Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      // Appearance
      SubHeader("Appearance")
      ChipRow(
        options = TitanThemeId.entries.map { it to it.displayName },
        selected = settings.themeId,
        onSelect = { tid -> onUpdateSettings { it.copy(themeId = tid) } },
      )
      SettingsSwitchRow("Reduce motion", settings.reduceMotion) { v -> onUpdateSettings { it.copy(reduceMotion = v) } }
      ChipRow(
        options = WorkspaceNavPosition.entries.map { it to "Nav: ${it.label}" },
        selected = settings.workspaceNavPosition,
        onSelect = { pos -> onUpdateSettings { it.copy(workspaceNavPosition = pos) } },
      )

      HorizontalDivider(color = tokens.border)
      SubHeader("Editor")
      Text("Font size: ${settings.fontSizeSp} sp", color = tokens.fg, fontSize = 12.sp)
      Slider(
        value = settings.fontSizeSp.toFloat(),
        onValueChange = { v -> onUpdateSettings { it.copy(fontSizeSp = v.toInt()) } },
        valueRange = 10f..24f,
        colors = SliderDefaults.colors(thumbColor = tokens.accent, activeTrackColor = tokens.accent),
      )
      ChipRow(
        options = CodeFontId.entries.map { it to it.label },
        selected = settings.fontFamily,
        onSelect = { f -> onUpdateSettings { it.copy(fontFamily = f) } },
      )
      SettingsSwitchRow("Word wrap", settings.wordWrap) { v -> onUpdateSettings { it.copy(wordWrap = v) } }
      SettingsSwitchRow("Auto-save", settings.autoSave) { v -> onUpdateSettings { it.copy(autoSave = v) } }
      SettingsSwitchRow("Minimap", settings.minimapEnabled) { v -> onUpdateSettings { it.copy(minimapEnabled = v) } }

      HorizontalDivider(color = tokens.border)
      SubHeader("Terminal (Real Linux PTY)")
      ChipRow(
        options = listOf(GuestShellProfile.POWERSHELL, GuestShellProfile.BASH).map { it to it.shortLabel },
        selected = settings.defaultShellProfile,
        onSelect = { p -> onUpdateSettings { it.copy(defaultShellProfile = p) } },
      )
      ChipRow(
        options = TerminalThemeId.entries.map { it to it.displayName },
        selected = settings.terminalThemeId,
        onSelect = { t -> onUpdateSettings { it.copy(terminalThemeId = t) } },
      )
      OutlinedButton(onClick = onImportThemeJson, modifier = Modifier.fillMaxWidth()) {
        Text("Import Windows Terminal JSON theme", fontSize = 11.sp)
      }
      SettingsSwitchRow("Optional Compose bar (off by default)", settings.showComposeBar) { v ->
        onUpdateSettings { it.copy(showComposeBar = v) }
      }
      SettingsSwitchRow("Keyboard compatibility mode", settings.keyboardCompatMode) { v ->
        onUpdateSettings { it.copy(keyboardCompatMode = v) }
      }
      SettingsSwitchRow("Show real Linux path in prompt", settings.showRealLinuxPath) { v ->
        onUpdateSettings { it.copy(showRealLinuxPath = v) }
      }
      SettingsSwitchRow("Keep CPU awake (wake lock)", settings.keepCpuAwake) { v ->
        onUpdateSettings { it.copy(keepCpuAwake = v) }
      }
      SettingsSwitchRow("Volume keys as Ctrl", settings.volumeKeysAsCtrl) { v ->
        onUpdateSettings { it.copy(volumeKeysAsCtrl = v) }
      }

      HorizontalDivider(color = tokens.border)
      SubHeader("Packages & Mirror")
      Text("Debian mirror URL:", color = tokens.fgMuted, fontSize = 11.sp)
      BasicTextField(
        value = settings.packageMirrorUrl,
        onValueChange = { u -> onUpdateSettings { it.copy(packageMirrorUrl = u) } },
        singleLine = true,
        cursorBrush = SolidColor(tokens.accent),
        textStyle = TextStyle(color = tokens.fg, fontSize = 12.sp),
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(4.dp))
          .background(tokens.bgInput)
          .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
          .padding(8.dp),
      )
      SettingsSwitchRow("pip --no-cache-dir", settings.pipNoCacheDir) { v -> onUpdateSettings { it.copy(pipNoCacheDir = v) } }
      OutlinedButton(onClick = onOpenLanguages, modifier = Modifier.fillMaxWidth()) {
        Text("Open Languages & Tools", fontSize = 12.sp)
      }

      HorizontalDivider(color = tokens.border)
      SubHeader("Runtime & Doctor")
      OutlinedButton(onClick = onOpenDoctor, modifier = Modifier.fillMaxWidth().testTag("settings_open_doctor_btn")) {
        Icon(Icons.Filled.HealthAndSafety, null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text("Open Runtime Doctor & Keep Alive Guide", fontSize = 12.sp)
      }

      HorizontalDivider(color = tokens.border)
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        SubHeader(if (activeProjectName != null) "Env Vars ($activeProjectName)" else "Global Env Vars")
        IconButton(onClick = { showEnvValues = !showEnvValues }) {
          Icon(
            if (showEnvValues) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
            contentDescription = if (showEnvValues) "Mask values" else "Show values",
            tint = tokens.fgMuted,
            modifier = Modifier.size(16.dp),
          )
        }
      }
      val activeEnv = if (activeProjectName != null) projectEnvVars else settings.envVars
      activeEnv.forEach { (k, v) ->
        Row(
          modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(tokens.bgInput).padding(horizontal = 8.dp, vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("$k = ${if (showEnvValues) v else "••••••"}", color = tokens.fg, fontSize = 11.sp, modifier = Modifier.weight(1f))
          IconButton(onClick = {
            val updated = activeEnv - k
            if (activeProjectName != null) onUpdateProjectEnvVars(updated) else onUpdateSettings { it.copy(envVars = updated) }
          }) {
            Icon(Icons.Filled.Delete, contentDescription = "Remove $k", tint = tokens.error, modifier = Modifier.size(15.dp))
          }
        }
      }
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
          value = envKey,
          onValueChange = { envKey = it },
          singleLine = true,
          cursorBrush = SolidColor(tokens.accent),
          textStyle = TextStyle(color = tokens.fg, fontSize = 11.sp),
          modifier = Modifier.weight(1f).clip(RoundedCornerShape(4.dp)).background(tokens.bgInput).padding(6.dp),
        )
        BasicTextField(
          value = envVal,
          onValueChange = { envVal = it },
          singleLine = true,
          cursorBrush = SolidColor(tokens.accent),
          textStyle = TextStyle(color = tokens.fg, fontSize = 11.sp),
          modifier = Modifier.weight(1f).clip(RoundedCornerShape(4.dp)).background(tokens.bgInput).padding(6.dp),
        )
        IconButton(onClick = {
          val k = envKey.trim()
          if (k.isNotEmpty()) {
            val updated = activeEnv + (k to envVal)
            if (activeProjectName != null) onUpdateProjectEnvVars(updated) else onUpdateSettings { it.copy(envVars = updated) }
            envKey = ""; envVal = ""
          }
        }) {
          Icon(Icons.Filled.Add, contentDescription = "Add env var", tint = tokens.accent, modifier = Modifier.size(18.dp))
        }
      }

      HorizontalDivider(color = tokens.border)
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TitanBrandLogoMark(size = 32.dp)
        Column {
          Text("TitanCode v${BuildConfig.TITAN_VERSION}", color = tokens.fgActive, fontSize = 13.sp, fontWeight = FontWeight.Bold)
          Text("Real Linux PTY terminal · Debian 13 · Offline-first", color = tokens.fgMuted, fontSize = 11.sp)
        }
      }
    }
  }
}

@Composable
private fun SectionHeader(text: String) {
  Text(
    text = text,
    color = TitanTheme.tokens.fgMuted,
    fontSize = 11.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 0.8.sp,
    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
  )
}

@Composable
private fun SubHeader(text: String) {
  Text(text, color = TitanTheme.tokens.fgActive, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun SettingsSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
  val tokens = TitanTheme.tokens
  Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, color = tokens.fg, fontSize = 12.sp, modifier = Modifier.weight(1f))
    Switch(
      checked = checked,
      onCheckedChange = onChange,
      colors = SwitchDefaults.colors(checkedThumbColor = tokens.fgStatusBar, checkedTrackColor = tokens.accent),
    )
  }
}

@Composable
private fun <T> ChipRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
  val tokens = TitanTheme.tokens
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    options.forEach { (value, label) ->
      val active = value == selected
      Box(
        modifier = Modifier
          .weight(1f)
          .clip(RoundedCornerShape(4.dp))
          .background(if (active) tokens.accent else tokens.bgInput)
          .border(1.dp, if (active) tokens.accent else tokens.border, RoundedCornerShape(4.dp))
          .clickable { onSelect(value) }
          .padding(horizontal = 6.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(label, color = if (active) tokens.fgStatusBar else tokens.fg, fontSize = 10.sp, maxLines = 1)
      }
    }
  }
}

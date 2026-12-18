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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Javascript
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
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
import com.example.fs.FileTypeCatalog
import com.example.fs.FsNode
import com.example.settings.RunMode
import com.example.settings.TerminalBackendType
import com.example.settings.TitanSettings
import com.example.settings.TitanShellProfile
import com.example.settings.WorkspaceNavPosition
import com.example.terminal.PtyWebSocketBackend
import com.example.ui.theme.CodeFontId
import com.example.ui.theme.TitanBrandLogoMark
import com.example.ui.theme.TitanTheme
import com.example.ui.theme.TitanThemeId
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun RunSidebarView(
  activeTab: EditorTab?,
  nodes: List<FsNode>,
  onRunActiveFile: () -> Unit,
  onRunHtml: (String) -> Unit,
  onOpenTerminal: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  val htmlFiles = nodes.filter { !it.isDirectory && it.language == CodeLanguage.HTML }

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(tokens.bgSidebar)
      .verticalScroll(rememberScrollState()),
  ) {
    Text(
      text = "RUN AND DEBUG",
      color = tokens.fgMuted,
      fontSize = 11.sp,
      fontWeight = FontWeight.SemiBold,
      letterSpacing = 0.8.sp,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
    )

    Column(modifier = Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      if (activeTab != null) {
        RunActionCard(
          title = "Run ${activeTab.name}",
          subtitle = "Execute ${activeTab.language.displayName} in sandbox or Terminal",
          icon = Icons.Filled.Javascript,
          onClick = onRunActiveFile,
          tag = "run_active_js_btn",
        )
      }

      htmlFiles.forEach { htmlNode ->
        RunActionCard(
          title = "Preview ${htmlNode.name}",
          subtitle = "Launch interactive in-app HTML/CSS/JS preview",
          icon = Icons.Filled.Public,
          onClick = { onRunHtml(htmlNode.path) },
          tag = "run_html_${htmlNode.name}",
        )
      }

      RunActionCard(
        title = "Open TitanShell Terminal",
        subtitle = "PowerShell / Bash offline shell + Remote PTY",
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
  icon: androidx.compose.ui.graphics.vector.ImageVector,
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
    Icon(icon, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(24.dp))
    Spacer(modifier = Modifier.width(12.dp))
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
          modifier = Modifier
            .fillMaxWidth()
            .background(tokens.bgTitleBar)
            .padding(horizontal = 12.dp, vertical = 4.dp),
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
              val baseUrl = workspaceRoot.toURI().toString()
              loadDataWithBaseURL(baseUrl, htmlContent, "text/html", "utf-8", null)
            }
          },
          update = { webView ->
            val baseUrl = workspaceRoot.toURI().toString()
            webView.loadDataWithBaseURL(baseUrl, htmlContent, "text/html", "utf-8", null)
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
  totalStorageBytes: Long,
  onToggleWifiOnly: (Boolean) -> Unit,
  onInstallPack: (String) -> Unit,
  onRemovePack: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  Column(
    modifier = modifier
      .fillMaxSize()
      .background(tokens.bgSidebar)
      .verticalScroll(rememberScrollState())
      .padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column {
        Text("LANGUAGE PACKS", color = tokens.fgMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
        Text("Cached storage: ${FileTypeCatalog.formatSize(totalStorageBytes)}", color = tokens.accent, fontSize = 11.sp)
      }
      Icon(Icons.Filled.Extension, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(20.dp))
    }

    SettingToggleRow("Wi-Fi only downloads", wifiOnly, onToggleWifiOnly)
    HorizontalDivider(color = tokens.border, thickness = 1.dp)

    PackTier.entries.forEach { tier ->
      val group = packs.filter { it.tier == tier }
      if (group.isNotEmpty()) {
        Text(tier.label, color = tokens.fgActive, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        group.forEach { pack ->
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(6.dp))
              .background(tokens.bgInput)
              .border(1.dp, tokens.border, RoundedCornerShape(6.dp))
              .padding(10.dp)
              .testTag("lang_pack_${pack.id}"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("${pack.name} · v${pack.version}", color = tokens.fgActive, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(
                  text = when {
                    pack.tier == PackTier.BUILTIN -> "Built-in · Offline ready"
                    pack.tier == PackTier.REMOTE_ONLY -> "Remote PTY only · Needs server"
                    pack.installed -> "Installed (${FileTypeCatalog.formatSize(pack.installedBytes)})"
                    else -> "${pack.estimatedSizeLabel} · Offline WASM pack"
                  },
                  color = tokens.fgMuted,
                  fontSize = 10.sp,
                )
              }

              when (pack.tier) {
                PackTier.BUILTIN -> {
                  Text("Built-in", color = tokens.ansiBrightGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                PackTier.REMOTE_ONLY -> {
                  Box(
                    modifier = Modifier
                      .clip(RoundedCornerShape(4.dp))
                      .background(tokens.warning.copy(alpha = 0.16f))
                      .padding(horizontal = 6.dp, vertical = 3.dp),
                  ) {
                    Text("needs server", color = tokens.warning, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                  }
                }
                PackTier.DOWNLOADABLE -> {
                  if (pack.progress != null) {
                    Text("${(pack.progress * 100).toInt()}%", color = tokens.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                  } else if (pack.installed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                      if (pack.updateAvailable) {
                        Box(
                          modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(4.dp))
                            .background(tokens.accent)
                            .clickable { onInstallPack(pack.id) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) { Text("Update", color = tokens.fgStatusBar, fontSize = 10.sp) }
                      }
                      Box(
                        modifier = Modifier
                          .minimumInteractiveComponentSize()
                          .clip(RoundedCornerShape(4.dp))
                          .background(tokens.error.copy(alpha = 0.18f))
                          .clickable { onRemovePack(pack.id) }
                          .padding(horizontal = 8.dp, vertical = 4.dp),
                      ) { Text("Remove", color = tokens.error, fontSize = 10.sp, fontWeight = FontWeight.SemiBold) }
                    }
                  } else {
                    Row(
                      modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(4.dp))
                        .background(tokens.accent)
                        .clickable { onInstallPack(pack.id) }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                      Icon(Icons.Filled.CloudDownload, null, tint = tokens.fgStatusBar, modifier = Modifier.size(13.dp))
                      Text("Install", color = tokens.fgStatusBar, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                  }
                }
              }
            }

            if (pack.progress != null) {
              LinearProgressIndicator(
                progress = { pack.progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = tokens.accent,
              )
            }
            if (!pack.error.isNullOrBlank()) {
              Text(pack.error, color = tokens.error, fontSize = 10.sp)
            }
          }
        }
      }
    }
  }
}

@Composable
fun SettingsSidebarView(
  settings: TitanSettings,
  activeProjectName: String?,
  projectEnvVars: Map<String, String>,
  languagePacks: List<LanguagePackInfo>,
  packsStorageBytes: Long,
  onUpdateSettings: ((TitanSettings) -> TitanSettings) -> Unit,
  onUpdateProjectEnvVars: (Map<String, String>) -> Unit,
  onInstallLanguagePack: (String) -> Unit,
  onRemoveLanguagePack: (String) -> Unit,
  onReconnectTerminals: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  val scope = rememberCoroutineScope()
  var sectionTab by remember { mutableStateOf("GENERAL") } // GENERAL, LANGUAGES
  var testingConn by remember { mutableStateOf(false) }
  var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
  var changelogOpen by remember { mutableStateOf(false) }

  var newEnvKey by remember { mutableStateOf("") }
  var newEnvVal by remember { mutableStateOf("") }
  var revealedEnvKeys by remember { mutableStateOf(setOf<String>()) }

  Column(modifier = modifier.fillMaxSize().background(tokens.bgSidebar)) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "SETTINGS",
        color = tokens.fgMuted,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
      )
      Text(
        text = "v${BuildConfig.TITAN_VERSION}",
        color = tokens.accent,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      listOf("GENERAL" to "General & Terminal", "LANGUAGES" to "Languages").forEach { (id, label) ->
        val sel = sectionTab == id
        Box(
          modifier = Modifier
            .weight(1f)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(4.dp))
            .background(if (sel) tokens.accent else tokens.bgInput)
            .clickable { sectionTab = id }
            .padding(vertical = 8.dp)
            .testTag("settings_subtab_$id"),
          contentAlignment = Alignment.Center,
        ) {
          Text(label, color = if (sel) tokens.fgStatusBar else tokens.fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
      }
    }

    HorizontalDivider(color = tokens.border, thickness = 1.dp, modifier = Modifier.padding(top = 6.dp))

    if (sectionTab == "LANGUAGES") {
      LanguageManagerView(
        packs = languagePacks,
        wifiOnly = settings.downloadPacksWifiOnly,
        totalStorageBytes = packsStorageBytes,
        onToggleWifiOnly = { v -> onUpdateSettings { it.copy(downloadPacksWifiOnly = v) } },
        onInstallPack = onInstallLanguagePack,
        onRemovePack = onRemoveLanguagePack,
      )
    } else {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .verticalScroll(rememberScrollState())
          .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        // Workspace Navigation (Codebase / Terminal)
        SettingSectionLabel("Workspace Tabs Position (Codebase / Terminal)")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          WorkspaceNavPosition.entries.forEach { pos ->
            Box(
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(4.dp))
                .background(if (settings.workspaceNavPosition == pos) tokens.accent else tokens.bgInput)
                .clickable { onUpdateSettings { it.copy(workspaceNavPosition = pos) } }
                .padding(vertical = 8.dp)
                .testTag("setting_nav_pos_${pos.name}"),
              contentAlignment = Alignment.Center,
            ) {
              Text(pos.label, color = if (settings.workspaceNavPosition == pos) tokens.fgStatusBar else tokens.fg, fontSize = 12.sp)
            }
          }
        }
        SettingToggleRow("Swipe between Codebase & Terminal", settings.swipeWorkspaceTabs) { v ->
          onUpdateSettings { it.copy(swipeWorkspaceTabs = v) }
        }
        SettingToggleRow("Split View on landscape/tablet", settings.landscapeSplitView) { v ->
          onUpdateSettings { it.copy(landscapeSplitView = v) }
        }

        HorizontalDivider(color = tokens.border, thickness = 1.dp)

        // Theme & Fonts
        SettingSectionLabel("Color Theme")
        TitanThemeId.entries.forEach { theme ->
          SelectableOptionRow(
            label = theme.displayName,
            selected = settings.themeId == theme,
            onClick = { onUpdateSettings { it.copy(themeId = theme) } },
            tag = "setting_theme_${theme.name}",
          )
        }

        SettingSectionLabel("Editor Font Family")
        CodeFontId.entries.forEach { font ->
          SelectableOptionRow(
            label = font.label,
            selected = settings.fontFamily == font,
            onClick = { onUpdateSettings { it.copy(fontFamily = font) } },
            tag = "setting_font_${font.name}",
          )
        }

        SettingSectionLabel("Font Size: ${settings.fontSizeSp} sp")
        Slider(
          value = settings.fontSizeSp.toFloat(),
          onValueChange = { v -> onUpdateSettings { it.copy(fontSizeSp = v.toInt().coerceIn(10, 24)) } },
          valueRange = 10f..24f,
          steps = 13,
          colors = SliderDefaults.colors(thumbColor = tokens.accent, activeTrackColor = tokens.accent),
        )

        SettingSectionLabel("Tab Size")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(2, 4).forEach { size ->
            Box(
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(4.dp))
                .background(if (settings.tabSize == size) tokens.accent else tokens.bgInput)
                .clickable { onUpdateSettings { it.copy(tabSize = size) } }
                .padding(vertical = 8.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text("$size Spaces", color = if (settings.tabSize == size) tokens.fgStatusBar else tokens.fg, fontSize = 12.sp)
            }
          }
        }

        SettingToggleRow("Word Wrap", settings.wordWrap) { v -> onUpdateSettings { it.copy(wordWrap = v) } }
        SettingToggleRow("Minimap", settings.minimapEnabled) { v -> onUpdateSettings { it.copy(minimapEnabled = v) } }
        SettingToggleRow("Auto Save", settings.autoSave) { v -> onUpdateSettings { it.copy(autoSave = v) } }
        SettingToggleRow("Haptic Feedback", settings.hapticFeedback) { v -> onUpdateSettings { it.copy(hapticFeedback = v) } }

        HorizontalDivider(color = tokens.border, thickness = 1.dp)

        // Run & Timeout
        SettingSectionLabel("Run with")
        RunMode.entries.forEach { mode ->
          SelectableOptionRow(
            label = mode.label,
            selected = settings.runMode == mode,
            onClick = { onUpdateSettings { it.copy(runMode = mode) } },
            tag = "setting_run_mode_${mode.name}",
          )
        }
        SettingSectionLabel("Runner Timeout: ${settings.runnerTimeoutSec}s")
        Slider(
          value = settings.runnerTimeoutSec.toFloat(),
          onValueChange = { v -> onUpdateSettings { it.copy(runnerTimeoutSec = v.toInt().coerceIn(5, 120)) } },
          valueRange = 5f..120f,
          colors = SliderDefaults.colors(thumbColor = tokens.accent, activeTrackColor = tokens.accent),
        )

        HorizontalDivider(color = tokens.border, thickness = 1.dp)

        // Per-Project Environment Variables (masked locally)
        SettingSectionLabel(
          if (activeProjectName != null) "Environment Variables ($activeProjectName)"
          else "Default Environment Variables (process.env)"
        )
        val envSource = if (activeProjectName != null) projectEnvVars else settings.envVars
        if (envSource.isEmpty()) {
          Text("No variables configured. Stored locally and masked by default.", color = tokens.fgMuted, fontSize = 11.sp)
        } else {
          envSource.entries.forEach { (k, v) ->
            val revealed = k in revealedEnvKeys
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(tokens.bgInput)
                .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(k, color = tokens.tokVariable, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Text(if (revealed) v else "••••••••", color = tokens.fgMuted, fontSize = 11.sp)
              }
              IconButton(
                onClick = { revealedEnvKeys = if (revealed) revealedEnvKeys - k else revealedEnvKeys + k },
              ) {
                Icon(
                  imageVector = if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                  contentDescription = if (revealed) "Hide value" else "Show value",
                  tint = tokens.fgMuted,
                  modifier = Modifier.size(16.dp),
                )
              }
              IconButton(
                onClick = {
                  if (activeProjectName != null) {
                    onUpdateProjectEnvVars(projectEnvVars - k)
                  } else {
                    onUpdateSettings { s -> s.copy(envVars = s.envVars - k) }
                  }
                },
              ) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete $k", tint = tokens.error, modifier = Modifier.size(16.dp))
              }
            }
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          Box(modifier = Modifier.weight(1f)) {
            SettingsTextInput(value = newEnvKey, placeholder = "KEY", onValueChange = { newEnvKey = it })
          }
          Box(modifier = Modifier.weight(1f)) {
            SettingsTextInput(value = newEnvVal, placeholder = "VALUE", onValueChange = { newEnvVal = it })
          }
          IconButton(
            onClick = {
              val k = newEnvKey.trim()
              if (k.isNotEmpty()) {
                if (activeProjectName != null) {
                  onUpdateProjectEnvVars(projectEnvVars + (k to newEnvVal))
                } else {
                  onUpdateSettings { s -> s.copy(envVars = s.envVars + (k to newEnvVal)) }
                }
                newEnvKey = ""
                newEnvVal = ""
              }
            },
            modifier = Modifier.testTag("settings_add_env_btn"),
          ) {
            Icon(Icons.Filled.Add, contentDescription = "Add environment variable", tint = tokens.accent, modifier = Modifier.size(20.dp))
          }
        }

        HorizontalDivider(color = tokens.border, thickness = 1.dp)

        // TitanShell & Terminal Backends
        SettingSectionLabel("Terminal Backend")
        TerminalBackendType.entries.forEach { backend ->
          SelectableOptionRow(
            label = "${backend.label} (${backend.badge})",
            selected = settings.terminalBackend == backend,
            onClick = { onUpdateSettings { it.copy(terminalBackend = backend) } },
            tag = "setting_backend_${backend.name}",
          )
        }

        SettingSectionLabel("TitanShell Profile")
        TitanShellProfile.entries.forEach { profile ->
          SelectableOptionRow(
            label = profile.label,
            selected = settings.shellProfile == profile,
            onClick = { onUpdateSettings { it.copy(shellProfile = profile) } },
            tag = "setting_shell_profile_${profile.name}",
          )
        }
        SettingToggleRow("PowerShell Blue Theme (#012456)", settings.powerShellBlueTheme) { v ->
          onUpdateSettings { it.copy(powerShellBlueTheme = v) }
        }
        SettingToggleRow("Show Terminal Input Bar", settings.showTerminalCommandBar) { v ->
          onUpdateSettings { it.copy(showTerminalCommandBar = v) }
        }

        SettingSectionLabel("PTY WebSocket Endpoint")
        SettingsTextInput(
          value = settings.terminalWsUrl,
          placeholder = "wss://host:7070 or ws://10.0.2.2:7070",
          onValueChange = { url -> onUpdateSettings { it.copy(terminalWsUrl = url) } },
        )

        SettingSectionLabel("PTY Auth Token")
        SettingsTextInput(
          value = settings.terminalToken,
          placeholder = "Bearer token",
          onValueChange = { tok -> onUpdateSettings { it.copy(terminalToken = tok) } },
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          Box(
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(4.dp))
              .background(tokens.bgInput)
              .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
              .clickable(enabled = !testingConn) {
                testingConn = true
                testResult = null
                scope.launch {
                  val res = PtyWebSocketBackend.testConnection(settings.terminalWsUrl, settings.terminalToken)
                  testResult = res
                  testingConn = false
                }
              }
              .padding(vertical = 10.dp)
              .testTag("settings_test_connection"),
            contentAlignment = Alignment.Center,
          ) {
            Text(if (testingConn) "Testing..." else "Test connection", color = tokens.fg, fontSize = 12.sp, fontWeight = FontWeight.Medium)
          }

          Box(
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(4.dp))
              .background(tokens.accent)
              .clickable(onClick = onReconnectTerminals)
              .padding(vertical = 10.dp)
              .testTag("settings_apply_terminal"),
            contentAlignment = Alignment.Center,
          ) {
            Text("Apply & Reconnect", color = tokens.fgStatusBar, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
          }
        }

        testResult?.let { (ok, msg) ->
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
              modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (ok) tokens.ansiBrightGreen else tokens.error),
            )
            Text(msg, color = if (ok) tokens.ansiBrightGreen else tokens.error, fontSize = 11.sp)
          }
        }

        HorizontalDivider(color = tokens.border, thickness = 1.dp)

        // About TitanCode with {t:} logo, commit hash, and CHANGELOG modal trigger
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(tokens.bgInput)
            .border(1.dp, tokens.border, RoundedCornerShape(6.dp))
            .padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TitanBrandLogoMark(size = 34.dp)
            Column {
              Text("TitanCode v${BuildConfig.TITAN_VERSION}", color = tokens.fgActive, fontSize = 14.sp, fontWeight = FontWeight.Bold)
              Text("Build ${BuildConfig.VERSION_CODE} · Commit ${BuildConfig.GIT_COMMIT}", color = tokens.fgMuted, fontSize = 11.sp)
            }
          }
          Text("Build date: ${BuildConfig.BUILD_DATE}", color = tokens.fgMuted, fontSize = 11.sp)
          Box(
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(4.dp))
              .background(tokens.accent.copy(alpha = 0.16f))
              .border(1.dp, tokens.accent, RoundedCornerShape(4.dp))
              .clickable { changelogOpen = true }
              .padding(horizontal = 10.dp, vertical = 6.dp)
              .testTag("about_changelog_btn"),
          ) {
            Text("View CHANGELOG", color = tokens.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
          }
        }
      }
    }
  }

  if (changelogOpen) {
    AlertDialog(
      onDismissRequest = { changelogOpen = false },
      containerColor = tokens.bgSidebar,
      title = { Text("TitanCode Changelog", color = tokens.fgActive, fontSize = 16.sp) },
      text = {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("v0.1.3 (Current)", color = tokens.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
          Text(
            "• Emulated Node.js event loop in NodeRunner: stays alive for pending fetch/XHR, timers (setTimeout/setInterval/setImmediate), async fs/fs.promises I/O, active readline interfaces, and unawaited async calls.\n" +
              "• Added unhandledrejection & worker error listeners reporting user code errors with 'Error: ...' and exit code 1.\n" +
              "• Fixed start()/stop() generation race so the Stop button cancels running scripts reliably with exit code 130.",
            color = tokens.fg,
            fontSize = 12.sp,
          )
          Text("v0.1.2", color = tokens.fgActive, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
          Text(
            "• Fixed 'payload is not defined' in Node runner + user vs internal error attribution with Report Issue copy.\n" +
              "• Added TitanShell offline terminal with PowerShell & Bash profiles, pipes, redirects, git, npm, python/packs.\n" +
              "• Added Desktop project manager with Blank (0 files), Templates, ZIP unwrap import, Git clone, sort & timestamps.\n" +
              "• Redesigned workspace with 2 main tabs (Codebase / Terminal), swipe & split view, enhanced Explorer & .env masking.\n" +
              "• Added Language Pack Manager and {t:} brand logo + adaptive monochrome icon.",
            color = tokens.fgMuted,
            fontSize = 11.sp,
          )
          Text("v0.1.1", color = tokens.fgActive, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
          Text("• Added CJS/ESM NodeRunner shims, readline stdin bar, Stop button, and PTY test connection.", color = tokens.fgMuted, fontSize = 11.sp)
          Text("v0.1.0", color = tokens.fgActive, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
          Text("• Initial VS Code-inspired Android IDE release.", color = tokens.fgMuted, fontSize = 11.sp)
        }
      },
      confirmButton = {
        TextButton(onClick = { changelogOpen = false }) { Text("Close", color = tokens.accent) }
      },
    )
  }
}

@Composable
private fun SettingSectionLabel(text: String) {
  Text(text, color = TitanTheme.tokens.fgActive, fontSize = 12.sp, fontWeight = FontWeight.Medium)
}

@Composable
private fun SelectableOptionRow(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  tag: String,
) {
  val tokens = TitanTheme.tokens
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .minimumInteractiveComponentSize()
      .clip(RoundedCornerShape(4.dp))
      .background(if (selected) tokens.bgSelection.copy(alpha = 0.45f) else tokens.bgInput)
      .border(1.dp, if (selected) tokens.accent else tokens.border, RoundedCornerShape(4.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 10.dp, vertical = 8.dp)
      .testTag(tag),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(label, color = if (selected) tokens.fgActive else tokens.fg, fontSize = 12.sp, modifier = Modifier.weight(1f))
    if (selected) {
      Text("Active", color = tokens.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
  }
}

@Composable
private fun SettingToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
  val tokens = TitanTheme.tokens
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(label, color = tokens.fg, fontSize = 13.sp)
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      colors = SwitchDefaults.colors(checkedThumbColor = tokens.fgStatusBar, checkedTrackColor = tokens.accent),
    )
  }
}

@Composable
private fun SettingsTextInput(value: String, placeholder: String, onValueChange: (String) -> Unit) {
  val tokens = TitanTheme.tokens
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .height(38.dp)
      .clip(RoundedCornerShape(4.dp))
      .background(tokens.bgInput)
      .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
      .padding(horizontal = 10.dp),
    contentAlignment = Alignment.CenterStart,
  ) {
    if (value.isEmpty()) Text(placeholder, color = tokens.fgMuted, fontSize = 12.sp)
    BasicTextField(
      value = value,
      onValueChange = onValueChange,
      singleLine = true,
      cursorBrush = SolidColor(tokens.accent),
      textStyle = TextStyle(color = tokens.fg, fontSize = 12.sp),
      modifier = Modifier.fillMaxWidth(),
    )
  }
}

package com.example.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.runtime.DoctorReport
import com.example.runtime.InstallProgress
import com.example.runtime.PhantomProcessGuide
import com.example.runtime.RuntimeState
import com.example.ui.theme.TitanBrandLogoMark
import com.example.ui.theme.TitanTheme

/**
 * Visible full-screen progress overlay shown when the bundled Debian rootfs extracts automatically
 * on first launch (or upgrade from an unbundled APK).
 */
@Composable
fun RuntimeInstallOverlay(
  progress: InstallProgress,
  installLogs: List<String>,
  onOpenDoctor: () -> Unit,
  onCancel: () -> Unit,
) {
  val tokens = TitanTheme.tokens
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(tokens.bgEditor.copy(alpha = 0.96f))
      .statusBarsPadding()
      .navigationBarsPadding()
      .padding(horizontal = 24.dp, vertical = 20.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .background(tokens.bgSidebar)
        .border(1.dp, tokens.border, RoundedCornerShape(12.dp))
        .padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        TitanBrandLogoMark(size = 36.dp)
        Column {
          Text("Setting up Debian 13 runtime", color = tokens.fgActive, fontSize = 17.sp, fontWeight = FontWeight.Bold)
          Text(progress.phase, color = tokens.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
      }

      LinearProgressIndicator(
        progress = { progress.fraction },
        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
        color = tokens.accent,
        trackColor = tokens.bgInput,
      )

      val etaText = progress.etaSeconds?.let { " · ETA ${it}s" } ?: ""
      val entriesText = if (progress.entriesCompleted > 0) " · ${progress.entriesCompleted} files" else ""
      Text(
        "${progress.bytesExtracted / (1024 * 1024)} MB / ${progress.totalBytes / (1024 * 1024)} MB$entriesText$etaText",
        color = tokens.fgActive,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
      )
      Text(
        progress.currentFile,
        color = tokens.fgMuted,
        fontSize = 11.sp,
        fontFamily = FontFamily.Monospace,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )

      if (installLogs.isNotEmpty()) {
        InstallLogConsole(lines = installLogs.takeLast(8), maxHeightDp = 120)
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedButton(
          onClick = onOpenDoctor,
          modifier = Modifier.weight(1f).testTag("install_overlay_doctor_btn"),
        ) {
          Text("Details & Logs", fontSize = 12.sp)
        }
        OutlinedButton(
          onClick = onCancel,
          colors = ButtonDefaults.outlinedButtonColors(contentColor = tokens.error),
          modifier = Modifier.weight(1f).testTag("install_overlay_cancel_btn"),
        ) {
          Text("Cancel", fontSize = 12.sp)
        }
      }
    }
  }
}

@Composable
fun OnboardingScreen(
  runtimeState: RuntimeState,
  phantomGuide: PhantomProcessGuide,
  onStartInstall: () -> Unit,
  onCancelInstall: () -> Unit,
  onRequestNotifications: () -> Unit,
  onOpenBatterySettings: () -> Unit,
  onComplete: () -> Unit,
) {
  val tokens = TitanTheme.tokens
  var step by remember { mutableIntStateOf(0) }
  val stepLabels = listOf("Welcome", "Runtime", "Permissions", "Keep Alive", "Ready")

  Column(
    modifier = Modifier
      .fillMaxSize()
      .background(tokens.bgEditor)
      .statusBarsPadding()
      .navigationBarsPadding()
      .padding(horizontal = 20.dp, vertical = 16.dp),
    verticalArrangement = Arrangement.SpaceBetween,
  ) {
    // Top bar with skip
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        stepLabels.forEachIndexed { idx, _ ->
          Box(
            modifier = Modifier
              .width(if (idx == step) 22.dp else 8.dp)
              .height(6.dp)
              .clip(RoundedCornerShape(3.dp))
              .background(if (idx <= step) tokens.accent else tokens.border),
          )
        }
      }
      TextButton(onClick = onComplete, modifier = Modifier.testTag("onboarding_skip_btn")) {
        Text("Skip", color = tokens.fgMuted, fontSize = 13.sp)
      }
    }

    // Center content
    Column(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth()
        .verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.Center,
      horizontalAlignment = Alignment.Start,
    ) {
      when (step) {
        0 -> {
          TitanBrandLogoMark(size = 56.dp)
          Spacer(Modifier.height(16.dp))
          Text(
            "TitanCode v${BuildConfig.TITAN_VERSION}",
            color = tokens.fgActive,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
          )
          Spacer(Modifier.height(8.dp))
          Text(
            "Real Linux terminal + Windows PowerShell 7 UX + mobile code editor — running on-device with no remote server required.",
            color = tokens.fgMuted,
            fontSize = 14.sp,
            lineHeight = 20.sp,
          )
          Spacer(Modifier.height(16.dp))
          InfoCard("Inline Terminal", "Type directly at the prompt with PowerShell 7 or Bash, real ANSI themes, and sticky Ctrl/Alt/Shift keys.")
          Spacer(Modifier.height(8.dp))
          InfoCard("Real Toolchains", "Manage Node.js, Python, Go, Rust, GCC, Java, and 14 more tools offline via titan CLI or Language Manager.")
        }

        1 -> {
          Icon(Icons.Filled.Terminal, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(40.dp))
          Spacer(Modifier.height(12.dp))
          Text("Linux Runtime Setup", color = tokens.fgActive, fontSize = 22.sp, fontWeight = FontWeight.Bold)
          Spacer(Modifier.height(8.dp))
          when (runtimeState) {
            is RuntimeState.Installed -> {
              InfoCard("Installed", "Debian runtime v${runtimeState.metadata.rootfsVersion} is ready.")
            }
            is RuntimeState.Installing -> {
              val p = runtimeState.progress
              Text(p.phase, color = tokens.fgActive, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
              Spacer(Modifier.height(6.dp))
              LinearProgressIndicator(progress = { p.fraction }, modifier = Modifier.fillMaxWidth(), color = tokens.accent)
              Spacer(Modifier.height(6.dp))
              val etaText = p.etaSeconds?.let { " · ETA ${it}s" } ?: ""
              Text(
                "${p.bytesExtracted / (1024 * 1024)} MB / ${p.totalBytes / (1024 * 1024)} MB$etaText",
                color = tokens.fgMuted,
                fontSize = 12.sp,
              )
              Spacer(Modifier.height(10.dp))
              OutlinedButton(onClick = onCancelInstall) { Text("Cancel") }
            }
            is RuntimeState.Failed -> {
              InfoCard("Setup failed", "${runtimeState.message}\n${runtimeState.advice}", isWarning = true)
              Spacer(Modifier.height(10.dp))
              Button(onClick = onStartInstall) {
                Text(if (runtimeState.canResume) "Resume setup" else "Retry setup")
              }
            }
            is RuntimeState.NotInstalled -> {
              Text(
                "A bundled Debian 13 (trixie) arm64 rootfs was detected in this APK. Tap Install to extract it atomically.",
                color = tokens.fgMuted,
                fontSize = 13.sp,
              )
              Spacer(Modifier.height(12.dp))
              Button(onClick = onStartInstall, modifier = Modifier.testTag("onboarding_install_btn")) {
                Text("Install Linux Runtime")
              }
            }
            is RuntimeState.MissingArtifacts -> {
              InfoCard(
                title = "No rootfs bundled in this build",
                body = "This APK does not include prebuilt libproot.so / Debian rootfs artifacts (see scripts/build-native.sh & scripts/build-rootfs.sh). You can continue in Limited mode to use the editor, projects, and diagnostics.",
                isWarning = true,
              )
            }
          }
        }

        2 -> {
          Icon(Icons.Filled.Notifications, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(40.dp))
          Spacer(Modifier.height(12.dp))
          Text("Helpful Permissions", color = tokens.fgActive, fontSize = 22.sp, fontWeight = FontWeight.Bold)
          Spacer(Modifier.height(8.dp))
          Text(
            "Both permissions are optional and only used to keep background terminal sessions alive reliably.",
            color = tokens.fgMuted,
            fontSize = 13.sp,
          )
          Spacer(Modifier.height(14.dp))
          if (Build.VERSION.SDK_INT >= 33) {
            InfoCard("Notifications (Android 13+)", "Shows 'TitanCode terminal · N sessions' with a Stop all button.")
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onRequestNotifications, modifier = Modifier.fillMaxWidth()) {
              Text("Allow notifications")
            }
            Spacer(Modifier.height(14.dp))
          }
          InfoCard("Battery Optimization", "Exclude TitanCode so long builds and dev servers keep running with the screen off.")
          Spacer(Modifier.height(8.dp))
          OutlinedButton(onClick = onOpenBatterySettings, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.BatteryAlert, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Open battery settings")
          }
        }

        3 -> {
          Icon(Icons.Filled.HealthAndSafety, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(40.dp))
          Spacer(Modifier.height(12.dp))
          Text("Keep Terminal Alive", color = tokens.fgActive, fontSize = 22.sp, fontWeight = FontWeight.Bold)
          Spacer(Modifier.height(6.dp))
          Text(phantomGuide.androidLabel, color = tokens.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
          Spacer(Modifier.height(8.dp))
          Text(phantomGuide.summary, color = tokens.fgMuted, fontSize = 13.sp)
          Spacer(Modifier.height(10.dp))
          phantomGuide.steps.forEachIndexed { i, s ->
            Text("${i + 1}. $s", color = tokens.fg, fontSize = 12.sp, modifier = Modifier.padding(vertical = 3.dp))
          }
          if (!phantomGuide.adbCommand.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            CopyCodeBlock(label = "ADB fix command", code = phantomGuide.adbCommand)
          }
        }

        else -> {
          Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color(0xFF16C60C), modifier = Modifier.size(44.dp))
          Spacer(Modifier.height(12.dp))
          Text("You're all set", color = tokens.fgActive, fontSize = 24.sp, fontWeight = FontWeight.Bold)
          Spacer(Modifier.height(8.dp))
          Text(
            "Open a project from Desktop, tap Terminal to launch PowerShell or Bash, or open Runtime Doctor anytime if something needs attention.",
            color = tokens.fgMuted,
            fontSize = 14.sp,
          )
        }
      }
    }

    // Bottom navigation buttons
    Row(
      modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      if (step > 0) {
        TextButton(onClick = { step-- }) { Text("Back", color = tokens.fgMuted) }
      } else {
        Spacer(Modifier.width(1.dp))
      }
      if (step < stepLabels.lastIndex) {
        Button(
          onClick = { step++ },
          colors = ButtonDefaults.buttonColors(containerColor = tokens.accent),
          modifier = Modifier.testTag("onboarding_next_btn"),
        ) {
          Text("Next", color = Color.White)
        }
      } else {
        Button(
          onClick = onComplete,
          colors = ButtonDefaults.buttonColors(containerColor = tokens.accent),
          modifier = Modifier.testTag("onboarding_done_btn"),
        ) {
          Text("Get Started", color = Color.White)
        }
      }
    }
  }
}

@Composable
fun DoctorScreenDialog(
  report: DoctorReport,
  runtimeState: RuntimeState,
  installLogs: List<String>,
  envKeys: List<String>,
  onRefresh: () -> Unit,
  onInstallRuntimeNow: () -> Unit,
  onCancelInstall: () -> Unit,
  onGetFullInstallLog: () -> String,
  onRepairRuntime: () -> Unit,
  onResetRuntime: () -> Unit,
  onShowToast: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  val tokens = TitanTheme.tokens
  val clipboard = LocalClipboardManager.current
  var confirmResetOpen by remember { mutableStateOf(false) }
  var resetTyped by remember { mutableStateOf("") }
  val isInstalling = runtimeState is RuntimeState.Installing

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.92f),
      shape = RoundedCornerShape(10.dp),
      color = tokens.bgSidebar,
    ) {
      Column(modifier = Modifier.fillMaxSize()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .background(tokens.bgTitleBar)
            .padding(horizontal = 14.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.HealthAndSafety, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(20.dp))
            Text("Runtime Doctor", color = tokens.fgActive, fontSize = 15.sp, fontWeight = FontWeight.Bold)
          }
          Row {
            IconButton(onClick = onRefresh, modifier = Modifier.testTag("doctor_refresh_btn")) {
              Icon(Icons.Filled.Refresh, contentDescription = "Re-run diagnostics", tint = tokens.fg, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("doctor_close_btn")) {
              Icon(Icons.Filled.Close, contentDescription = "Close doctor", tint = tokens.fg, modifier = Modifier.size(18.dp))
            }
          }
        }

        Column(
          modifier = Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          // Summary grid
          InfoCard(
            title = "Environment",
            body = buildString {
              appendLine("App: TitanCode v${report.appVersion}")
              appendLine("ABI: ${report.deviceAbi} (64-bit: ${report.supported64Bit}) · SDK ${report.androidSdk}")
              appendLine("Page size: ${report.pageSizeBytes / 1024} KB · Free space: ${report.freeSpaceMb} MB")
              appendLine("libtitanpty.so: ${if (report.ptyLibLoaded) "loaded" else "missing"} · libproot.so: ${if (report.prootBundled) "bundled" else "missing"}")
              appendLine("Bundled rootfs: ${report.bundledRootfsInfo}")
              appendLine("Rootfs: ${if (report.rootfsInstalled) "installed (${report.rootfsVersion})" else "not installed"}")
              appendLine("Seccomp disabled: ${report.noSeccompMode} · pwsh: ${if (report.pwshAvailable) "available" else "fallback to bash"}")
              append("DNS: ${if (report.dnsServers.isEmpty()) "none (${report.dnsWarning ?: "offline"})" else report.dnsServers.joinToString(", ")}")
            },
          )

          // Live install progress or primary "Install runtime now" action
          if (runtimeState is RuntimeState.Installing) {
            val p = runtimeState.progress
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(tokens.bgInput)
                .border(1.dp, tokens.accent.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                .padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(p.phase, color = tokens.fgActive, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
              LinearProgressIndicator(progress = { p.fraction }, modifier = Modifier.fillMaxWidth(), color = tokens.accent)
              val etaText = p.etaSeconds?.let { " · ETA ${it}s" } ?: ""
              val filesText = if (p.entriesCompleted > 0) " · ${p.entriesCompleted} files" else ""
              Text(
                "${p.bytesExtracted / (1024 * 1024)} MB / ${p.totalBytes / (1024 * 1024)} MB$filesText$etaText",
                color = tokens.fgMuted,
                fontSize = 11.sp,
              )
              Text(p.currentFile, color = tokens.fgMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
              OutlinedButton(
                onClick = onCancelInstall,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = tokens.error),
                modifier = Modifier.fillMaxWidth().testTag("doctor_cancel_install_btn"),
              ) {
                Text("Cancel install", fontSize = 12.sp)
              }
            }
          } else if (!report.rootfsInstalled) {
            Button(
              onClick = onInstallRuntimeNow,
              colors = ButtonDefaults.buttonColors(containerColor = tokens.accent),
              modifier = Modifier.fillMaxWidth().testTag("doctor_install_now_btn"),
            ) {
              Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
              Spacer(Modifier.width(6.dp))
              Text("Install runtime now", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
          }

          if (!report.lastInstallError.isNullOrBlank()) {
            InfoCard("Last install error", report.lastInstallError, isWarning = true)
          }

          if (!report.lastProotError.isNullOrBlank()) {
            InfoCard("Last proot error", report.lastProotError, isWarning = true)
          }

          // Checks
          Text("Self-test checks", color = tokens.fgActive, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
          report.checks.forEach { check ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(tokens.bgInput)
                .border(1.dp, if (check.passed) Color(0xFF16C60C).copy(alpha = 0.4f) else tokens.error.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                .padding(10.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = if (check.passed) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                contentDescription = if (check.passed) "Passed" else "Failed",
                tint = if (check.passed) Color(0xFF16C60C) else tokens.error,
                modifier = Modifier.size(18.dp),
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(check.label, color = tokens.fgActive, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(check.output, color = tokens.fgMuted, fontSize = 11.sp)
                if (!check.passed && !check.advice.isNullOrBlank()) {
                  Text("Fix: ${check.advice}", color = Color(0xFFF9F1A5), fontSize = 11.sp)
                }
              }
            }
          }

          // Live install log console
          HorizontalDivider(color = tokens.border)
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Install log", color = tokens.fgActive, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            OutlinedButton(
              onClick = {
                clipboard.setText(AnnotatedString(onGetFullInstallLog()))
                onShowToast("Copied full runtime install log")
              },
              modifier = Modifier.testTag("doctor_copy_log_btn"),
            ) {
              Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
              Spacer(Modifier.width(4.dp))
              Text("Copy log", fontSize = 12.sp)
            }
          }
          InstallLogConsole(
            lines = if (installLogs.isEmpty()) listOf("(No install log entries yet)") else installLogs,
            maxHeightDp = 180,
          )

          // Phantom process guide
          HorizontalDivider(color = tokens.border)
          Text("Keep terminal alive (${report.phantomGuide.androidLabel})", color = tokens.fgActive, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
          Text(report.phantomGuide.summary, color = tokens.fgMuted, fontSize = 12.sp)
          report.phantomGuide.steps.forEachIndexed { idx, step ->
            Text("${idx + 1}. $step", color = tokens.fg, fontSize = 11.sp)
          }
          report.phantomGuide.adbCommand?.let { CopyCodeBlock("ADB command", it) }
          report.phantomGuide.verifyCommand?.let { CopyCodeBlock("Verify command", it) }

          // Actions
          HorizontalDivider(color = tokens.border)
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = {
                clipboard.setText(AnnotatedString(report.toRedactedText(envKeys)))
                onShowToast("Copied redacted Doctor report")
              },
              modifier = Modifier.weight(1f).testTag("doctor_copy_report_btn"),
            ) {
              Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(Modifier.width(4.dp))
              Text("Copy report", fontSize = 12.sp)
            }
            OutlinedButton(
              enabled = !isInstalling,
              onClick = onRepairRuntime,
              modifier = Modifier.weight(1f).testTag("doctor_repair_btn"),
            ) {
              Text("Repair", fontSize = 12.sp)
            }
          }
          OutlinedButton(
            enabled = !isInstalling,
            onClick = { resetTyped = ""; confirmResetOpen = true },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = tokens.error),
            modifier = Modifier.fillMaxWidth().testTag("doctor_reset_btn"),
          ) {
            Icon(Icons.Filled.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Reset Runtime", fontSize = 12.sp)
          }

          // Licenses
          HorizontalDivider(color = tokens.border)
          InfoCard(
            title = "Open-source Licenses",
            body = "PRoot — GPL-2.0 (source: github.com/proot-me/proot)\n" +
              "Apache Commons Compress — Apache-2.0\n" +
              "XZ for Java (Tukaani) — Public Domain / 0BSD\n" +
              "Debian 13 (trixie) & PowerShell 7 — see THIRD-PARTY-NOTICES.md",
          )
        }
      }
    }
  }

  if (confirmResetOpen) {
    AlertDialog(
      onDismissRequest = { confirmResetOpen = false },
      containerColor = tokens.bgSidebar,
      title = { Text("Reset Linux runtime?", color = tokens.error, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            "This deletes the extracted Debian rootfs (your projects stay safe). Type RESET to confirm.",
            color = tokens.fgMuted,
            fontSize = 12.sp,
          )
          OutlinedTextField(
            value = resetTyped,
            onValueChange = { resetTyped = it },
            singleLine = true,
            label = { Text("Type RESET") },
            modifier = Modifier.testTag("doctor_reset_confirm_input"),
          )
        }
      },
      confirmButton = {
        TextButton(
          enabled = resetTyped.trim() == "RESET",
          onClick = { confirmResetOpen = false; onResetRuntime() },
        ) {
          Text("Reset", color = if (resetTyped.trim() == "RESET") tokens.error else tokens.fgMuted)
        }
      },
      dismissButton = {
        TextButton(onClick = { confirmResetOpen = false }) { Text("Cancel", color = tokens.fgMuted) }
      },
    )
  }
}

@Composable
private fun InstallLogConsole(lines: List<String>, maxHeightDp: Int) {
  val tokens = TitanTheme.tokens
  val vScroll = rememberScrollState()
  val hScroll = rememberScrollState()
  LaunchedEffect(lines.size) {
    vScroll.animateScrollTo(vScroll.maxValue)
  }
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 64.dp, max = maxHeightDp.dp)
      .clip(RoundedCornerShape(6.dp))
      .background(Color(0xFF101010))
      .border(1.dp, tokens.border, RoundedCornerShape(6.dp))
      .padding(8.dp)
      .verticalScroll(vScroll)
      .horizontalScroll(hScroll),
  ) {
    Text(
      text = lines.joinToString("\n"),
      color = Color(0xFFCCCCCC),
      fontSize = 10.sp,
      lineHeight = 14.sp,
      fontFamily = FontFamily.Monospace,
    )
  }
}

@Composable
private fun InfoCard(title: String, body: String, isWarning: Boolean = false) {
  val tokens = TitanTheme.tokens
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(8.dp))
      .background(if (isWarning) Color(0xFF3A2914) else tokens.bgInput)
      .border(1.dp, if (isWarning) Color(0xFFC19C00) else tokens.border, RoundedCornerShape(8.dp))
      .padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      if (isWarning) {
        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = Color(0xFFF9F1A5), modifier = Modifier.size(16.dp))
      }
      Text(title, color = if (isWarning) Color(0xFFF9F1A5) else tokens.fgActive, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
    Text(body, color = tokens.fgMuted, fontSize = 11.sp, lineHeight = 16.sp)
  }
}

@Composable
private fun CopyCodeBlock(label: String, code: String) {
  val tokens = TitanTheme.tokens
  val clipboard = LocalClipboardManager.current
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(6.dp))
      .background(Color(0xFF141414))
      .border(1.dp, tokens.border, RoundedCornerShape(6.dp))
      .padding(8.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
      Text(label, color = tokens.fgMuted, fontSize = 10.sp)
      Text(
        "Copy",
        color = tokens.accent,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clickable { clipboard.setText(AnnotatedString(code)) },
      )
    }
    Text(code, color = Color(0xFFD4D4D4), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
  }
}

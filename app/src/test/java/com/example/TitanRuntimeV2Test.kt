package com.example

import androidx.compose.ui.graphics.Color
import com.example.run.LanguagePackManager
import com.example.run.TitanPackArchive
import com.example.runtime.ByteRingBuffer
import com.example.runtime.DoctorReport
import com.example.runtime.GuestShellProfile
import com.example.runtime.ProotCommandBuilder
import com.example.runtime.ProotLaunchSpec
import com.example.runtime.PtyFlowController
import com.example.runtime.RuntimeDoctor
import com.example.runtime.RuntimeInstaller
import com.example.runtime.SelfTestCheck
import com.example.runtime.SystemFilesGenerator
import com.example.terminal.RunCommandMapper
import com.example.terminal.StickyModifierState
import com.example.terminal.TerminalModifiers
import com.example.terminal.TerminalThemeId
import com.example.terminal.TerminalThemes
import com.example.terminal.TitanInput
import com.example.terminal.TitanInputType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Executable automated verification suite for TitanCode v0.2.0 (T01–T11, T16, T18–T22, T25, T31–T32, T40, T52).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TitanRuntimeV2Test {

  @Test // T03: atomic metadata & checkpoint persistence
  fun t03_runtimeInstallerPersistsMetadataCleanly() {
    val dir = Files.createTempDirectory("titan_meta_test").toFile()
    try {
      val installer = RuntimeInstaller(context = null, rootfsParentDir = dir)
      val meta = com.example.runtime.RuntimeMetadata(
        rootfsVersion = "0.2.0",
        sha256 = "abc123",
        installedAt = 123456L,
        noSeccomp = true,
        pwshAvailable = false,
      )
      installer.saveMetadata(meta)
      val loaded = installer.readMetadata()
      assertEquals("0.2.0", loaded?.rootfsVersion)
      assertEquals(true, loaded?.noSeccomp)
      assertEquals(false, loaded?.pwshAvailable)
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test // T04 + T25: ProotCommandBuilder quoting, forbidden binds, no LD_PRELOAD, linked overlays
  fun t04_t25_prootCommandBuilderSafetyAndOverlays() {
    val spec = ProotLaunchSpec(
      prootBinary = "/data/lib/libproot.so",
      loaderBinary = "/data/lib/libproot-loader.so",
      rootfsDir = "/data/rootfs/debian",
      tmpDir = "/data/cache/proot-tmp",
      projectHostDir = "/storage/emulated/0/My Project \$1;id",
      projectGuestName = "My Project \$1;id",
      profile = GuestShellProfile.BASH,
      overlayBaseDir = "/data/files/overlays/proj_1",
      noSeccomp = true,
      userEnvVars = mapOf("LD_PRELOAD" to "/evil.so", "MY_KEY" to "value"),
    )
    val cmd = ProotCommandBuilder.build(spec)
    assertFalse("LD_PRELOAD must be stripped", cmd.env.containsKey("LD_PRELOAD"))
    assertFalse("LD_PRELOAD must not enter guest env", cmd.argv.any { it.startsWith("LD_PRELOAD=") })
    assertEquals("1", cmd.env["PROOT_NO_SECCOMP"])
    assertTrue("MY_KEY must be passed to guest /usr/bin/env -i", cmd.argv.contains("MY_KEY=value"))
    assertFalse("User env vars must not leak to host proot env", cmd.env.containsKey("MY_KEY"))
    assertTrue(cmd.argv.contains("/data/lib/libproot.so"))
    // Overlay binds redirect node_modules, .venv, target, build, dist, .cache (T25)
    assertTrue(cmd.argv.any { it.contains("overlays/proj_1/node_modules:") })
    assertTrue(cmd.argv.any { it.contains("overlays/proj_1/.venv:") })
    assertTrue(cmd.argv.any { it.contains("overlays/proj_1/target:") })
    assertTrue(cmd.argv.any { it.contains("overlays/proj_1/.cache:") })
    assertTrue(ProotCommandBuilder.posixQuote("a b'c\$d").startsWith("'"))
  }

  @Test // T05: resolv.conf uses Android DNS without hardcoded public DNS
  fun t05_resolvConfNoHardcodedPublicDns() {
    val emptyRes = SystemFilesGenerator.buildResolvConf(emptyList())
    assertTrue(emptyRes.hasWarning)
    assertFalse(emptyRes.content.contains("8.8.8.8"))
    assertFalse(emptyRes.content.contains("1.1.1.1"))

    val validRes = SystemFilesGenerator.buildResolvConf(listOf("192.168.1.1", "fd00::1"))
    assertFalse(validRes.hasWarning)
    assertTrue(validRes.content.contains("nameserver 192.168.1.1"))
    assertTrue(validRes.content.contains("nameserver fd00::1"))
  }

  @Test // T06 + T07: flow control 50 MB throughput & 2 MB ring buffer wraparound
  fun t06_t07_flowControlAndRingBufferWraparound() {
    val ring = ByteRingBuffer(capacity = 16)
    ring.append("0123456789".toByteArray())
    ring.append("ABCDEFGHJK".toByteArray()) // wraps past 16 bytes
    assertEquals(16, ring.size())
    assertEquals("456789ABCDEFGHJK", ring.snapshotUtf8())

    val flow = PtyFlowController(maxUnackedBytes = 1024L * 1024L, maxChunkBytes = 64 * 1024)
    val chunk = ByteArray(64 * 1024)
    val targetBytes = 50L * 1024L * 1024L
    val emittedSeqs = java.util.concurrent.LinkedBlockingQueue<Pair<Long, Int>>()
    val ackedTotal = AtomicLong(0)
    val pool = Executors.newSingleThreadExecutor()
    val consumer = pool.submit {
      while (ackedTotal.get() < targetBytes) {
        val (seq, size) = emittedSeqs.take()
        flow.ack(seq)
        ackedTotal.addAndGet(size.toLong())
      }
    }
    var produced = 0L
    while (produced < targetBytes) {
      val (seq, out) = flow.nextChunk(chunk)
      emittedSeqs.put(seq to out.size)
      produced += out.size
    }
    consumer.get()
    pool.shutdownNow()
    assertEquals(targetBytes, produced)
    assertEquals(0L, flow.unacked())
  }

  @Test // T08–T11: TitanInput phantom U+200B, dedup, sticky Ctrl/Alt/Shift
  fun t08_to_t11_titanInputImeHardening() {
    val emitted = mutableListOf<String>()
    val input = TitanInput(dedupWindowMs = 50L)
    input.attach(onEmitBytes = { emitted.add(it) })

    // T09: Deleting phantom U+200B emits Backspace (\x7F) and restores phantom
    val bs = input.handleTextBufferChange("", timestampMs = 100L)
    assertEquals("\u007F", bs)
    assertEquals(TitanInput.PHANTOM_CHAR, input.backingBuffer)

    // T10: keyCode 229 / 50 ms dedup prevents double character
    val k1 = input.dispatchKeyDown("a", keyCode = 29, timestampMs = 200L)
    assertEquals("a", k1)
    val dup = input.dispatchInputEvent(TitanInputType.INSERT_TEXT, "a", timestampMs = 220L)
    assertNull(dup)
    val afterWindow = input.dispatchInputEvent(TitanInputType.INSERT_TEXT, "b", timestampMs = 300L)
    assertEquals("b", afterWindow)

    // T11: Sticky Ctrl latches for one char (Ctrl+c -> \x03), double-tap locks
    var mods = TerminalModifiers().toggleCtrl(doubleTap = false)
    assertEquals(StickyModifierState.LATCHED, mods.ctrl)
    input.setModifiers(mods)
    val ctrlC = input.dispatchInputEvent(TitanInputType.INSERT_TEXT, "c", timestampMs = 500L)
    assertEquals("\u0003", ctrlC)
    assertEquals(StickyModifierState.OFF, input.currentModifiers().ctrl)

    mods = TerminalModifiers().toggleCtrl(doubleTap = true)
    assertEquals(StickyModifierState.LOCKED, mods.ctrl)
    input.setModifiers(mods)
    assertEquals("\u0003", input.dispatchInputEvent(TitanInputType.INSERT_TEXT, "c", timestampMs = 600L))
    assertEquals(StickyModifierState.LOCKED, input.currentModifiers().ctrl)
  }

  @Test // T16: exact hex colors for Campbell, Windows PowerShell, Classic PowerShell, Dark+, Light + JSON import
  fun t16_terminalThemesExactHexAndJsonImport() {
    assertEquals(Color(0xFF0C0C0C), TerminalThemes.Campbell.background)
    assertEquals(Color(0xFFCCCCCC), TerminalThemes.Campbell.foreground)
    assertEquals(Color(0xFFC50F1F), TerminalThemes.Campbell.red)
    assertEquals(Color(0xFF13A10E), TerminalThemes.Campbell.green)
    assertEquals(Color(0xFF0037DA), TerminalThemes.Campbell.blue)

    assertEquals(Color(0xFF012456), TerminalThemes.WindowsPowerShell.background)
    assertEquals(Color(0xFF012456), TerminalThemes.ClassicPowerShell.background)
    assertEquals(Color(0xFFEEEDF0), TerminalThemes.ClassicPowerShell.foreground)
    assertEquals(Color(0xFF1E1E1E), TerminalThemes.DarkPlus.background)
    assertEquals(Color(0xFFFFFFFF), TerminalThemes.Light.background)
    assertEquals(TerminalThemes.Campbell, TerminalThemes.byId(TerminalThemeId.CAMPBELL))

    val parsed = TerminalThemes.parseWindowsTerminalJson("""{"name":"Custom Blue","background":"#012456","foreground":"#EEEDF0"}""").getOrThrow()
    assertEquals("Custom Blue", parsed.name)
    assertEquals(Color(0xFF012456), parsed.background)
  }

  @Test // T18–T20: RunCommandMapper links & extension mapping
  fun t18_to_t20_runCommandMapperAndOutputLinks() {
    val links = RunCommandMapper.extractLinks("Server listening at http://localhost:3000/app and error in src/main.js:12:4")
    assertTrue(links.any { it.isUrl && it.isLocalhostServer && it.text.contains("3000") })
    assertTrue(links.any { !it.isUrl && it.filePath == "src/main.js" && it.line == 12 && it.column == 4 })

    assertEquals("node 'first.mjs'", RunCommandMapper.resolve("first.mjs").command)
    assertEquals("python3 'a b.py'", RunCommandMapper.resolve("a b.py").command)
    assertEquals("bash 'run.sh'", RunCommandMapper.resolve("run.sh").command)
    assertEquals("pwsh -File 'script.ps1'", RunCommandMapper.resolve("script.ps1").command)
    assertNotNull(RunCommandMapper.resolve("nb.ipynb").unsupportedMessage)
    assertEquals("bun 'x.ts'", RunCommandMapper.resolve("x.ts", mapOf("ts" to "bun {file}")).command)
  }

  @Test // T21–T22: catalog.json parsing + .titanpack round-trip + SHA-256 verification
  fun t21_t22_catalogAndTitanPackRoundTrip() {
    val catalogRaw = File("src/main/assets/titan/catalog.json").readText()
    val parsed = LanguagePackManager.parseCatalogJson(catalogRaw)
    assertEquals(20, parsed.size)
    assertTrue(parsed.any { it.id == "nodejs" })
    assertTrue(parsed.any { it.id == "ffmpeg" })

    val baos = ByteArrayOutputStream()
    val payload = mapOf("bin/info.txt" to "hello titanpack".toByteArray(Charsets.UTF_8))
    val exported = TitanPackArchive.exportPack("lua", "5.4", payload, baos)
    val dest = Files.createTempDirectory("titan_pack_test").toFile()
    try {
      val imported = TitanPackArchive.importPack(ByteArrayInputStream(baos.toByteArray()), dest)
      assertEquals(exported.id, imported.id)
      assertEquals("hello titanpack", File(dest, "bin/info.txt").readText())
    } finally {
      dest.deleteRecursively()
    }
  }

  @Test // T31–T32: Doctor redaction omits env values & SDK-specific phantom guide
  fun t31_t32_doctorRedactionAndPhantomGuide() {
    val g30 = RuntimeDoctor.phantomProcessGuideForSdk(30)
    val g32 = RuntimeDoctor.phantomProcessGuideForSdk(32)
    val g34 = RuntimeDoctor.phantomProcessGuideForSdk(34)
    val g36 = RuntimeDoctor.phantomProcessGuideForSdk(36)
    assertNull(g30.adbCommand)
    assertTrue(g32.adbCommand!!.contains("settings_enable_monitor_phantom_procs"))
    assertTrue(g34.steps.any { it.contains("Disable child process restrictions") })
    assertTrue(g36.androidLabel.contains("14+"))

    val report = DoctorReport(
      appVersion = "0.2.0",
      deviceAbi = "arm64-v8a",
      supported64Bit = true,
      pageSizeBytes = 16384L,
      androidSdk = 35,
      freeSpaceMb = 4096L,
      prootBundled = false,
      ptyLibLoaded = false,
      rootfsInstalled = false,
      rootfsVersion = null,
      dnsServers = listOf("192.168.1.1"),
      dnsWarning = null,
      noSeccompMode = false,
      pwshAvailable = false,
      lastProotError = null,
      phantomGuide = g34,
      checks = listOf(SelfTestCheck("test", "Test check", true, "ok")),
    )
    val text = report.toRedactedText(envKeysOnly = listOf("OPENAI_API_KEY", "SECRET_TOKEN"))
    assertTrue(text.contains("OPENAI_API_KEY"))
    assertTrue(text.contains("values redacted"))
    assertFalse(text.contains("sk-"))
  }

  @Test // T40 + T52: legacy systems deleted & zero forbidden CDN/fake-shell strings in main source
  fun t40_t52_legacyRemovedAndNoForbiddenUrlsInMain() {
    val deletedPaths = listOf(
      "src/main/java/com/example/terminal/TitanShellBackend.kt",
      "src/main/java/com/example/run/NodeRunner.kt",
      "src/main/java/com/example/run/LanguagePackRunner.kt",
      "../server/index.js",
    )
    deletedPaths.forEach { rel -> assertFalse("Deleted file still exists: $rel", File(rel).exists()) }

    val forbidden = listOf("cdn.jsdelivr.net", "pyodide", "esm.sh", "fonts.googleapis.com", "firebaseio.com", "TitamCode")
    File("src/main").walkTopDown()
      .filter { it.isFile && (it.extension == "kt" || it.extension == "json" || it.extension == "sh" || it.extension == "xml") }
      .forEach { file ->
        val txt = file.readText()
        forbidden.forEach { bad ->
          assertFalse("Found forbidden string '$bad' in ${file.path}", txt.contains(bad))
        }
      }
  }
}

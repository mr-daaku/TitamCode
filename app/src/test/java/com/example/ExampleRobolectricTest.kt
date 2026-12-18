package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.projects.ProjectRepository
import com.example.projects.ProjectTemplate
import com.example.run.LanguagePackManager
import com.example.run.NodeRunner
import com.example.run.PackTier
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("TitanCode", appName)
  }

  @Test
  fun `blank project starts with zero files and template project seeds starter files`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = ProjectRepository(context)
    File(context.filesDir, "titancode_projects").deleteRecursively()
    File(context.filesDir, "titancode_project_baselines").deleteRecursively()

    repo.ensureInitialized()
    val blank = repo.createBlankProject("ZeroFilesApp")
    val blankSummary = repo.listSummaries().first { it.meta.id == blank.id }
    assertEquals(0, blankSummary.fileCount)
    assertEquals(0, repo.projectDir(blank.id).listFiles()?.size ?: 0)

    val starter = repo.createTemplateProject("NodeStarter", ProjectTemplate.NODE_STARTER)
    val starterSummary = repo.listSummaries().first { it.meta.id == starter.id }
    assertTrue(starterSummary.fileCount >= 2)
    assertTrue(File(repo.projectDir(starter.id), "package.json").exists())

    val duplicated = repo.duplicateProject(starter.id)
    assertNotEquals(starter.id, duplicated.id)
    assertEquals("NodeStarter (2)", duplicated.name)
  }

  @Test
  fun `nodeRunner host html fixes payload handshake and covers async esm cjs regression script`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val runner = NodeRunner(context)
    val regressionCode = """
      import { readFileSync } from 'fs';
      const big = BigInt(42) + 8n;
      const body = JSON.stringify({ big: big.toString() });
      const rl = require('readline').createInterface({ input: process.stdin, output: process.stdout });
      await Promise.resolve();
      const res = await fetch('https://example.com', { method: 'POST', body });
      console.log(res.status, rl);
    """.trimIndent()

    val payloadJson = org.json.JSONObject()
      .put("entryFile", "first.mjs")
      .put("code", regressionCode)
      .put("files", org.json.JSONObject().put("first.mjs", regressionCode))
      .put("env", org.json.JSONObject())
      .put("argv", org.json.JSONArray(listOf("node", "first.mjs")))
      .put("stripTs", false)
      .toString()

    val html = runner.buildHostHtml(payloadJson)
    // Verify Worker receives payload via postMessage({ type: "init", payload: initialPayload })
    assertTrue(html.contains("worker.postMessage({ type: \"init\", payload: initialPayload })"))
    // Verify attribution prefixes exist
    assertTrue(html.contains("[user code] "))
    assertTrue(html.contains("[TitanCode internal]"))
  }

  @Test
  fun `language pack manager exposes builtin downloadable and remote packs`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val mgr = LanguagePackManager(context)
    val packs = mgr.packs.value
    assertTrue(packs.any { it.id == "javascript" && it.tier == PackTier.BUILTIN && it.installed })
    assertTrue(packs.any { it.id == "python" && it.tier == PackTier.DOWNLOADABLE && !it.installed })
    assertTrue(packs.any { it.id == "rust" && it.tier == PackTier.REMOTE_ONLY })
    assertFalse(mgr.isInstalled("python"))
  }
}

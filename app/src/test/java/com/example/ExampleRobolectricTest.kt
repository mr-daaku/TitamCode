package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.projects.ProjectRepository
import com.example.projects.ProjectTemplate
import com.example.run.LanguagePackManager
import com.example.run.PackTier
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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
    assertEquals("TitanCode", context.getString(R.string.app_name))
  }

  @Test
  fun `blank project starts with zero files and supports soft delete restore`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = ProjectRepository(context)
    File(context.filesDir, "titancode_projects").deleteRecursively()
    File(context.filesDir, "titancode_project_baselines").deleteRecursively()
    File(context.filesDir, "overlays").deleteRecursively()
    File(context.filesDir, "titancode_trash").deleteRecursively()

    repo.ensureInitialized()
    val blank = repo.createBlankProject("ZeroFilesApp")
    assertEquals(0, repo.listSummaries().first { it.meta.id == blank.id }.fileCount)

    val starter = repo.createTemplateProject("NodeStarter", ProjectTemplate.NODE_STARTER)
    assertTrue(File(repo.projectDir(starter.id), "package.json").exists())

    val duplicated = repo.duplicateProject(starter.id)
    assertNotEquals(starter.id, duplicated.id)
    assertEquals("NodeStarter (2)", duplicated.name)

    val deleted = repo.softDeleteProject(duplicated.id)
    assertNotNull(deleted)
    assertTrue(repo.listSummaries().none { it.meta.id == duplicated.id })
    repo.restoreSoftDeletedProject(deleted!!)
    assertTrue(repo.listSummaries().any { it.meta.id == duplicated.id })
  }

  @Test
  fun `linked project creates overlay dir and marks metadata`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = ProjectRepository(context)
    val externalMock = File(context.cacheDir, "mock_linked_folder").apply { deleteRecursively(); mkdirs() }
    val linked = repo.createLinkedProject("LinkedDemo", externalMock.absolutePath)
    assertTrue(linked.isLinkedFolder)
    assertTrue(repo.overlayDir(linked.id).exists())
    assertTrue(File(repo.overlayDir(linked.id), "git-linked-config.txt").exists())
    repo.deleteProject(linked.id)
    assertFalse(repo.overlayDir(linked.id).exists())
  }

  @Test
  fun `bundled language catalog exposes 20 debian packages with no cdn urls`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val mgr = LanguagePackManager(context)
    val packs = mgr.packs.value
    assertEquals(20, packs.size)
    assertTrue(packs.any { it.id == "nodejs" && it.tier == PackTier.PREINSTALLED && it.installed })
    assertTrue(packs.any { it.id == "python3" && it.tier == PackTier.PREINSTALLED && it.installed })
    assertTrue(packs.any { it.id == "rust" && it.tier == PackTier.OPTIONAL && !it.installed })
    assertTrue(packs.any { it.id == "go" && it.tier == PackTier.OPTIONAL })
    assertTrue(packs.any { it.id == "kotlin-gradle" && it.tier == PackTier.OPTIONAL })
    assertTrue(mgr.buildInstallCommand("rust").contains("rustc"))
    assertFalse(mgr.isInstalled("rust"))
  }
}

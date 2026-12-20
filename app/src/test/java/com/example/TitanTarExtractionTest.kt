package com.example

import com.example.runtime.RuntimeInstaller
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

/**
 * Pure-JVM tests for Apache Commons Compress TAR extraction (avoids Robolectric android-all shadowing).
 */
class TitanTarExtractionTest {

  private fun buildTar(entries: List<Triple<String, ByteArray?, Byte>>): ByteArray {
    val baos = ByteArrayOutputStream()
    TarArchiveOutputStream(baos).use { tos ->
      entries.forEach { (name, bytes, linkFlag) ->
        val e = if (linkFlag == TarArchiveEntry.LF_SYMLINK || linkFlag == TarArchiveEntry.LF_LINK) {
          TarArchiveEntry(name, linkFlag).apply {
            linkName = bytes?.toString(Charsets.UTF_8) ?: ""
          }
        } else {
          TarArchiveEntry(name).apply {
            size = (bytes?.size ?: 0).toLong()
            mode = 0b111_101_101
          }
        }
        tos.putArchiveEntry(e)
        if (bytes != null && linkFlag != TarArchiveEntry.LF_SYMLINK && linkFlag != TarArchiveEntry.LF_LINK) {
          tos.write(bytes)
        }
        tos.closeArchiveEntry()
      }
    }
    return baos.toByteArray()
  }

  @Test // T01 + T02: safe tar extraction, path traversal & symlink escape rejection
  fun t01_t02_tarExtractionGuardsTraversalAndSymlinkEscapes() {
    val dest = Files.createTempDirectory("titan_tar_test").toFile()
    try {
      val safeTar = buildTar(
        listOf(
          Triple("bin/hello.sh", "#!/bin/sh\necho ok\n".toByteArray(), TarArchiveEntry.LF_NORMAL),
          Triple("bin/hi", "hello.sh".toByteArray(), TarArchiveEntry.LF_SYMLINK),
        )
      )
      val ok = RuntimeInstaller.extractTarSafely(ByteArrayInputStream(safeTar), File(dest, "debian"))
      assertTrue(ok > 0)
      assertTrue(File(dest, "debian/bin/hello.sh").exists())

      // Path traversal must throw SecurityException
      val badTraversal = buildTar(listOf(Triple("../../etc/pwned", "x".toByteArray(), TarArchiveEntry.LF_NORMAL)))
      var threwTraversal = false
      try {
        RuntimeInstaller.extractTarSafely(ByteArrayInputStream(badTraversal), File(dest, "debian2"))
      } catch (_: SecurityException) {
        threwTraversal = true
      }
      assertTrue("Expected SecurityException for ../ tar entry", threwTraversal)

      // Symlink escape must throw SecurityException
      val badLink = buildTar(listOf(Triple("usr/escape", "../../../etc/passwd".toByteArray(), TarArchiveEntry.LF_SYMLINK)))
      var threwLink = false
      try {
        RuntimeInstaller.extractTarSafely(ByteArrayInputStream(badLink), File(dest, "debian3"))
      } catch (_: SecurityException) {
        threwLink = true
      }
      assertTrue("Expected SecurityException for escaping symlink", threwLink)
    } finally {
      dest.deleteRecursively()
    }
  }
}

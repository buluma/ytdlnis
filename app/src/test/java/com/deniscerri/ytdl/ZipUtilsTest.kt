package com.deniscerri.ytdl

import com.deniscerri.ytdl.core.ZipUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipUtilsTest {
    @get:Rule val temp = TemporaryFolder()

    private fun archive(name: String) = temp.newFile("package.zip").apply {
        ZipOutputStream(outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(name))
            zip.write("content".toByteArray())
        }
    }

    @Test fun extractsNestedFilesFromBothPackageSources() {
        val path = "bin/télécharger"
        val zip = archive(path)
        val bundled = temp.newFolder("bundled")
        val streamed = temp.newFolder("streamed")

        ZipUtils.unzip(zip, bundled)
        zip.inputStream().use { ZipUtils.unzip(it, streamed) }

        assertEquals("content", bundled.resolve(path).readText())
        assertEquals("content", streamed.resolve(path).readText())
    }

    @Test fun neitherPackageSourceWritesOutsideTheDestination() {
        val zip = archive("../outside")
        val target = temp.newFolder("target")

        assertThrows(IllegalAccessException::class.java) { ZipUtils.unzip(zip, target) }
        assertThrows(IllegalAccessException::class.java) {
            zip.inputStream().use { ZipUtils.unzip(it, target) }
        }
        assertFalse(temp.root.resolve("outside").exists())
    }
}

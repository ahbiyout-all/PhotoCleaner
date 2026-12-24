package com.ahbiyout.photocleaner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AtomicTextFileTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writesNewFileAndCreatesParentDirectory() {
        val file = File(tempFolder.root, "nested/dir/index.json")
        writeTextAtomically(file, "first")
        assertTrue(file.exists())
        assertEquals("first", file.readText())
        assertFalse(File(file.parentFile, "index.json.tmp").exists())
    }

    @Test
    fun overwritesExistingFileAndLeavesNoTemporaryFile() {
        val file = File(tempFolder.root, "index.json")
        file.writeText("old-content")
        writeTextAtomically(file, "new-content")
        assertEquals("new-content", file.readText())
        assertFalse(File(tempFolder.root, "index.json.tmp").exists())
    }
}

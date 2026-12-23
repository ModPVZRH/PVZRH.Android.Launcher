package com.bepinex.android

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameStorageTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun waitsForTheCurrentUserAndRemovesOnlyItsProbe() = runBlocking {
        val root = temp.newFolder()
        val sentinel = File(root, "existing").apply { writeText("do not change") }
        var attempts = 0
        assertTrue(GameStorage.awaitWritable(0) {
            when (++attempts) {
                1 -> null
                2 -> throw IOException("ENOENT")
                else -> root
            }
        })
        assertEquals(3, attempts)
        assertEquals(listOf(sentinel), root.listFiles()!!.toList())
        assertEquals("do not change", sentinel.readText())
    }

    @Test fun missingDirectoryIsCreatedAndAConflictingFileIsPreserved() = runBlocking {
        val root = File(temp.root, "user/game")
        assertTrue(GameStorage.awaitWritable(0) { root })
        assertTrue(root.isDirectory)
        val conflict = temp.newFile().apply { writeText("data") }
        assertFalse(GameStorage.awaitWritable(0) { conflict })
        assertEquals("data", conflict.readText())
    }

    @Test fun mountRetriesAreFiniteAndRevokedAccessFailsCleanly() = runBlocking {
        var attempts = 0
        assertFalse(GameStorage.awaitWritable(0) { attempts++; null })
        assertEquals(9, attempts)
        assertFalse(GameStorage.awaitWritable(0) { throw SecurityException("revoked") })
    }
}

package com.bepinex.android.fusion

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Il2CppRedirectTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun cachedLibraryDoesNotEstablishThatFusionLoaded() {
        val library = temp.newFile("libil2cpp.so")
        library.writeText("previous session")
        assertEquals(Il2CppRedirect.NOT_READY, Il2CppRedirect.check(library, null))
    }

    @Test fun onlyThePrivateLibraryLoadedByThisProcessCanBeReturned() {
        val library = temp.newFile("libil2cpp.so")
        library.writeText("prepared")
        val original = File(temp.newFolder("game"), library.name)
        assertEquals(Il2CppRedirect.PATH_MISMATCH, Il2CppRedirect.check(library, original.absolutePath))
        assertEquals(Il2CppRedirect.READY, Il2CppRedirect.check(library, library.absolutePath))
    }

    @Test fun missingEmptyAndNonRegularFilesAreRejectedEvenWithTheExpectedPath() {
        val library = File(temp.root, "libil2cpp.so")
        fun check() = Il2CppRedirect.check(library, library.absolutePath)
        assertEquals(Il2CppRedirect.MISSING, check())
        temp.newFile(library.name)
        assertEquals(Il2CppRedirect.EMPTY, check())
        val directory = temp.newFolder("dir")
        assertEquals(Il2CppRedirect.MISSING, Il2CppRedirect.check(directory, directory.absolutePath))
    }

    @Test fun deniedFileAccessDoesNotLetPineFallBackToTheGameLibrary() {
        val library = object : File(temp.root, "libil2cpp.so") {
            override fun isFile(): Boolean = throw SecurityException("denied")
        }
        assertEquals(Il2CppRedirect.UNREADABLE, Il2CppRedirect.check(library, library.absolutePath))
    }
}

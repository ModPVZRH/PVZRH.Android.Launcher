package com.bepinex.android

import com.bepinex.android.UnityMetadata.LEGACY
import com.bepinex.android.UnityMetadata.MANAGED
import com.bepinex.android.UnityMetadata.Result
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

class UnityMetadataTest {
    @get:Rule val temp = TemporaryFolder()
    private val data get() = temp.root.resolve("Data_copy")
    private val framework get() = temp.root.resolve("BepInEx")
    private val cfg get() = framework.resolve("config/BepInEx.cfg")
    private val managed get() = data.resolve(MANAGED)
    private val legacy get() = data.resolve(LEGACY)

    private fun File.put(value: String) {
        parentFile!!.mkdirs()
        writeText(value)
    }

    private fun checkMetadata(open: (String) -> InputStream = { error("Unneeded APK read of $it") }) =
        UnityMetadata.ensure(data, framework, UnityLibraryConfig(cfg), open)

    @Test fun deployedConfigWinsAndBothStandardPathsCanFallBack() {
        managed.put("override")
        val config = "[Other]\nUpdateInteropAssemblies = false\n[IL2CPP]\n" +
            "GlobalMetadataPath = missing\nGlobalMetadataPath = {GameDataPath}/$LEGACY\n" +
            "[Plugin]\nGlobalMetadataPath = missing"
        cfg.put(config)
        assertEquals(Result.FALLBACK, checkMetadata())
        assertEquals(config, cfg.readText())
        legacy.put("legacy")
        assertEquals(Result.CONFIGURED, checkMetadata())
        assertEquals("override", managed.readText())
        cfg.put("[IL2CPP]\nGlobalMetadataPath = Data_copy/$MANAGED")
        managed.put("")
        assertEquals(Result.FALLBACK, checkMetadata())
    }

    @Test fun aMissingFileIsRepairedOnceFromTheInstalledLayout() {
        data.resolve("data.unity3d").put("other data")
        data.resolve(".source-version").put("current")
        cfg.put("[IL2CPP]\nGlobalMetadataPath = {GameDataPath}/$LEGACY")
        val reads = mutableListOf<String>()
        assertEquals(Result.RESTORED, checkMetadata { path ->
            reads += path
            if (path == "bin/Data/$LEGACY") throw FileNotFoundException()
            "recovered".byteInputStream()
        })
        assertEquals(listOf("bin/Data/$LEGACY", "bin/Data/$MANAGED"), reads)
        assertEquals("recovered", managed.readText())
        assertEquals("other data", data.resolve("data.unity3d").readText())
        assertEquals(Result.FALLBACK, checkMetadata())
    }

    @Test fun emptyCopiesAreRepairedAndEmptyOverridesCannotReplaceGoodFiles() {
        managed.put("")
        assertEquals(Result.RESTORED, checkMetadata { "valid".byteInputStream() })
        assertEquals(Result.CONFIGURED, checkMetadata())
        assertFalse(UnityMetadata.restore("".byteInputStream(), managed))
        assertEquals("valid", managed.readText())
    }

    @Test fun noMetadataInEitherLayoutHasAnExplicitResult() {
        assertEquals(Result.MISSING, checkMetadata { throw FileNotFoundException() })
        assertEquals(Result.MISSING, checkMetadata { "".byteInputStream() })
        assertFalse(managed.exists())
        assertFalse(legacy.exists())
        assertFalse(temp.root.walk().any { it.name.endsWith(".tmp") })
    }

    @Test fun brokenStreamCannotPublishPartialMetadata() {
        val broken = object : InputStream() {
            var bytes = 2
            override fun read(): Int = if (bytes-- > 0) 42 else throw IOException("truncated")
        }
        assertThrows(IOException::class.java) { checkMetadata { broken } }
        assertFalse(managed.exists())
        assertFalse(temp.root.walk().any { it.name.endsWith(".tmp") })
    }

    @Test fun customPathsNeverTriggerRecoveryOrUseTheDefaultFile() {
        managed.put("other")
        val custom = framework.resolve("libil2cpp.dat")
        for (path in listOf("{BepInEx}/{ProcessName}.dat", custom.absolutePath, "BepInEx/libil2cpp.dat")) {
            cfg.put("[IL2CPP]\nGlobalMetadataPath = $path")
            custom.put("")
            assertEquals(Result.CUSTOM_MISSING, checkMetadata())
            custom.put("custom")
            assertEquals(Result.CONFIGURED, checkMetadata())
        }
        assertEquals("other", managed.readText())
    }

    @Test fun optOutSkipsValidationEvenWithMissingCustomFile() {
        cfg.put("\uFEFF[IL2CPP]\r\nGlobalMetadataPath = missing\r\nUpdateInteropAssemblies = FALSE\r\n")
        assertEquals(Result.DISABLED, checkMetadata())
    }
}

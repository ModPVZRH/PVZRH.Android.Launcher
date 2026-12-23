package com.bepinex.android.fusion

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class UnityLifecycleTest {
    interface Events {
        fun onUnityPlayerQuitted()
        fun onUnityPlayerUnloaded()
    }

    @Test fun savesOnceBeforeForwardingAndDoesNotTreatUnloadAsQuit() {
        val calls = mutableListOf<String>()
        val lifecycle = UnityLifecycle { calls += "save" }
        val original = object : Events {
            override fun onUnityPlayerQuitted() { calls += "quit" }
            override fun onUnityPlayerUnloaded() { calls += "unload" }
        }
        val first = lifecycle.wrap(Events::class.java, original) as Events
        val second = lifecycle.wrap(Events::class.java, original) as Events
        first.onUnityPlayerUnloaded()
        first.onUnityPlayerQuitted()
        second.onUnityPlayerQuitted()
        assertEquals(listOf("unload", "save", "quit", "quit"), calls)
        assertEquals(first, first)
        assertNotEquals(first, original)
        assertEquals(System.identityHashCode(first), first.hashCode())
    }

    @Test fun originalListenerExceptionIsPreserved() {
        val failure = IllegalStateException("listener")
        val listener = object : Events {
            override fun onUnityPlayerQuitted() = throw failure
            override fun onUnityPlayerUnloaded() = Unit
        }
        val wrapped = UnityLifecycle {}.wrap(Events::class.java, listener) as Events
        assertSame(failure, assertThrows(IllegalStateException::class.java) { wrapped.onUnityPlayerQuitted() })
    }

    @Test fun nativeConfigUsesTheExactSelectedLibraryAndSymbolsForEveryMode() {
        val cases = listOf(
            UnityLibrary(UnityMode.ORIGINAL, File("game/libunity.so")),
            UnityLibrary(UnityMode.BUNDLED, File("app/libunity.so"), File("data/libunity/libunity.sym.so")),
            UnityLibrary(UnityMode.ONLINE, File("data/libunity/online/libunity.so"),
                File("data/libunity/online/libunity.sym.so"))
        )
        for (unity in cases) {
            val config = FusionConfig("game", "app", "data", "plugins", "runtime", "unity", "2022", "1", unity)
            val lines = config.toConfigFile().lines()
            assertTrue("unityMode=${unity.mode}" in lines)
            assertTrue("unityPath=${unity.library.absolutePath}" in lines)
            assertTrue("unitySymbols=${unity.symbols?.absolutePath.orEmpty()}" in lines)
        }
    }
}

package com.bepinex.android.fusion

import android.util.Log
import com.bepinex.android.BepInExLog
import com.bepinex.android.GameDiagnosticSession
import top.canyie.pine.Pine
import top.canyie.pine.callback.MethodHook
import java.io.File
import java.lang.reflect.Method

internal enum class Il2CppRedirect {
    READY, NOT_READY, PATH_MISMATCH, MISSING, UNREADABLE, EMPTY;

    companion object {
        fun check(expected: File, loadedPath: String?): Il2CppRedirect = try {
            when {
                loadedPath == null -> NOT_READY
                loadedPath != expected.absolutePath -> PATH_MISMATCH
                !expected.isFile -> MISSING
                !expected.canRead() -> UNREADABLE
                expected.length() == 0L -> EMPTY
                else -> READY
            }
        } catch (_: SecurityException) {
            UNREADABLE
        }
    }
}

/** Hooks ClassLoader.findLibrary() to redirect native library loading to the correct paths. */
object NativeLibraryManager {

    private const val TAG = "NativeLibraryManager"

    /** Libraries provided by OUR APK (loaded in game ClassLoader namespace) */
    private val fusionLibraries = mutableListOf<String>()

    /** Libraries from the GAME's APK (redirected to gameLibraryDirectory) */
    private val gameLibraries = mutableListOf<String>()

    // Registered by the launcher's libmain in the game's namespace. A cached
    // file alone says nothing about which loader ran in this process.
    private external fun loadedIl2cppPath(): String?

    /**
     * Register a library name that should be loaded from OUR APK's lib directory.
     */
    fun addFusionLibrary(name: String) {
        fusionLibraries.add(name)
        BepInExLog.i("Fusion library registered: $name")
    }

    /**
     * Register a library name that should be loaded from the GAME's lib directory.
     */
    fun addGameLibrary(name: String) {
        gameLibraries.add(name)
    }

    private fun redirectIl2cpp(frame: Pine.CallFrame, config: FusionConfig) {
        val expected = File(config.appDataDirectory, "libil2cpp.so")
        val loadedPath = try {
            loadedIl2cppPath()
        } catch (_: UnsatisfiedLinkError) {
            // The game's stock libmain does not register our query.
            null
        }
        val status = Il2CppRedirect.check(expected, loadedPath)
        GameDiagnosticSession.metric("il2cpp.redirect", status)
        GameDiagnosticSession.metric("il2cpp.loadedPath", loadedPath ?: "none")
        if (status == Il2CppRedirect.READY) {
            frame.result = loadedPath
            BepInExLog.i("findLibrary REDIRECT [il2cpp] → data: $loadedPath")
            // The next native timing event saves the successful lookup off the render thread.
            return
        }

        // Unity calls findLibrary directly from nativeRender and handles a null path.
        // Runtime.loadLibrary0, however, can retry a null result by SONAME on Android.
        val error = UnsatisfiedLinkError("IL2CPP redirect refused ($status)")
        val byName = error.stackTrace.any {
            it.className == "java.lang.Runtime" && it.methodName.startsWith("loadLibrary")
        }
        if (byName) frame.throwable = error else frame.result = null

        // On a failed launch there may be no native timings or readable logcat.
        val bytes = try {
            if (expected.isFile) expected.length().toString() else "missing"
        } catch (_: SecurityException) {
            "unreadable"
        }
        BepInExLog.e("${error.message}, loaded=$loadedPath, expected=$expected, bytes=$bytes")
        GameDiagnosticSession.metric("il2cpp.privateBytes", bytes)
        GameDiagnosticSession.checkpoint()
    }

    /**
     * Install the findLibrary Pine hook.
     * Must be called before UnityPlayer is constructed.
     */
    fun setupLibraryHooks(config: FusionConfig) {
        val findLibraryMethod = findFindLibraryMethod()
            ?: throw IllegalStateException("Cannot find ClassLoader.findLibrary method for hooking")

        BepInExLog.i("Hooking findLibrary: ${findLibraryMethod.declaringClass.name}.${findLibraryMethod.name}")

        Pine.hook(findLibraryMethod, object : MethodHook() {
            override fun beforeCall(callFrame: Pine.CallFrame) {
                val libName = callFrame.args[0].toString()
                BepInExLog.i("findLibrary: $libName")  // INFO level for debugging

                if (libName == "unity") {
                    callFrame.result = config.unity.library.absolutePath
                    BepInExLog.i("findLibrary REDIRECT [unity] → ${callFrame.result}")
                    return
                }

                if (libName == "il2cpp") {
                    redirectIl2cpp(callFrame, config)
                    return
                }

                for (fusionLib in fusionLibraries) {
                    if (libName == fusionLib) {
                        val path = "${config.appLibraryDirectory}/lib${libName}.so"
                        BepInExLog.i("findLibrary REDIRECT [$libName] → fusion: $path")
                        callFrame.result = path
                        return
                    }
                }

                // Check game libraries
                for (gameLib in gameLibraries) {
                    if (libName == gameLib) {
                        val path = "${config.gameLibraryDirectory}/lib${libName}.so"
                        BepInExLog.i("findLibrary REDIRECT [$libName] → game: $path")
                        callFrame.result = path
                        return
                    }
                }
            }

            override fun afterCall(callFrame: Pine.CallFrame) {
                if (callFrame.hasThrowable()) {
                    Log.w(TAG, "findLibrary threw for ${callFrame.args[0]}", callFrame.throwable)
                }
            }
        })
    }

    /**
     * Find ClassLoader.findLibrary(String) via reflection.
     */
    private fun findFindLibraryMethod(): Method? {
        var clazz: Class<*>? = NativeLibraryManager::class.java.classLoader?.javaClass

        while (clazz != null) {
            try {
                val method = clazz.getDeclaredMethod("findLibrary", String::class.java)
                method.isAccessible = true
                BepInExLog.i("Found findLibrary in ${clazz.name}")
                return method
            } catch (e: NoSuchMethodException) {
                clazz = clazz.superclass
            }
        }

        return null
    }
}

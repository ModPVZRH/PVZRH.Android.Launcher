package com.bepinex.android.fusion

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.WindowManager
import com.bepinex.android.GameDiagnosticSession
import java.util.Collections
import java.util.IdentityHashMap

/** Resolve against the original window context on every call, including after a display move. */
internal object GameDisplay {
    private val resolving = ThreadLocal<Boolean>()

    // Some OEM WindowManagers route getDefaultDisplay back through Activity.getDisplay.
    // Never create a decor view here: PhoneWindow asks for the display while creating it.
    @Suppress("DEPRECATION")
    @JvmStatic
    fun resolve(original: Context, app: Context, owner: Activity?): Display? {
        if (resolving.get() == true) return null
        resolving.set(true)
        try {
            var issue: String? = null
            fun candidate(source: String, get: () -> Display?): Display? {
                val display = try {
                    get()?.takeIf { it.isValid }
                } catch (e: RuntimeException) {
                    issue = "$source/${e.javaClass.simpleName}"
                    return null
                } ?: return null
                GameDiagnosticSession.recordDisplay(original.javaClass.name, source, display.displayId, issue)
                return display
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                candidate("context") {
                    val base = unwrap(original, owner)
                    base?.display
                }?.let { return it }
            }
            candidate("decor") { owner?.window?.peekDecorView()?.display }?.let { return it }
            candidate("window") {
                (original.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
            }?.let { return it }
            val fallback = candidate("default") {
                app.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            }
            if (fallback == null) {
                GameDiagnosticSession.recordDisplay(original.javaClass.name, "unavailable", null, issue)
            }
            return fallback
        } finally {
            resolving.remove()
        }
    }

    private fun unwrap(context: Context, owner: Activity?): Context? {
        var current = context
        if (current !is ContextWrapper) return current
        val seen = Collections.newSetFromMap(IdentityHashMap<Context, Boolean>())
        while (current is ContextWrapper) {
            if (current === owner || current is CustomContextWrapper || !seen.add(current)) return null
            current = current.baseContext ?: return null
        }
        return current
    }
}

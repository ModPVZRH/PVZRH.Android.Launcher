package com.bepinex.android.fusion

import com.bepinex.android.BepInExLog
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean

/** Observe an existing game listener without replacing the Activity or swallowing callbacks. */
internal class UnityLifecycle(private val onQuit: () -> Unit) {
    private val saved = AtomicBoolean()

    fun wrap(type: Class<*>, listener: Any): Any =
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
            if (method.name == "onUnityPlayerQuitted" && method.parameterCount == 0 &&
                saved.compareAndSet(false, true)) {
                runCatching(onQuit).onFailure { BepInExLog.e("Unity exit save failed", it) }
            }
            when {
                method.declaringClass == Any::class.java && method.name == "equals" -> proxy === args?.firstOrNull()
                method.declaringClass == Any::class.java && method.name == "hashCode" -> System.identityHashCode(proxy)
                else -> try {
                    method.invoke(listener, *(args ?: emptyArray()))
                } catch (e: InvocationTargetException) {
                    throw e.targetException
                }
            }
        }
}

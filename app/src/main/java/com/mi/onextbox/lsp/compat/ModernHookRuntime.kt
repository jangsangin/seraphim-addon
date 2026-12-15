package com.mi.onextbox.lsp.compat

import android.content.SharedPreferences
import android.util.Log
import com.mi.onextbox.lsp.yuki.XposedInterface
import java.util.concurrent.ConcurrentHashMap

/** Process-local access to the YukiHookAPI hook engine and the module's shared config. */
internal object ModernHookRuntime {
    private val remotePreferences = ConcurrentHashMap<String, SharedPreferences>()

    @Volatile
    private var module: XposedInterface? = null

    fun attach(module: XposedInterface) {
        this.module = module
    }

    fun attachRemotePreferences(group: String, preferences: SharedPreferences) {
        remotePreferences[group] = preferences
    }

    fun remotePreferences(group: String): SharedPreferences? = remotePreferences[group]

    fun requireModule(): XposedInterface = checkNotNull(module) {
        "YukiHookAPI runtime is not attached"
    }

    fun log(priority: Int, tag: String, message: String, throwable: Throwable? = null) {
        val activeModule = module
        if (activeModule != null) {
            runCatching { activeModule.log(priority, tag, message, throwable) }
                .onSuccess { return }
        }
        when (priority) {
            Log.DEBUG -> Log.d(tag, message, throwable)
            Log.WARN -> Log.w(tag, message, throwable)
            Log.ERROR -> Log.e(tag, message, throwable)
            else -> Log.i(tag, message, throwable)
        }
    }
}

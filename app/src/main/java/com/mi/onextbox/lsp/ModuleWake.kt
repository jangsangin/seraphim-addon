package com.mi.onextbox.lsp

import android.app.Application
import android.net.Uri
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SeraphimBox has no launcher icon or LSPosed launch button, so its app process may never run and
 * never publish the first configuration that hook dispatch waits for. The Settings process (where the
 * SeraphimBox entry lives) pokes the app's add-on provider once; starting the provider starts the app,
 * whose Application connects to LSPosed and publishes the configuration.
 */
internal object ModuleWake {
    private const val TAG = "SeraphimBox-Wake"
    private val started = AtomicBoolean(false)

    fun wakeFromSettings() {
        if (!started.compareAndSet(false, true)) return
        Thread({
            runCatching {
                var app: Application? = currentApplication()
                var tries = 0
                while (app == null && tries++ < 60) {
                    Thread.sleep(500)
                    app = currentApplication()
                }
                val context = app ?: error("Settings application not ready")
                val reply = context.contentResolver.call(Uri.parse("content://${SettingsAddonContract.AUTHORITY}"),
                    SettingsAddonContract.METHOD_PING, null, null)
                HookLog.w(TAG, "Woke SeraphimBox app for first configuration sync; reply=${reply != null}")
            }.onFailure { HookLog.w(TAG, "Could not wake SeraphimBox app", it) }
        }, "SeraphimBox-Wake").apply { isDaemon = true }.start()
    }

    private fun currentApplication(): Application? = runCatching {
        Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Application
    }.getOrNull()
}

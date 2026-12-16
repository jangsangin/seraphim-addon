package com.mi.onextbox.lsp.yuki

import android.content.SharedPreferences
import android.os.Handler
import android.os.HandlerThread
import com.mi.onextbox.BuildConfig
import de.robv.android.xposed.XSharedPreferences
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Hooked-process view of the module's settings.
 *
 * The SeraphimBox app writes the group with MODE_WORLD_READABLE (LSPosed "new XSharedPreferences");
 * hooked processes read it through [XSharedPreferences]. LSPosed reports file changes with a null key
 * and without reloading, so this wrapper reloads first and then tells its listeners. A slow poll
 * covers the first publication, when the file may not exist yet for LSPosed to watch.
 */
internal class ModulePreferences private constructor(private val group: String) : SharedPreferences {
    // One file for every group; its own name so it never aliases the app's private "lsp_features" store.
    private val delegate = XSharedPreferences(BuildConfig.APPLICATION_ID, SHARED_FILE)
    private val listeners = CopyOnWriteArraySet<SharedPreferences.OnSharedPreferenceChangeListener>()
    private val watcher = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> reloadAndNotify() }
    @Volatile private var watching = false
    private val poll = object : Runnable {
        override fun run() {
            if (listeners.isEmpty()) return
            if (delegate.hasFileChanged()) reloadAndNotify()
            handler.postDelayed(this, POLL_MS)
        }
    }

    @Synchronized
    private fun reloadAndNotify() {
        delegate.reload()
        listeners.forEach { runCatching { it.onSharedPreferenceChanged(this, null) } }
    }

    override fun getAll(): MutableMap<String, *> = delegate.all
    override fun getString(key: String?, defValue: String?): String? = delegate.getString(key, defValue)
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        delegate.getStringSet(key, defValues)
    override fun getInt(key: String?, defValue: Int): Int = delegate.getInt(key, defValue)
    override fun getLong(key: String?, defValue: Long): Long = delegate.getLong(key, defValue)
    override fun getFloat(key: String?, defValue: Float): Float = delegate.getFloat(key, defValue)
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = delegate.getBoolean(key, defValue)
    override fun contains(key: String?): Boolean = delegate.contains(key)
    override fun edit(): SharedPreferences.Editor =
        throw UnsupportedOperationException("Hooked processes cannot write SeraphimBox settings")

    @Synchronized
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        val first = listeners.isEmpty()
        listeners += listener
        if (!first) return
        if (!watching) watching = runCatching { delegate.registerOnSharedPreferenceChangeListener(watcher) }.isSuccess
        handler.removeCallbacks(poll)
        handler.postDelayed(poll, POLL_MS)
    }

    @Synchronized
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        listeners -= listener
        if (listeners.isNotEmpty()) return
        handler.removeCallbacks(poll)
        if (watching) runCatching { delegate.unregisterOnSharedPreferenceChangeListener(watcher) }
        watching = false
    }

    /** One line for the LSPosed log: where the hooked process looks and what it finds there. */
    fun describe(): String = runCatching {
        val file = delegate.file
        "file=${file.path} exists=${file.exists()} readable=${file.canRead()} keys=${delegate.all.size} " +
            "ready=${delegate.getBoolean(com.mi.onextbox.lsp.compat.MODERN_PREFERENCES_READY_KEY, false)}"
    }.getOrElse { "unreadable: $it" }

    override fun toString(): String = "ModulePreferences($group, ${describe()})"

    companion object {
        /** File the app publishes with MODE_WORLD_READABLE (see ModuleFramework.open). */
        const val SHARED_FILE = "seraphimbox_hooks"
        private const val POLL_MS = 5_000L
        private val handler by lazy { Handler(HandlerThread("SeraphimBox-prefs").apply { isDaemon = true; start() }.looper) }
        private val opened = HashMap<String, ModulePreferences>()

        /** One shared instance per group and process. */
        @JvmStatic
        fun open(group: String): SharedPreferences = synchronized(opened) {
            opened.getOrPut(group) { ModulePreferences(group) }
        }
    }
}

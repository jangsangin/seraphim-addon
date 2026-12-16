package com.mi.onextbox.lsp

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.highcapable.yukihookapi.YukiHookAPI

data class LspLoadedTarget(
    val processName: String,
    val uid: Int,
    val current: Boolean,
    val loadedVersionCode: Long,
    val reloadFailed: Boolean = false,
)

data class LspFrameworkSnapshot(
    val apiVersion: Int,
    val frameworkVersionText: String?,
    val scopes: Set<String>?,
    val runningTargets: List<LspLoadedTarget>?,
)

internal fun formatLspFrameworkVersion(
    name: String,
    version: String,
    versionCode: Long?,
    api: Int,
): String {
    val title = listOf(name.trim().ifBlank { "LSPosed" }, version.trim())
        .filter(String::isNotBlank).joinToString(" ")
    val build = versionCode?.takeIf { it > 0 }?.let { " ($it)" }.orEmpty()
    return "$title$build / API $api"
}

/**
 * The hook framework as the SeraphimBox app sees it under YukiHookAPI (legacy Xposed API).
 *
 * LSPosed hooks an enabled module's own process so that MODE_WORLD_READABLE preferences work
 * ("new XSharedPreferences"); opening the shared group therefore proves the module is enabled.
 */
class ModuleFramework private constructor(val preferences: SharedPreferences) {
    val frameworkName: String get() = runCatching { YukiHookAPI.Status.Executor.name }.getOrDefault("LSPosed")
    val frameworkVersion: String get() = runCatching { YukiHookAPI.Status.Executor.versionName }.getOrDefault("")
    val apiVersion: Int get() = runCatching { YukiHookAPI.Status.Executor.apiLevel }.getOrDefault(-1)
    /** True once YukiHookAPI saw the module app itself hooked (needs the module in its own scope). */
    val moduleActive: Boolean get() = runCatching { YukiHookAPI.Status.isModuleActive }.getOrDefault(false)

    companion object {
        /** Null while LSPosed has not enabled SeraphimBox: world-readable preferences are refused then. */
        @SuppressLint("WorldReadableFiles")
        @Suppress("DEPRECATION")
        fun open(context: Context, group: String): ModuleFramework? = try {
            // The hook-facing copy lives in its own file; "lsp_features" stays the app's private store.
            ModuleFramework(context.getSharedPreferences(com.mi.onextbox.lsp.yuki.ModulePreferences.SHARED_FILE, Context.MODE_WORLD_READABLE))
        } catch (_: SecurityException) {
            null
        }
    }
}

/** Live framework queries, shared with preference synchronization. */
object LspFrameworkService {
    private const val TAG = "SeraphimBox-Framework"
    private val serviceLock = Any()

    @Volatile
    private var service: ModuleFramework? = null

    fun bind(bound: ModuleFramework) {
        synchronized(serviceLock) { service = bound }
        LsposedScopeRequester.onFrameworkServiceChanged()
    }

    fun unbind(bound: ModuleFramework): Boolean {
        val removed = synchronized(serviceLock) {
            if (service !== bound) false else {
                service = null
                true
            }
        }
        if (removed) LsposedScopeRequester.onFrameworkServiceChanged()
        return removed
    }

    fun isCurrent(bound: ModuleFramework): Boolean = service === bound

    /** The legacy Xposed API has no scope requests: callers fall back to opening the LSPosed manager. */
    fun requestScopes(packages: Set<String>): Boolean {
        if (packages.isNotEmpty()) Log.i(TAG, "Add to the LSPosed scope by hand: ${packages.sorted()}")
        return false
    }

    internal fun publishIfCurrent(bound: ModuleFramework, publish: () -> Unit): Boolean =
        synchronized(serviceLock) {
            if (service !== bound) false else {
                publish()
                true
            }
        }

    fun readSnapshot(): LspFrameworkSnapshot? {
        val bound = service ?: return null
        val api = bound.apiVersion
        val version = runCatching {
            formatLspFrameworkVersion(bound.frameworkName, bound.frameworkVersion, null, api)
        }.getOrNull()
        if (!isCurrent(bound)) return null
        // Scopes come from LSPosed's database (LsposedScopeRequester); loaded targets are not reported.
        return LspFrameworkSnapshot(api, version, null, null)
    }
}

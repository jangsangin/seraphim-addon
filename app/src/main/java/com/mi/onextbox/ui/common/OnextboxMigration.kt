package com.mi.onextbox.ui.common

import android.content.Context
import android.content.SharedPreferences
import android.util.Xml
import com.mi.onextbox.lsp.LspConfig
import com.mi.onextbox.lsp.LspPreferenceStore
import com.mi.onextbox.lsp.ModernXposedPreferenceSync
import java.io.StringReader
import java.util.concurrent.TimeUnit
import org.xmlpull.v1.XmlPullParser

/**
 * One-time move from the old ONextBox app (com.mi.onextbox) to SeraphimBox: reads ONextBox's saved
 * preference files with root and writes the same values here, so features turned on there stay on.
 */
internal object OnextboxMigration {
    const val LEGACY_PACKAGE = "com.mi.onextbox"
    private const val TAG = "OnextboxMigration"
    private const val LSP_PREFS = "lsp_features"
    private const val MAX_BYTES = 2_000_000

    /** Device-protected storage holds the hook settings; credential storage holds app pages (NotiPanel, touch, ...). */
    private val legacyDirs = listOf(
        "/data/user_de/0/$LEGACY_PACKAGE/shared_prefs" to true,
        "/data/user/0/$LEGACY_PACKAGE/shared_prefs" to false,
    )

    data class Result(val ok: Boolean, val files: Int, val values: Int, val detail: String? = null)

    fun legacyInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(LEGACY_PACKAGE, 0); true
    }.getOrDefault(false)

    fun import(context: Context): Result {
        val app = context.applicationContext
        var files = 0
        var values = 0
        val seen = mutableSetOf<String>()
        for ((dir, deviceProtected) in legacyDirs) {
            val names = su("ls -1 '$dir' 2>/dev/null")?.lines()?.map { it.trim() }
                ?.filter { it.endsWith(".xml") && !skip(it) }.orEmpty()
            for (fileName in names) {
                val name = fileName.removeSuffix(".xml")
                if (!seen.add(name)) continue
                val xml = su("cat '$dir/$fileName'") ?: continue
                if (xml.length > MAX_BYTES) continue
                val map = runCatching { parse(xml) }.onFailure {
                    AppLogStore.w(TAG, "skip $fileName: $it")
                }.getOrNull() ?: continue
                if (map.isEmpty()) continue
                val target = prefsFor(app, name, deviceProtected)
                val editor = target.edit()
                map.forEach { (key, value) -> put(editor, key, value) }
                if (editor.commit()) {
                    files++
                    values += map.size
                    AppLogStore.i(TAG, "imported $fileName (${map.size} values, de=$deviceProtected)")
                } else {
                    AppLogStore.w(TAG, "write failed for $fileName")
                }
            }
        }
        if (files == 0) return Result(false, 0, 0, "no readable ONextBox settings (root?)")
        // Push the copied hook settings to the hooked apps, like a backup import does.
        val synced = runCatching { LspConfig.syncTogglesForBoot(app) }.getOrDefault(false)
        runCatching { ModernXposedPreferenceSync.syncNow(app) }
            .onFailure { AppLogStore.w(TAG, "Xposed preference sync failed: $it") }
        AppLogStore.i(TAG, "ONextBox import done: files=$files values=$values bootSync=$synced")
        return Result(true, files, values)
    }

    private fun skip(fileName: String) = fileName.startsWith("WebView") || fileName.startsWith("com.google") ||
        fileName.startsWith("androidx") || fileName.contains("crash", ignoreCase = true)

    private fun prefsFor(context: Context, name: String, deviceProtected: Boolean): SharedPreferences = when {
        name == LSP_PREFS -> LspPreferenceStore.prefs(context)
        deviceProtected -> context.createDeviceProtectedStorageContext().getSharedPreferences(name, Context.MODE_PRIVATE)
        else -> context.getSharedPreferences(name, Context.MODE_PRIVATE)
    }

    private fun put(editor: SharedPreferences.Editor, key: String, value: Any) {
        when (value) {
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is String -> editor.putString(key, value)
            is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
    }

    /** Android SharedPreferences XML: <map><boolean name= value=/><int/><long/><float/><string>..</string><set><string/></set></map>. */
    internal fun parse(xml: String): Map<String, Any> {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        val out = LinkedHashMap<String, Any>()
        var setName: String? = null
        var set: MutableSet<String>? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val name = parser.getAttributeValue(null, "name")
                val value = parser.getAttributeValue(null, "value")
                when (parser.name) {
                    "boolean" -> if (name != null && value != null) out[name] = value.toBoolean()
                    "int" -> if (name != null) value?.toIntOrNull()?.let { out[name] = it }
                    "long" -> if (name != null) value?.toLongOrNull()?.let { out[name] = it }
                    "float" -> if (name != null) value?.toFloatOrNull()?.let { out[name] = it }
                    "set" -> if (name != null) { setName = name; set = linkedSetOf() }
                    "string" -> {
                        val text = parser.nextText()
                        val current = set
                        if (current != null && name == null) current += text
                        else if (name != null) out[name] = text
                    }
                }
            } else if (event == XmlPullParser.END_TAG && parser.name == "set") {
                val n = setName
                val s = set
                if (n != null && s != null) out[n] = s
                setName = null
                set = null
            }
            event = parser.next()
        }
        return out
    }

    private fun su(command: String): String? = runCatching {
        val process = ProcessBuilder("su", "-c", command).start()
        val text = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return null
        }
        if (process.exitValue() != 0) null else text
    }.onFailure { AppLogStore.w(TAG, "su failed: $it") }.getOrNull()
}

package com.mi.onextbox.lsp.yuki

import com.highcapable.yukihookapi.YukiHookAPI
import com.highcapable.yukihookapi.annotation.xposed.InjectYukiHookWithXposed
import com.highcapable.yukihookapi.hook.xposed.proxy.IYukiHookXposedInit
import com.mi.onextbox.lsp.OosLspModuleEntry

/**
 * SeraphimBox's Xposed entry, generated into assets/xposed_init by YukiHookAPI's KSP processor
 * (class SeraphimBoxXposedInit). Every scope goes through one [OosLspModuleEntry], which picks the
 * feature hookers for the loaded package exactly as before.
 */
@InjectYukiHookWithXposed(
    modulePackageName = "com.leseraphim.seraphimbox",
    entryClassName = "SeraphimBoxXposedInit",
    isUsingXposedModuleStatus = true,
)
object HookEntry : IYukiHookXposedInit {
    private const val SYSTEM_FRAMEWORK = "android"

    @Volatile
    private var entry: OosLspModuleEntry? = null

    override fun onInit() {
        YukiHookAPI.configs {
            // Keep YukiHookAPI's own lines in the LSPosed log next to SeraphimBox's.
            debugLog {
                tag = "SeraphimBox"
                isEnable = true
            }
            isDebug = false
            // SeraphimBox publishes its settings as world-readable prefs; the data channel is not used.
            isEnableDataChannel = false
        }
    }

    override fun onHook() {
        YukiHookAPI.encase {
            // loadApp skips the zygote stage, so nothing below is created before the app process forks.
            loadApp(isExcludeSelf = true) {
                YukiHookEngine.attach(this)
                val dispatcher = entry ?: OosLspModuleEntry().also {
                    entry = it
                    it.onModuleLoaded(processName, isSystemServer = processName == SYSTEM_FRAMEWORK)
                }
                val loader = appClassLoader ?: return@loadApp
                if (packageName == SYSTEM_FRAMEWORK) {
                    // system_server loads "android" first; other processes may load it later as a package
                    // context, and framework hooks belong only to system_server.
                    if (processName == SYSTEM_FRAMEWORK && isFirstApplication) dispatcher.onSystemServerStarting(loader)
                    return@loadApp
                }
                dispatcher.onPackageReady(packageName, loader, appInfo.sourceDir.orEmpty())
            }
        }
    }
}

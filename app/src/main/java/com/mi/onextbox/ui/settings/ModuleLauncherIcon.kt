package com.mi.onextbox.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

internal object ModuleLauncherIcon {
    private fun component(context: Context) =
        ComponentName(context.packageName, "com.mi.onextbox.LauncherAlias")

    // SeraphimBox lives in Settings: the manifest ships the launcher alias disabled, so DEFAULT means hidden.
    fun hidden(context: Context): Boolean =
        context.packageManager.getComponentEnabledSetting(component(context)) !=
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun setHidden(context: Context, hidden: Boolean) {
        context.packageManager.setComponentEnabledSetting(
            component(context),
            if (hidden) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
    }
}

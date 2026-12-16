package com.mi.onextbox

import java.io.File

/** The LSPosed scope declared by the xposed_scope array (res/values/strings.xml), in LSPosed's naming ("system" = framework). */
object XposedScopeFixture {
    private const val MODULE = "com.leseraphim.seraphimbox"

    fun lines(): List<String> {
        val file = listOf(File("src/main/res/values/strings.xml"), File("app/src/main/res/values/strings.xml"))
            .first { it.isFile }
        val array = file.readText().substringAfter("<string-array name=\"xposed_scope\"").substringBefore("</string-array>")
        return Regex("<item>([^<]+)</item>").findAll(array).map { it.groupValues[1].trim() }
            .filter { it != MODULE }
            .map { if (it == "android") "system" else it }
            .toList()
    }

    fun text(): String = lines().joinToString("\n")
}

package com.jerrey.monoicon.config

import android.util.Xml
import java.io.File
import java.io.InputStream
import org.xmlpull.v1.XmlPullParser

/** HyperOS can reinstall removable system tools under /data/app without either Android system flag. */
internal object HyperOsPreinstalledApps {
    private const val REMOVABLE_LIST = "removable_apk_list"

    // The launcher's CORE_UNINSTALLED_SYSTEM_APP list remains usable when the ROM list is private.
    private val systemTools = setOf(
        "com.xiaomi.scanner", "com.miui.weather2", "com.miui.notes", "com.miui.compass",
        "com.miui.calculator", "com.xiaomi.midrop", "com.android.soundrecorder",
        "com.miui.screenrecorder", "com.miui.gallery", "com.android.deskclock",
        "com.xiaomi.calendar", "com.android.providers.downloads.ui",
    )

    // Read the device-specific additions once per process. A missing list is common on other ROMs.
    private val removablePackages: Set<String> by lazy {
        val packages = runCatching {
            val method = Class.forName("miui.util.FeatureParser").getMethod("getStringArray", String::class.java)
            (method.invoke(null, REMOVABLE_LIST) as? Array<*>)?.filterIsInstance<String>()?.toSet()
        }.getOrNull()
        if (!packages.isNullOrEmpty()) packages else runCatching {
            File("/product/etc/removable_apk_info.xml").inputStream().use(::readRemovablePackages)
        }.getOrDefault(emptySet())
    }

    fun contains(pkg: String): Boolean = pkg in systemTools || pkg in removablePackages

    /** Only package entries count. Adjacent arrays contain APK paths and other device settings. */
    internal fun readRemovablePackages(input: InputStream): Set<String> {
        val xml = Xml.newPullParser().apply { setInput(input, null) }
        val packages = mutableSetOf<String>()
        var listDepth = -1
        while (true) {
            when (xml.next()) {
                XmlPullParser.END_DOCUMENT -> return packages
                XmlPullParser.START_TAG -> when {
                    xml.name == "string-array" && xml.getAttributeValue(null, "name") == REMOVABLE_LIST ->
                        listDepth = xml.depth
                    listDepth >= 0 && xml.depth == listDepth + 1 && xml.name == "item" ->
                        xml.nextText().trim().takeIf { it.isNotEmpty() }?.let(packages::add)
                }
                XmlPullParser.END_TAG -> if (xml.depth == listDepth) listDepth = -1
            }
        }
    }
}

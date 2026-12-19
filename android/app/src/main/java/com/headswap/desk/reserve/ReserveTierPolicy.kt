package com.headswap.desk.reserve

import com.headswap.desk.desktop.DesktopAppCatalog

/** Zero balance preserves essential manual access. A tier is fixed for the current drive. */
internal object ReserveTierPolicy {
    private val maps = listOf("com.google.android.apps.maps", "com.waze", "ru.yandex.yandexnavi",
        "ru.yandex.yandexmaps", "net.osmand", "net.osmand.plus", "app.organicmaps",
        "com.here.app.maps", "com.tomtom.gplay.navapp")
    private val phones = listOf("com.google.android.dialer", "com.samsung.android.dialer",
        "com.android.dialer", "com.android.contacts")
    fun pro(seconds: Long) = seconds > 0
    fun automatic(pro: Boolean, preference: Boolean) = pro && preference
    fun mayStart(auto: Boolean, manual: Boolean, active: Boolean) = active || auto || manual

    /** Only actual enabled/exported launcher components; never classify by a displayed label. */
    fun basicEntries(entries: List<DesktopAppCatalog.Entry>, dialer: String?,
        preferredMap: String?, canonical: Map<String, String>): List<DesktopAppCatalog.Entry> {
        val valid = entries.filter { it.enabled && it.exported }
        fun first(packages: List<String>): DesktopAppCatalog.Entry? {
            for (pkg in packages.distinct()) {
                val candidates = valid.filter { it.packageName == pkg }
                val selected = candidates.firstOrNull { it.className == canonical[pkg] }
                    ?: candidates.singleOrNull()
                if (selected != null) return selected
            }
            return null
        }
        val map = first(listOfNotNull(preferredMap?.takeIf { it in maps }) + maps)
        val phone = first(listOfNotNull(dialer) + phones)
        return listOfNotNull(map, phone).distinctBy { it.packageName }
    }
}

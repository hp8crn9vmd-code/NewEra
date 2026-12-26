package com.headswap.desk.desktop

/**
 * The app icons drawn so far. The desktop reads its apps again each time it comes to the front, but an icon has to be
 * loaded and drawn again only after its app changed, after loading failed, or for another size. Main thread only.
 */
internal class IconShelf<T : Any> {
    private var icons: Map<String, T> = emptyMap()
    private var size = 0
    private val changed = HashSet<String>()

    operator fun get(key: String): T? = icons[key]

    fun packageChanged(packageName: String) { changed += packageName }

    /** What a load that starts now may keep. */
    fun reusable(forSize: Int): Map<String, T> =
        if (forSize != size) emptyMap() else icons.filterKeys { packageOf(it) !in changed }

    /** The result of a load during which no app changed. Icons that [failed] are shown, but asked for again next time. */
    fun replace(loaded: Map<String, T>, forSize: Int, failed: Set<String>) {
        icons = loaded
        size = forSize
        changed.clear()
        failed.mapTo(changed, ::packageOf)
    }

    private fun packageOf(key: String) = key.substringBefore('/')
}

package app.morphe.patches.qobuz.icon

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.resourcePatch
import org.w3c.dom.Element

private val QOBUZ_ICON_TARGET = Compatibility(
    name = "Qobuz",
    packageName = "com.qobuz.music",
    apkFileType = ApkFileType.APK,
    targets = listOf(AppTarget(version = "10.3.0.2")),
)

// Points at the white symbol already inside the app, on black, padded like the other two.
private const val ADAPTIVE = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background>
        <shape><solid android:color="#FF000000"/></shape>
    </background>
    <foreground>
        <inset android:drawable="@drawable/ic_general_qobuz" android:inset="30%"/>
    </foreground>
</adaptive-icon>
"""

private const val FALLBACK = """<?xml version="1.0" encoding="utf-8"?>
<layer-list xmlns:android="http://schemas.android.com/apk/res/android">
    <item><shape android:shape="oval"><solid android:color="#FF000000"/></shape></item>
    <item android:drawable="@drawable/ic_general_qobuz" android:top="10dp" android:bottom="10dp"
        android:left="10dp" android:right="10dp"/>
</layer-list>
"""

@Suppress("unused")
val mainIconPatch = resourcePatch(
    name = "Uniform app icon",
    description = "Gives Qobuz a single-symbol icon that matches the DJ and Playlists icons.",
) {
    compatibleWith(QOBUZ_ICON_TARGET)

    execute {
        get("res/drawable-anydpi-v26/burner_main_icon.xml")
            .apply { parentFile?.mkdirs() }.writeText(ADAPTIVE)
        get("res/drawable/burner_main_icon.xml")
            .apply { parentFile?.mkdirs() }.writeText(FALLBACK)

        document("AndroidManifest.xml").use { document ->
            fun elements(tag: String): List<Element> {
                val nodes = document.getElementsByTagName(tag)
                return (0 until nodes.length).map { nodes.item(it) as Element }
            }
            // IconDark is the default launcher entry. Gold and Light stay selectable.
            val dark = elements("activity-alias")
                .filter { it.getAttribute("android:name").endsWith(".IconDark") }
            check(dark.isNotEmpty()) { "Qobuz's default launcher entry was not found" }
            (elements("application") + dark).forEach {
                it.setAttribute("android:icon", "@drawable/burner_main_icon")
                it.setAttribute("android:roundIcon", "@drawable/burner_main_icon")
            }
        }
    }
}

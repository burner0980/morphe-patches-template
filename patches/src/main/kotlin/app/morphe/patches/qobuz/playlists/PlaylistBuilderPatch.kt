package app.morphe.patches.qobuz.playlists

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.w3c.dom.Element

private val QOBUZ_PLAYLIST_TARGET = Compatibility(
    name = "Qobuz",
    packageName = "com.qobuz.music",
    apkFileType = ApkFileType.APK,
    targets = listOf(AppTarget(version = "10.3.0.2")),
)

/** The OkHttp interceptor that adds Qobuz's app id and sign-in to requests. */
private object RequestSignerInit : Fingerprint(definingClass = "Luy1;", name = "<init>")

private val playlistScreen = resourcePatch {
    execute {
        get("res/drawable-anydpi-v26/burner_playlist_icon.xml").apply { parentFile?.mkdirs() }.writeText(PLAYLIST_ICON)
        get("res/drawable/burner_playlist_icon.xml").apply { parentFile?.mkdirs() }.writeText(PLAYLIST_ICON_OLD)
        document("AndroidManifest.xml").use { document ->
            fun element(tag: String, vararg attributes: Pair<String, String>): Element =
                document.createElement(tag).also { e ->
                    attributes.forEach { e.setAttribute("android:${it.first}", it.second) }
                }

            val activity = element(
                "activity",
                "name" to "app.morphe.extension.qobuzplaylists.PlaylistActivity",
                "label" to "Qobuz Playlists",
                "icon" to "@drawable/burner_playlist_icon",
                "roundIcon" to "@drawable/burner_playlist_icon",
                "exported" to "true",
                // Its own task, so the icon never just brings Qobuz to the front.
                "taskAffinity" to "app.morphe.qobuzplaylists",
                "launchMode" to "singleTask",
                "configChanges" to "orientation|screenSize|screenLayout|smallestScreenSize",
                "theme" to "@android:style/Theme.DeviceDefault.DayNight",
            )
            val filter = element("intent-filter")
            filter.appendChild(element("action", "name" to "android.intent.action.MAIN"))
            filter.appendChild(element("category", "name" to "android.intent.category.LAUNCHER"))
            activity.appendChild(filter)
            document.getElementsByTagName("application").item(0).appendChild(activity)
        }
    }
}

@Suppress("unused")
val playlistBuilderPatch = bytecodePatch(
    name = "Playlist builder",
    description = "Makes 1000-song playlists from Qobuz's catalogue by genre and decade.",
) {
    compatibleWith(QOBUZ_PLAYLIST_TARGET)
    extendWith("extensions/extension.mpe")
    dependsOn(playlistScreen, backgroundJob)

    execute {
        val method = RequestSignerInit.method
        val index = method.instructions.indexOfFirst {
            val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
            ref?.name == "<init>" && ref.definingClass == "Ljava/lang/Object;"
        }
        check(index >= 0) { "super() call not found" }
        method.addInstructions(
            index + 1,
            "invoke-static/range { p0 .. p0 }, " +
                "Lapp/morphe/extension/qobuzplaylists/Api;->onAuth(Ljava/lang/Object;)V",
        )
    }
}

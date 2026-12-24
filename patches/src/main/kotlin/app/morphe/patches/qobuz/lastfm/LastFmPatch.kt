package app.morphe.patches.qobuz.lastfm

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import org.w3c.dom.Element

private const val SCROBBLER = "Lapp/morphe/extension/qobuzlastfm/Scrobbler;"

private val QOBUZ_LASTFM_TARGET = Compatibility(
    name = "Qobuz",
    packageName = "com.qobuz.music",
    apkFileType = ApkFileType.APK,
    targets = listOf(AppTarget(version = "10.3.0.2")),
)

private object ScrobbleAppCreate : Fingerprint(
    definingClass = "Lcom/qobuz/android/mobile/app/QobuzApp;", name = "onCreate",
    returnType = "V", parameters = listOf(),
)

/** Local player wrapper. p1 is the ExoPlayer. */
private object ScrobblePlayerInit : Fingerprint(definingClass = "Ljo9;", name = "<init>")

private val signInScreen = resourcePatch {
    execute {
        document("AndroidManifest.xml").use { document ->
            fun element(tag: String, vararg attributes: Pair<String, String>): Element =
                document.createElement(tag).also { e ->
                    attributes.forEach { e.setAttribute("android:${it.first}", it.second) }
                }

            val activity = element(
                "activity",
                "name" to "app.morphe.extension.qobuzlastfm.LastFmActivity",
                "label" to "Qobuz Last.fm",
                "exported" to "true",
                "taskAffinity" to "app.morphe.qobuzlastfm",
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
val lastFmPatch = bytecodePatch(
    name = "Last.fm scrobbling",
    description = "Sends what you play to your Last.fm profile.",
) {
    compatibleWith(QOBUZ_LASTFM_TARGET)
    extendWith("extensions/extension.mpe")
    dependsOn(signInScreen)

    execute {
        ScrobbleAppCreate.method.addInstructions(
            0, "invoke-static/range { p0 .. p0 }, $SCROBBLER->onApp(Landroid/app/Application;)V",
        )
        ScrobblePlayerInit.method.addInstructions(
            0, "invoke-static/range { p1 .. p1 }, $SCROBBLER->onPlayer(Ljava/lang/Object;)V",
        )
    }
}

package app.morphe.patches.qobuz.stats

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

private const val RECORDER = "Lapp/morphe/extension/qobuzstats/Recorder;"

private val QOBUZ_STATS_TARGET = Compatibility(
    name = "Qobuz",
    packageName = "com.qobuz.music",
    apkFileType = ApkFileType.APK,
    targets = listOf(AppTarget(version = "10.3.0.2")),
)

private object StatsAppCreate : Fingerprint(
    definingClass = "Lcom/qobuz/android/mobile/app/QobuzApp;", name = "onCreate",
    returnType = "V", parameters = listOf(),
)

/** DefaultAudioSink.handleBuffer, read for the sample rate and bit depth. */
private object StatsAudio : Fingerprint(
    definingClass = "Llr4;", name = "m", returnType = "Z",
    parameters = listOf("I", "J", "Ljava/nio/ByteBuffer;"),
)

/** Qobuz's request signer, used to look up pictures with your sign-in. */
private object StatsSignerInit : Fingerprint(definingClass = "Luy1;", name = "<init>")

/** Local player wrapper. p1 is the ExoPlayer. */
private object StatsPlayerInit : Fingerprint(definingClass = "Ljo9;", name = "<init>")

// Points at the charts symbol already inside the app, on black like the other icons.
private const val ADAPTIVE = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background>
        <shape><solid android:color="#FF000000"/></shape>
    </background>
    <foreground>
        <inset android:drawable="@drawable/ic_auto_top_charts" android:inset="30%"/>
    </foreground>
</adaptive-icon>
"""

private const val FALLBACK = """<?xml version="1.0" encoding="utf-8"?>
<layer-list xmlns:android="http://schemas.android.com/apk/res/android">
    <item><shape android:shape="oval"><solid android:color="#FF000000"/></shape></item>
    <item android:drawable="@drawable/ic_auto_top_charts" android:top="10dp"
        android:bottom="10dp" android:left="10dp" android:right="10dp"/>
</layer-list>
"""

private val statsPage = resourcePatch {
    execute {
        get("res/drawable-anydpi-v26/burner_stats_icon.xml")
            .apply { parentFile?.mkdirs() }.writeText(ADAPTIVE)
        get("res/drawable/burner_stats_icon.xml")
            .apply { parentFile?.mkdirs() }.writeText(FALLBACK)

        document("AndroidManifest.xml").use { document ->
            fun element(tag: String, vararg attributes: Pair<String, String>): Element =
                document.createElement(tag).also { e ->
                    attributes.forEach { e.setAttribute("android:${it.first}", it.second) }
                }

            val activity = element(
                "activity",
                "name" to "app.morphe.extension.qobuzstats.StatsActivity",
                "label" to "Qobuz Stats",
                "icon" to "@drawable/burner_stats_icon",
                "roundIcon" to "@drawable/burner_stats_icon",
                "exported" to "true",
                "taskAffinity" to "app.morphe.qobuzstats",
                "launchMode" to "singleTask",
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
val listeningStatsPatch = bytecodePatch(
    name = "Listening statistics",
    description = "A page of your listening time and top artists, kept on your phone.",
) {
    compatibleWith(QOBUZ_STATS_TARGET)
    extendWith("extensions/extension.mpe")
    dependsOn(statsPage)

    execute {
        StatsAppCreate.method.addInstructions(
            0, "invoke-static/range { p0 .. p0 }, $RECORDER->onApp(Landroid/app/Application;)V",
        )
        StatsAudio.method.addInstructions(
            0, "invoke-static/range { p0 .. p0 }, $RECORDER->onAudio(Ljava/lang/Object;)V",
        )
        val signer = StatsSignerInit.method
        val superCall = signer.instructions.indexOfFirst {
            val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
            ref?.name == "<init>" && ref.definingClass == "Ljava/lang/Object;"
        }
        check(superCall >= 0) { "super() call not found" }
        signer.addInstructions(
            superCall + 1,
            "invoke-static/range { p0 .. p0 }, " +
                "Lapp/morphe/extension/qobuzstats/Art;->onAuth(Ljava/lang/Object;)V",
        )
        StatsPlayerInit.method.addInstructions(
            0, "invoke-static/range { p1 .. p1 }, $RECORDER->onPlayer(Ljava/lang/Object;)V",
        )
    }
}

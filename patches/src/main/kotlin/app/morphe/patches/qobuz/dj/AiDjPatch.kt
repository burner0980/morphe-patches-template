package app.morphe.patches.qobuz.dj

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

private const val BRIDGE = "Lapp/morphe/extension/qobuzdj/DjBridge;"

// The class names below are R8 names and are only valid for this exact build.
private val QOBUZ = Compatibility(
    name = "Qobuz",
    packageName = "com.qobuz.music",
    apkFileType = ApkFileType.APK,
    targets = listOf(AppTarget(version = "10.3.0.2")),
)

/** Builds the ExoPlayer. Called again by the extension to create the second deck. */
private object PlayerFactory : Fingerprint(
    definingClass = "Ljn9;", name = "a", returnType = "Lx46;", parameters = listOf(),
)

/** Qobuz's local player wrapper. p1 is the ExoPlayer that the user hears. */
private object LocalPlayerInit : Fingerprint(definingClass = "Ljo9;", name = "<init>")

/** Qobuz's player listener: onMediaItemTransition(reason, item). */
private object TrackTransition : Fingerprint(
    definingClass = "Lwa4;", name = "q", returnType = "V", parameters = listOf("I", "Lfka;"),
)

/** Qobuz's MediaQueueController, which can switch autoplay on. */
private object QueueControllerInit : Fingerprint(definingClass = "Lwqa;", name = "<init>")

/** Qobuz's playback settings, which hold the user's autoplay choice. */
private object PlaybackSettingsInit : Fingerprint(definingClass = "Lu7g;", name = "<init>")

/** Media3 DefaultAudioSink constructor. */
private object SinkInit : Fingerprint(definingClass = "Llr4;", name = "<init>")

/** DefaultAudioSink.handleBuffer, the PCM tap used for beat detection. */
private object HandleBuffer : Fingerprint(
    definingClass = "Llr4;", name = "m", returnType = "Z",
    parameters = listOf("I", "J", "Ljava/nio/ByteBuffer;"),
)

/** Adds the "Qobuz DJ" settings screen with its own launcher icon. */
private val settingsScreen = resourcePatch {
    execute {
        get("res/drawable-anydpi-v26/burner_dj_icon.xml").apply { parentFile?.mkdirs() }.writeText(DJ_ICON)
        get("res/drawable/burner_dj_icon.xml").apply { parentFile?.mkdirs() }.writeText(DJ_ICON_OLD)
        document("AndroidManifest.xml").use { document ->
            fun element(tag: String, vararg attributes: Pair<String, String>): Element =
                document.createElement(tag).also { e ->
                    attributes.forEach { e.setAttribute("android:${it.first}", it.second) }
                }

            val activity = element(
                "activity",
                "name" to "app.morphe.extension.qobuzdj.DjSettingsActivity",
                "label" to "Qobuz DJ",
                "icon" to "@drawable/burner_dj_icon",
                "roundIcon" to "@drawable/burner_dj_icon",
                "exported" to "true",
                "taskAffinity" to "app.morphe.qobuzdj",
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
val aiDjPatch = bytecodePatch(
    name = "AI DJ",
    description = "Crossfades and beat matches songs without touching your queue.",
) {
    compatibleWith(QOBUZ)
    extendWith("extensions/extension.mpe")
    dependsOn(settingsScreen)

    execute {
        PlayerFactory.method.addInstructions(
            0, "invoke-static/range { p0 .. p0 }, $BRIDGE->onFactory(Ljava/lang/Object;)V",
        )

        fun afterSuper(fingerprint: Fingerprint, register: String, hook: String) {
            val method = fingerprint.method
            val index = method.instructions.indexOfFirst {
                val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                ref?.name == "<init>" && ref.definingClass == "Ljava/lang/Object;"
            }
            check(index >= 0) { "super() call not found" }
            method.addInstructions(
                index + 1,
                "invoke-static/range { $register .. $register }, $BRIDGE->$hook(Ljava/lang/Object;)V",
            )
        }
        afterSuper(LocalPlayerInit, "p1", "onPlayer")
        afterSuper(SinkInit, "p0", "onSink")
        afterSuper(QueueControllerInit, "p0", "onQueueController")
        afterSuper(PlaybackSettingsInit, "p0", "onPlaybackSettings")

        TrackTransition.method.addInstructions(
            0, "invoke-static { p1 }, $BRIDGE->transitionReason(I)I\nmove-result p1",
        )

        HandleBuffer.method.addInstructions(
            0,
            "invoke-static/range { p0 .. p4 }, " +
                "$BRIDGE->onBuffer(Ljava/lang/Object;IJLjava/nio/ByteBuffer;)V",
        )
    }
}

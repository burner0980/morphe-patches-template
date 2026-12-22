package app.morphe.patches.qobuz.lyrics

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val LYRICS = "Lapp/morphe/extension/qobuzlyrics/AutoLyrics;"

private val QOBUZ_LYRICS_TARGET = Compatibility(
    name = "Qobuz",
    packageName = "com.qobuz.music",
    apkFileType = ApkFileType.APK,
    targets = listOf(AppTarget(version = "10.3.0.2")),
)

/** Full player view model. */
private object PlayerScreenInit : Fingerprint(definingClass = "Lyvc;", name = "<init>")

/** Lyrics tab view model. */
private object LyricsModelInit : Fingerprint(definingClass = "Lsx9;", name = "<init>")

/** Local player wrapper. p1 is the ExoPlayer. */
private object LyricsPlayerInit : Fingerprint(definingClass = "Ljo9;", name = "<init>")

@Suppress("unused")
val autoLyricsPatch = bytecodePatch(
    name = "Auto lyrics",
    description = "Shows lyrics in the full player when a track has them.",
) {
    compatibleWith(QOBUZ_LYRICS_TARGET)
    extendWith("extensions/extension.mpe")

    execute {
        // These view models extend other classes, so hook after whichever super() they call.
        fun capture(fingerprint: Fingerprint, hook: String) {
            val method = fingerprint.method
            val index = method.instructions.indexOfFirst {
                val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                ref?.name == "<init>" && ref.definingClass == "Ls34;"
            }
            check(index >= 0) { "super() call not found" }
            method.addInstructions(
                index + 1,
                "invoke-static/range { p0 .. p0 }, $LYRICS->$hook(Ljava/lang/Object;)V",
            )
        }
        capture(PlayerScreenInit, "onPlayerScreen")
        capture(LyricsModelInit, "onLyricsModel")

        LyricsPlayerInit.method.addInstructions(
            0, "invoke-static/range { p1 .. p1 }, $LYRICS->onPlayer(Ljava/lang/Object;)V",
        )
    }
}

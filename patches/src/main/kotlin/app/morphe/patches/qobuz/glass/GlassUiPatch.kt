package app.morphe.patches.qobuz.glass

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode

private const val GLASS = "Lapp/morphe/extension/qobuzglass/GlassTheme;"

private val QOBUZ_GLASS_TARGET = Compatibility(
    name = "Qobuz",
    packageName = "com.qobuz.music",
    apkFileType = ApkFileType.APK,
    targets = listOf(AppTarget(version = "10.3.0.2")),
)

private object AppCreate : Fingerprint(
    definingClass = "Lcom/qobuz/android/mobile/app/QobuzApp;", name = "onCreate",
    returnType = "V", parameters = listOf(),
)

/** Builds Qobuz's three colour palettes. */
private object Palettes : Fingerprint(definingClass = "Lme3;", name = "<clinit>")

/** Local player wrapper. p1 is the ExoPlayer, used to read the current artwork. */
private object GlassPlayerInit : Fingerprint(definingClass = "Ljo9;", name = "<init>")

@Suppress("unused")
val glassUiPatch = bytecodePatch(
    name = "Glass UI",
    description = "Translucent surfaces over a blurred, colour-matched copy of the artwork.",
) {
    compatibleWith(QOBUZ_GLASS_TARGET)
    extendWith("extensions/extension.mpe")

    execute {
        AppCreate.method.addInstructions(
            0, "invoke-static/range { p0 .. p0 }, $GLASS->onApp(Landroid/app/Application;)V",
        )
        Palettes.method.apply {
            val end = instructions.indexOfLast { it.opcode == Opcode.RETURN_VOID }
            check(end >= 0) { "return not found" }
            addInstructions(end, "invoke-static {}, $GLASS->onPalettes()V")
        }
        // p1 is a parameter, so it is safe to pass on before the constructor has run.
        GlassPlayerInit.method.addInstructions(
            0, "invoke-static/range { p1 .. p1 }, $GLASS->onPlayer(Ljava/lang/Object;)V",
        )
    }
}

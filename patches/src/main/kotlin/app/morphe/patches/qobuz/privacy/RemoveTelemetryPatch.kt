package app.morphe.patches.qobuz.privacy

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import org.w3c.dom.Element

private val QOBUZ_TARGET = Compatibility(
    name = "Qobuz",
    packageName = "com.qobuz.music",
    apkFileType = ApkFileType.APK,
    targets = listOf(AppTarget(version = "10.3.0.2")),
)

/** Manifest switches that each SDK documents for turning its collection off. */
private val FLAGS = mapOf(
    "firebase_analytics_collection_deactivated" to "true",
    "firebase_analytics_collection_enabled" to "false",
    "google_analytics_adid_collection_enabled" to "false",
    "google_analytics_ssaid_collection_enabled" to "false",
    "firebase_crashlytics_collection_enabled" to "false",
    "firebase_performance_collection_deactivated" to "true",
    "firebase_performance_collection_enabled" to "false",
    "com.facebook.sdk.AutoLogAppEventsEnabled" to "false",
    "com.facebook.sdk.AdvertiserIDCollectionEnabled" to "false",
)

private val PERMISSIONS = setOf(
    "com.google.android.gms.permission.AD_ID",
    "android.permission.ACCESS_ADSERVICES_AD_ID",
    "android.permission.ACCESS_ADSERVICES_ATTRIBUTION",
    "android.permission.ACCESS_ADSERVICES_TOPICS",
    "android.permission.ACCESS_ADSERVICES_CUSTOM_AUDIENCE",
)

private val manifestPatch = resourcePatch {
    execute {
        document("AndroidManifest.xml").use { document ->
            fun elements(tag: String): List<Element> {
                val nodes = document.getElementsByTagName(tag)
                return (0 until nodes.length).map { nodes.item(it) as Element }
            }

            val application = elements("application").first()
            FLAGS.forEach { (name, value) ->
                val entry = elements("meta-data").firstOrNull {
                    it.parentNode === application && it.getAttribute("android:name") == name
                } ?: document.createElement("meta-data").also {
                    it.setAttribute("android:name", name)
                    application.appendChild(it)
                }
                entry.removeAttribute("android:resource")
                entry.setAttribute("android:value", value)
            }

            elements("uses-permission")
                .filter { it.getAttribute("android:name") in PERMISSIONS }
                .forEach { it.parentNode.removeChild(it) }
        }
    }
}

private object BrazeDisabled : Fingerprint(
    definingClass = "Lcom/braze/Braze\$Companion;", name = "isDisabled",
    returnType = "Z", parameters = listOf(),
)

private object BrazeOffline : Fingerprint(
    definingClass = "Lcom/braze/Braze\$Companion;", name = "getOutboundNetworkRequestsOffline",
    returnType = "Z", parameters = listOf(),
)

@Suppress("unused")
val removeTelemetryPatch = bytecodePatch(
    name = "Remove telemetry",
    description = "Turns off Braze, Firebase and Facebook tracking. Braze messages stop too.",
) {
    compatibleWith(QOBUZ_TARGET)
    dependsOn(manifestPatch)

    execute {
        listOf(BrazeDisabled, BrazeOffline).forEach {
            it.method.addInstructions(0, "const/4 v0, 0x1\nreturn v0")
        }
    }
}

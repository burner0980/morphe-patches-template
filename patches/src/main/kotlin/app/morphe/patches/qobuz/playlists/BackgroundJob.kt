package app.morphe.patches.qobuz.playlists

import app.morphe.patcher.patch.resourcePatch
import org.w3c.dom.Element

internal val backgroundJob = resourcePatch {
    execute {
        document("AndroidManifest.xml").use { document ->
            val root = document.documentElement
            val declared = document.getElementsByTagName("uses-permission").let { nodes ->
                (0 until nodes.length).map { (nodes.item(it) as Element).getAttribute("android:name") }
            }
            listOf("FOREGROUND_SERVICE", "FOREGROUND_SERVICE_DATA_SYNC", "POST_NOTIFICATIONS", "WAKE_LOCK",
                "SYSTEM_ALERT_WINDOW")
                .map { "android.permission.$it" }
                .filterNot { it in declared }
                .forEach { name ->
                    val permission = document.createElement("uses-permission")
                    permission.setAttribute("android:name", name)
                    root.appendChild(permission)
                }

            val service = document.createElement("service")
            service.setAttribute("android:name", "app.morphe.extension.qobuzplaylists.ProgressService")
            service.setAttribute("android:exported", "false")
            service.setAttribute("android:foregroundServiceType", "dataSync")
            document.getElementsByTagName("application").item(0).appendChild(service)
        }
    }
}

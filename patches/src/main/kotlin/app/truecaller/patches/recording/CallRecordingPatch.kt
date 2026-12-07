/*
 * Copyright (C) 2026 Lokesh Sparrow
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package app.truecaller.patches.recording

import app.loki.patches.universal.addMenuFlag
import app.loki.patches.universal.menuPatch
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import app.truecaller.patches.menu.truecallerMenuEntry
import app.truecaller.patches.shared.Constants.COMPATIBILITY_TRUECALLER
import org.w3c.dom.Document
import org.w3c.dom.Element

private const val EXTENSION = "app.loki.extension"

/**
 * Permissions the recorder needs. READ_PHONE_STATE and READ_CALL_LOG are normally already Truecaller's; they are
 * only added when a future build drops one, because both the call-state broadcast and the contact name in the
 * file name depend on them.
 */
private val PERMISSIONS = listOf(
    "android.permission.RECORD_AUDIO",
    "android.permission.READ_PHONE_STATE",
    "android.permission.READ_CALL_LOG",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_MICROPHONE",
    "android.permission.POST_NOTIFICATIONS",
    // Android 9 and older need these to write and list Music/Loki Call Recordings; newer versions use MediaStore.
    "android.permission.WRITE_EXTERNAL_STORAGE",
    "android.permission.READ_EXTERNAL_STORAGE",
)

private fun Document.element(
    tag: String,
    vararg attributes: Pair<String, String>,
    children: List<Element> = emptyList(),
) = createElement(tag).also { element ->
    for ((key, value) in attributes) element.setAttribute(key, value)
    children.forEach(element::appendChild)
}

/**
 * Adds the recorder service, the call-state receiver and the history screen to Truecaller's manifest, and the flag
 * the Loki Patches screen reads. The classes themselves are compiled into the extension, which every Loki patch
 * already merges into the app.
 */
@Suppress("unused")
val callRecordingPatch = resourcePatch(
    name = "Call recording (Truecaller)",
    description = "Records calls, names each file after the caller, saves them to Music and lists them in Loki " +
        "Patches and in each contact's call history.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_TRUECALLER)
    dependsOn(menuPatch, truecallerMenuEntry)

    execute {
        document("AndroidManifest.xml").use { document ->
            val root = document.documentElement
            val declared = root.getElementsByTagName("uses-permission")
                .let { nodes ->
                    (0 until nodes.length).map {
                        (nodes.item(it) as Element).getAttribute("android:name")
                    }
                }
                .toSet()
            for (permission in PERMISSIONS) {
                if (permission in declared) continue
                root.insertBefore(
                    document.element("uses-permission", "android:name" to permission),
                    root.firstChild,
                )
            }

            val application = document.getElementsByTagName("application").item(0) as? Element
                ?: throw PatchException("Truecaller: AndroidManifest.xml has no <application>")

            application.appendChild(
                document.element(
                    "service",
                    "android:name" to "$EXTENSION.CallRecorderService",
                    "android:exported" to "false",
                    "android:foregroundServiceType" to "microphone",
                    "android:stopWithTask" to "false",
                ),
            )
            application.appendChild(
                document.element(
                    "receiver",
                    "android:name" to "$EXTENSION.CallStateReceiver",
                    "android:exported" to "false",
                    children = listOf(
                        document.element(
                            "intent-filter",
                            children = listOf(
                                document.element("action", "android:name" to "android.intent.action.PHONE_STATE"),
                                document.element(
                                    "action",
                                    "android:name" to "android.intent.action.NEW_OUTGOING_CALL",
                                ),
                            ),
                        ),
                    ),
                ),
            )
            application.appendChild(
                document.element(
                    "activity",
                    "android:name" to "$EXTENSION.CallRecordingsActivity",
                    "android:exported" to "false",
                    "android:label" to "Call recordings",
                    "android:theme" to "@android:style/Theme.DeviceDefault.DayNight",
                ),
            )

            document.addMenuFlag("app.loki.menu.callrec")
        }

        // The three-dot menu of a contact's call history. The item is added to the app's own menu, and the bytecode
        // patch in truecallerMenuEntry gives it a click listener that opens the recordings filtered by that contact.
        try {
            document("res/menu/contact_call_history_menu.xml").use { menu ->
                val root = menu.documentElement
                val items = root.getElementsByTagName("item")
                val present = (0 until items.length).any {
                    (items.item(it) as? Element)?.getAttribute("android:id") == "@id/action_recording"
                }
                if (!present) {
                    root.appendChild(
                        menu.element(
                            "item",
                            "android:id" to "@id/action_recording",
                            "android:icon" to "@drawable/ic_recordigns_border_24dp",
                            "android:title" to "View call recording",
                            "app:showAsAction" to "never",
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            // A future Truecaller may rename this menu; the item is then simply absent.
        }
    }
}

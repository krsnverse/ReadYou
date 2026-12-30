package me.ash.reader.ui.component.gecko

import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.function.Consumer
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

class GeckoAddonManager(
    private val activity: ComponentActivity,
    runtime: GeckoRuntime,
    private val onOptions: Consumer<String>,
) {
    private val controller = runtime.webExtensionController
    private var closed = false
    var extensions by mutableStateOf<List<WebExtension>>(emptyList())
        private set
    var busy by mutableStateOf(false)
        private set
    var prompt by mutableStateOf<PermissionRequest?>(null)
        private set

    data class PermissionRequest(
        val name: String,
        val details: String,
        val respond: (Boolean) -> Unit,
    )

    private fun active(action: () -> Unit) {
        activity.runOnUiThread { if (!closed && !activity.isDestroyed) action() }
    }

    private fun permissionDetails(permissions: Array<out String>, origins: Array<out String>, data: Array<out String>) =
        buildString {
            append("Requested permissions:\n")
            append((permissions.asList() + origins.asList()).joinToString("\n").ifBlank { "None" })
            if (data.isNotEmpty()) append("\n\nData collection:\n" + data.joinToString("\n"))
            append("\n\nOnly install extensions you trust. Website access may include pages where you are signed in.")
        }

    private fun ask(extension: WebExtension, permissions: Array<out String>, origins: Array<out String>,
                    data: Array<out String>, respond: (Boolean) -> Unit) {
        if (closed || prompt != null || activity.isFinishing) { respond(false); return }
        prompt = PermissionRequest(extension.metaData.name ?: extension.id,
            permissionDetails(permissions, origins, data), respond)
    }
    fun reply(allow: Boolean) {
        val request = prompt ?: return
        prompt = null
        request.respond(allow)
    }

    private val delegate = object : WebExtensionController.PromptDelegate {
        override fun onInstallPromptRequest(extension: WebExtension, permissions: Array<out String>,
            origins: Array<out String>, dataCollectionPermissions: Array<out String>): GeckoResult<WebExtension.PermissionPromptResponse> {
            val result = GeckoResult<WebExtension.PermissionPromptResponse>()
            ask(extension, permissions, origins, dataCollectionPermissions) {
                result.complete(WebExtension.PermissionPromptResponse(it, false, false))
            }
            return result
        }
        override fun onUpdatePrompt(extension: WebExtension, newPermissions: Array<out String>,
            newOrigins: Array<out String>, newDataCollectionPermissions: Array<out String>): GeckoResult<AllowOrDeny> {
            val result = GeckoResult<AllowOrDeny>()
            ask(extension, newPermissions, newOrigins, newDataCollectionPermissions) {
                result.complete(if (it) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
            }
            return result
        }
        override fun onOptionalPrompt(extension: WebExtension, permissions: Array<out String>,
            origins: Array<out String>, dataCollectionPermissions: Array<out String>): GeckoResult<AllowOrDeny> {
            val result = GeckoResult<AllowOrDeny>()
            ask(extension, permissions, origins, dataCollectionPermissions) {
                result.complete(if (it) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
            }
            return result
        }
    }

    init {
        controller.promptDelegate = delegate
        refresh()
    }

    private fun fail() = active {
        busy = false
        Toast.makeText(activity, "Add-on operation failed or was cancelled.", Toast.LENGTH_LONG).show()
    }

    fun refresh() {
        controller.list().accept({ list -> active {
            extensions = list.orEmpty().filterNot { it.isBuiltIn }
            busy = false
        } }, { fail() })
    }

    // Mozilla supplies and verifies the signed XPI. Nothing is installed until the
    // user selects the extension and confirms its permission prompt.
    fun installLocal(uri: Uri) {
        if (busy) return
        busy = true
        Thread {
            var temp: java.io.File? = null
            try {
                val file = java.io.File.createTempFile("addon-", ".xpi", activity.cacheDir)
                temp = file
                val hash = java.security.MessageDigest.getInstance("SHA-256")
                activity.contentResolver.openInputStream(uri)!!.use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(32768)
                        var total = 0
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= 32 * 1024 * 1024)
                            hash.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                    }
                }
                java.util.zip.ZipFile(file).use { require(it.getEntry("manifest.json") != null) }
                val known = hash.digest().joinToString("") { "%02x".format(it) } == "6e82c106c32703ce9da661696eaf58afea9e5e3f1ea33956e2c3b89f75808e12"
                activity.runOnUiThread {
                    if (activity.isDestroyed || activity.isFinishing) { file.delete(); return@runOnUiThread }
                    android.app.AlertDialog.Builder(activity)
                        .setTitle(if (known) "Bypass Paywalls Clean 4.5.2.4" else "Local Firefox extension")
                        .setMessage(if (known) "Matches your supplied XPI. This add-on requests cookies and access to many sites. Review permissions before allowing." else "Only continue if you trust the source of this XPI.")
                        .setOnCancelListener { file.delete(); busy = false }
                        .setNegativeButton("Cancel") { _, _ -> file.delete(); busy = false }
                        .setPositiveButton("Review") { _, _ ->
                            controller.install(Uri.fromFile(file).toString()).accept({
                                file.delete()
                                refresh()
                            }, { error ->
                                file.delete()
                                active {
                                    busy = false
                                    Toast.makeText(activity, "Gecko rejected XPI: " + (error?.javaClass?.simpleName ?: "cancelled"), Toast.LENGTH_LONG).show()
                                }
                            })
                        }.show()
                }
            } catch (_: Exception) {
                temp?.delete()
                active { busy = false; Toast.makeText(activity, "Choose a valid XPI under 32 MB", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    fun install(slug: String) {
        if (busy || slug !in setOf("ublock-origin", "violentmonkey")) return
        busy = true
        controller.install("https://addons.mozilla.org/firefox/downloads/latest/$slug/latest.xpi")
            .accept({ refresh() }, { fail() })
    }

    fun toggle(extension: WebExtension) {
        if (busy || extension.isBuiltIn) return
        busy = true
        val result = if (extension.metaData.enabled)
            controller.disable(extension, WebExtensionController.EnableSource.USER)
        else controller.enable(extension, WebExtensionController.EnableSource.USER)
        result.accept({ refresh() }, { fail() })
    }

    fun uninstall(extension: WebExtension) {
        if (busy || extension.isBuiltIn) return
        busy = true
        controller.uninstall(extension).accept({ refresh() }, { fail() })
    }

    fun isAllowedOptionsUrl(url: String): Boolean {
        val uri = Uri.parse(url)
        if (uri.scheme != "moz-extension" || uri.host == null) return false
        return extensions.any {
            it.metaData.enabled && Uri.parse(it.metaData.baseUrl).host == uri.host &&
                Uri.parse(it.metaData.baseUrl).scheme == "moz-extension"
        }
    }

    fun options(extension: WebExtension) {
        extension.metaData.optionsPageUrl?.let { if (isAllowedOptionsUrl(it)) onOptions.accept(it) }
    }

    fun close() {
        reply(false)
        closed = true
        if (controller.promptDelegate === delegate) controller.promptDelegate = null
    }
}

@Composable
fun GeckoAddonDialogs(manager: GeckoAddonManager, open: Boolean, onDismiss: () -> Unit) {
    var remove by remember { mutableStateOf<WebExtension?>(null) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) manager.installLocal(uri) }
    if (open && manager.prompt == null && remove == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Add-ons") },
            text = {
                Column(
                    Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(enabled = !manager.busy, onClick = { picker.launch(arrayOf("*/*")) }) { Text("Install extension from file (.xpi)") }
                    if (manager.extensions.isEmpty()) Text("No add-ons installed.")
                    manager.extensions.forEach { extension ->
                        Text(extension.metaData.name ?: extension.id, style = MaterialTheme.typography.titleMedium)
                        Text(if (extension.metaData.enabled) "Enabled" else "Disabled",
                            style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth()) {
                            TextButton(enabled = !manager.busy, onClick = { manager.toggle(extension) }) {
                                Text(if (extension.metaData.enabled) "Disable" else "Enable")
                            }
                            TextButton(
                                enabled = !manager.busy && extension.metaData.enabled && extension.metaData.optionsPageUrl != null,
                                onClick = { manager.options(extension); onDismiss() },
                            ) { Text("Settings") }
                            TextButton(enabled = !manager.busy, onClick = { remove = extension }) { Text("Remove") }
                        }
                        HorizontalDivider()
                    }
                    if (manager.busy) Text("Working…")
                    Text("Available from Mozilla Add-ons", style = MaterialTheme.typography.labelLarge)
                    if (manager.extensions.none { it.id == "uBlock0@raymondhill.net" }) {
                        TextButton(enabled = !manager.busy, onClick = { manager.install("ublock-origin") }) { Text("Install uBlock Origin") }
                    }
                    if (manager.extensions.none { it.id == "{aecec67f-0d10-4fa7-b7c7-609a2db280cf}" }) {
                        TextButton(enabled = !manager.busy, onClick = { manager.install("violentmonkey") }) { Text("Install Violentmonkey") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        )
    }
    manager.prompt?.let { request ->
        AlertDialog(
            onDismissRequest = { manager.reply(false) },
            title = { Text(request.name) },
            text = { Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                Text(request.details)
            } },
            confirmButton = { TextButton(onClick = { manager.reply(true) }) { Text("Allow") } },
            dismissButton = { TextButton(onClick = { manager.reply(false) }) { Text("Cancel") } },
        )
    }
    remove?.let { extension ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("Remove add-on?") },
            text = { Text("This also deletes its settings and local data.") },
            confirmButton = { TextButton(onClick = { remove = null; manager.uninstall(extension) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } },
        )
    }
}

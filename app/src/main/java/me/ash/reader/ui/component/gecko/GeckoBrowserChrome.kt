package me.ash.reader.ui.component.gecko

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.function.Consumer
import me.ash.reader.R
import me.ash.reader.infrastructure.preference.LocalDarkTheme
import me.ash.reader.infrastructure.preference.SettingsProvider
import me.ash.reader.ui.theme.AppTheme
import org.mozilla.geckoview.GeckoView

/** Observable native browser state, owned by the activity and updated by Gecko delegates. */
class GeckoChromeState(initialUrl: String) {
    var url by mutableStateOf(initialUrl)
    var backAvailable by mutableStateOf(false)
    var forwardAvailable by mutableStateOf(false)
    var scriptReady by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var progress by mutableIntStateOf(0)
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface GeckoBrowserSettingsEntryPoint {
    fun settingsProvider(): SettingsProvider
}

/** Compose browser chrome using the same theme and user settings as Read You. */
object GeckoBrowserChrome {
    @JvmStatic
    fun install(
        activity: ComponentActivity,
        geckoView: GeckoView,
        state: GeckoChromeState,
        addons: GeckoAddonManager,
        canReadArticle: Boolean,
        onReadArticle: Runnable,
        onClose: Runnable,
        onBack: Runnable,
        onForward: Runnable,
        onReload: Runnable,
        onStop: Runnable,
        onScriptTest: Runnable,
        onNavigate: Consumer<String>,
    ) {
        activity.enableEdgeToEdge()
        val settings = runCatching {
            EntryPointAccessors.fromApplication(
                activity.applicationContext,
                GeckoBrowserSettingsEntryPoint::class.java,
            ).settingsProvider()
        }.getOrNull()

        activity.setContent {
            val content: @Composable () -> Unit = {
                val dark = LocalDarkTheme.current.isDarkTheme()
                val view = LocalView.current
                SideEffect {
                    val controller = WindowCompat.getInsetsController(activity.window, view)
                    controller.isAppearanceLightStatusBars = !dark
                    controller.isAppearanceLightNavigationBars = !dark
                }
                AppTheme(useDarkTheme = dark) {
                    GeckoBrowserScreen(
                        context = activity,
                        geckoView = geckoView,
                        state = state,
                        addons = addons,
                        canReadArticle = canReadArticle,
                        onReadArticle = onReadArticle::run,
                        onClose = onClose::run,
                        onBack = onBack::run,
                        onForward = onForward::run,
                        onReload = onReload::run,
                        onStop = onStop::run,
                        onScriptTest = onScriptTest::run,
                        onNavigate = onNavigate::accept,
                    )
                }
            }
            if (settings != null) settings.ProvidesSettings(content) else content()
        }
    }
}

@Composable
private fun GeckoBrowserScreen(
    context: Context,
    geckoView: GeckoView,
    state: GeckoChromeState,
    addons: GeckoAddonManager,
    canReadArticle: Boolean,
    onReadArticle: () -> Unit,
    onClose: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onStop: () -> Unit,
    onScriptTest: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var addonsOpen by remember { mutableStateOf(false) }
    var addressDialog by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    val visibleHost = remember(state.url) {
        val uri = Uri.parse(state.url)
        uri.host ?: state.url
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.close))
                }
                IconButton(onClick = onBack, enabled = state.backAvailable) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.gecko_back))
                }
                Surface(
                    onClick = {
                        input = state.url
                        addressDialog = true
                    },
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f).height(44.dp),
                    enabled = true,
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Public,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = visibleHost,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                IconButton(onClick = if (state.loading) onStop else onReload) {
                    Icon(
                        if (state.loading) Icons.Rounded.Stop else Icons.Rounded.Refresh,
                        stringResource(if (state.loading) R.string.gecko_stop else R.string.gecko_reload),
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, stringResource(R.string.gecko_menu))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.gecko_forward)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowForward, null) },
                            enabled = state.forwardAvailable,
                            onClick = { menuOpen = false; onForward() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.gecko_copy_link)) },
                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                            onClick = {
                                menuOpen = false
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                clipboard?.setPrimaryClip(ClipData.newPlainText("URL", state.url))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.share)) },
                            leadingIcon = { Icon(Icons.Rounded.Share, null) },
                            onClick = {
                                menuOpen = false
                                val send = Intent(Intent.ACTION_SEND)
                                    .setType("text/plain")
                                    .putExtra(Intent.EXTRA_TEXT, state.url)
                                context.startActivity(Intent.createChooser(send, null))
                            },
                        )
                        HorizontalDivider()
                        if (canReadArticle) DropdownMenuItem(
                            text = { Text("Read in Read You") },
                            enabled = !state.loading,
                            onClick = { menuOpen = false; onReadArticle() },
                        )
                        DropdownMenuItem(
                            text = { Text("Add-ons") },
                            leadingIcon = { Icon(Icons.Rounded.Extension, null) },
                            onClick = { menuOpen = false; addonsOpen = true; addons.refresh() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.gecko_script_test)) },
                            leadingIcon = { Icon(Icons.Rounded.Extension, null) },
                            enabled = state.scriptReady,
                            onClick = { menuOpen = false; onScriptTest() },
                        )
                    }
                }
            }
            Box(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                if (state.loading) {
                    LinearProgressIndicator(
                        progress = { state.progress.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                    )
                } else {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
            AndroidView(
                factory = { geckoView },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }

    GeckoAddonDialogs(addons, addonsOpen, onDismiss = { addonsOpen = false })
    if (addressDialog) {
        val destination = input.trim().let {
            if (it.contains("://")) it else "https://$it"
        }
        val valid = GeckoBrowserActivity.isWebUrl(destination)
        AlertDialog(
            onDismissRequest = { addressDialog = false },
            title = { Text(stringResource(R.string.gecko_edit_address)) },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = false,
                    label = { Text(stringResource(R.string.gecko_web_address)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = input.isNotBlank() && valid,
                    onClick = {
                        addressDialog = false
                        onNavigate(destination)
                    },
                ) { Text(stringResource(R.string.go_to)) }
            },
            dismissButton = {
                TextButton(onClick = { addressDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

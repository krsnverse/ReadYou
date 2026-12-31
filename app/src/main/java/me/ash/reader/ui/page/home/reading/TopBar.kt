package me.ash.reader.ui.page.home.reading

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuOpen
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MenuOpen
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import me.ash.reader.R
import me.ash.reader.infrastructure.preference.LocalReadingPageTonalElevation
import me.ash.reader.infrastructure.preference.LocalSharedContent
import me.ash.reader.infrastructure.preference.ReadingPageTonalElevationPreference
import me.ash.reader.ui.component.base.FeedbackIconButton
import me.ash.reader.ui.component.gecko.GeckoBrowserActivity
import me.ash.reader.ui.page.adaptive.NavigationAction

private val sizeSpec = spring<IntSize>(stiffness = 700f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(
    isShow: Boolean,
    isScrolled: Boolean = false,
    title: String? = "",
    link: String? = "",
    navigationAction: NavigationAction,
    onClick: (() -> Unit)? = null,
    onNavButtonClick: (NavigationAction) -> Unit = {},
    onOpenBrowser: ((String) -> Unit)? = null,
    onSharePdf: (() -> Unit)? = null,
    onNavigateToStylePage: () -> Unit,
) {
    val context = LocalContext.current
    val zotero = remember { androidx.compose.runtime.mutableStateOf(false) }
    if (zotero.value) ZoteroSettings { zotero.value = false }
    val sharedContent = LocalSharedContent.current
    val isOutlined =
        LocalReadingPageTonalElevation.current == ReadingPageTonalElevationPreference.Outlined

    val containerColor by
        animateColorAsState(
            with(MaterialTheme.colorScheme) {
                if (isOutlined || !isScrolled) surface else surfaceContainer
            },
            label = "",
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        )

    Box(modifier = Modifier.fillMaxSize().zIndex(1f), contentAlignment = Alignment.TopCenter) {
        Column(modifier = Modifier.drawBehind { drawRect(containerColor) }) {
            Spacer(
                modifier =
                    Modifier.fillMaxWidth()
                        .height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding())
            )
            AnimatedVisibility(
                visible = isShow,
                enter = expandVertically(expandFrom = Alignment.Bottom, animationSpec = sizeSpec),
                exit = shrinkVertically(shrinkTowards = Alignment.Bottom, animationSpec = sizeSpec),
            ) {
                TopAppBar(
                    title = {},
                    modifier =
                        if (onClick == null) Modifier
                        else
                            Modifier.clickable(
                                onClick = onClick,
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                            ),
                    windowInsets = WindowInsets(0.dp),
                    navigationIcon = {
                        val imageVector =
                            when (navigationAction) {
                                NavigationAction.Close -> Icons.Rounded.Close
                                NavigationAction.HideList -> Icons.AutoMirrored.Rounded.MenuOpen
                                NavigationAction.ExpandList -> Icons.Rounded.Menu
                            }
                        val contentDescription =
                            when (navigationAction) {
                                NavigationAction.Close -> stringResource(R.string.close)
                                NavigationAction.HideList -> "Hide list"
                                NavigationAction.ExpandList -> "Expand list"
                            }
                        FeedbackIconButton(
                            imageVector = imageVector,
                            contentDescription = contentDescription,
                            tint = MaterialTheme.colorScheme.onSurface,
                        ) {
                            onNavButtonClick(navigationAction)
                        }
                    },
                    actions = {
                        if (GeckoBrowserActivity.isWebUrl(link)) {
                            FeedbackIconButton(
                                modifier = Modifier.size(22.dp),
                                imageVector = Icons.Outlined.Language,
                                contentDescription = stringResource(R.string.open_in_gecko),
                                tint = MaterialTheme.colorScheme.onSurface,
                            ) {
                                link?.let { url ->
                                    if (onOpenBrowser != null) onOpenBrowser(url)
                                    else GeckoBrowserActivity.open(context, url)
                                }
                            }
                        }
                        FeedbackIconButton(
                            modifier = Modifier.size(22.dp),
                            imageVector = Icons.Outlined.Palette,
                            contentDescription = stringResource(R.string.style),
                            tint = MaterialTheme.colorScheme.onSurface,
                        ) {
                            onNavigateToStylePage()
                        }
                        androidx.compose.foundation.layout.Box {
                            val menu = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                            FeedbackIconButton(
                                modifier = Modifier.size(20.dp),
                                imageVector = Icons.Outlined.Share,
                                contentDescription = stringResource(R.string.share),
                                tint = MaterialTheme.colorScheme.onSurface,
                            ) { menu.value = true }
                            androidx.compose.material3.DropdownMenu(
                                expanded = menu.value,
                                onDismissRequest = { menu.value = false },
                            ) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { androidx.compose.material3.Text("Zotero sync settings") },
                                    onClick = { menu.value = false; zotero.value = true },
                                )
                                institutionalLink(link.orEmpty())?.let { destination ->
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { androidx.compose.material3.Text("Open through JMI") },
                                        onClick = { menu.value = false; onOpenBrowser?.invoke(destination) },
                                    )
                                }
                                if (researchLink(link.orEmpty()) != null)
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { androidx.compose.material3.Text("Save to Zotero") },
                                    enabled = researchLink(link.orEmpty()) != null,
                                    onClick = { menu.value = false; savePaper(context, link.orEmpty()) },
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { androidx.compose.material3.Text("Translate public URL · Google") },
                                    onClick = {
                                        menu.value = false
                                        val target = android.net.Uri.parse("https://translate.google.com/translate")
                                            .buildUpon().appendQueryParameter("sl","auto")
                                            .appendQueryParameter("tl","hi").appendQueryParameter("u",publicArticle(link.orEmpty())).build()
                                        me.ash.reader.ui.component.gecko.GeckoBrowserActivity.open(context,target.toString())
                                    },
                                    enabled = publicArticle(link.orEmpty()) != null,
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { androidx.compose.material3.Text("Share link") },
                                    onClick = {
                                        menu.value = false
                                        sharedContent.share(context, title, link)
                                    },
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { androidx.compose.material3.Text("Share as PDF") },
                                    enabled = onSharePdf != null,
                                    onClick = { menu.value = false; onSharePdf?.invoke() },
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            }
            if (isOutlined && isScrolled) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    thickness = 0.5f.dp,
                )
            }
        }
    }
}


private fun publicArticle(url: String): String? {
    val uri = android.net.Uri.parse(url)
    val host = uri.host?.lowercase() ?: return null
    if (uri.scheme != "https" || uri.userInfo != null || host.endsWith("mapmyaccess.com") ||
        host.endsWith("microsoftonline.com") || host == "www.proquest.com" ||
        uri.query != null || !host.contains('.') || uri.path.isNullOrBlank()) return null
    return uri.buildUpon().fragment(null).build().toString()
}

internal fun researchLink(url: String): String? {
    val uri = android.net.Uri.parse(url)
    val host = uri.host?.lowercase() ?: return null
    if (uri.scheme != "https" || uri.userInfo != null) return null
    val sources = listOf("sciencedirect.com","springer.com","oup.com","wiley.com","jstor.org",
        "cambridge.org","sagepub.com","tandfonline.com","doi.org","aeaweb.org","nature.com",
        "nber.org","arxiv.org","repec.org","ssrn.com","federalreserve.gov","uchicago.edu")
    val path = uri.path.orEmpty()
    val doi = Regex("""10\.\d{4,9}/[-._;()/:a-zA-Z0-9]+""").find(path)?.value
    if (doi != null) return "https://doi.org/" + doi.removeSuffix(".pdf")
    if (sources.none { host == it || host.endsWith(".$it") }) return null
    val clean = uri.buildUpon().clearQuery().fragment(null)
    if (host.endsWith("ssrn.com")) {
        val id = uri.getQueryParameter("abstract_id")?.toLongOrNull() ?: return null
        clean.appendQueryParameter("abstract_id",id.toString())
    }
    if (host.endsWith("aeaweb.org") && uri.getQueryParameter("id") != null)
        return uri.getQueryParameter("id")?.takeIf { it.matches(Regex("""10\.\d{4,9}/[-._;()/:a-zA-Z0-9]+""")) }?.let { "https://doi.org/$it" }
    return clean.build().toString()
}

internal fun savePaper(context: android.content.Context, url: String) {
    val paper = researchLink(url) ?: return
    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
        .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, paper)
        .setPackage("org.zotero.android")
    try { context.startActivity(send) }
    catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context,"Zotero unavailable. Choose an app to save the link.",android.widget.Toast.LENGTH_LONG).show()
        context.startActivity(android.content.Intent.createChooser(send.setPackage(null),"Save paper"))
    }
}

private fun institutionalLink(url: String): String? {
    val uri = android.net.Uri.parse(url)
    val host = uri.host?.lowercase() ?: return null
    if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1 ||
        uri.queryParameterNames.any { it.lowercase() in setOf("ticket","accountid","parentsessionid","ezproxy","code","token","access_token") }) return null
    val publisher = when (host) {
        "academic.oup.com", "www.sciencedirect.com", "onlinelibrary.wiley.com",
        "www.jstor.org", "www.cambridge.org", "link.springer.com", "journals.sagepub.com",
        "www.tandfonline.com", "www.epw.in" -> host
        "sciencedirect.com", "jstor.org", "cambridge.org", "epw.in" -> "www.$host"
        else -> return null
    }
    return uri.buildUpon().authority(publisher.replace('.', '-') + ".jmi.mapmyaccess.com").build().toString()
}

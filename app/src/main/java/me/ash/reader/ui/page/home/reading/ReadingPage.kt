package me.ash.reader.ui.page.home.reading

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.core.net.toUri
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.coroutines.launch
import me.ash.reader.R
import me.ash.reader.ui.component.gecko.GeckoBrowserActivity
import me.ash.reader.infrastructure.android.TextToSpeechManager
import me.ash.reader.infrastructure.preference.LocalPullToSwitchArticle
import me.ash.reader.infrastructure.preference.LocalReadingAutoHideToolbar
import me.ash.reader.infrastructure.preference.LocalReadingBoldCharacters
import me.ash.reader.infrastructure.preference.LocalReadingTextLineHeight
import me.ash.reader.infrastructure.preference.not
import me.ash.reader.ui.ext.collectAsStateValue
import me.ash.reader.ui.ext.showToast
import me.ash.reader.ui.page.adaptive.ArticleListReaderViewModel
import me.ash.reader.ui.page.adaptive.NavigationAction
import me.ash.reader.ui.page.adaptive.ReaderState
import me.ash.reader.ui.page.home.reading.tts.TtsButton

private const val UPWARD = 1
private const val DOWNWARD = -1

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterialApi::class)
@Composable
fun ReadingPage(
    //    navController: NavHostController,
    viewModel: ArticleListReaderViewModel,
    navigationAction: NavigationAction,
    onLoadArticle: (String, Int) -> Unit,
    onNavAction: (NavigationAction) -> Unit,
    onNavigateToStylePage: () -> Unit,
) {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val fallbackUriHandler = LocalUriHandler.current
    val isPullToSwitchArticleEnabled = LocalPullToSwitchArticle.current.value
    val readingUiState = viewModel.readingUiState.collectAsStateValue()
    val readerState = viewModel.readerStateStateFlow.collectAsStateValue()
    var voices by remember { mutableStateOf(false) }
    if (voices) viewModel.textToSpeechManager.NarratorSheet { voices = false }
    val activeList = remember(readerState.articleId, readerState.content) { arrayOfNulls<LazyListState>(1) }
    fun speakVisible() {
        val visible = activeList[0]?.layoutInfo?.visibleItemsInfo.orEmpty()
        val spoken = visible.firstNotNullOfOrNull { item ->
            (item.contentType as? me.ash.reader.ui.component.reader.SpeechBlock)
                ?.remaining((-item.offset).coerceAtLeast(0))?.takeIf { it.isNotBlank() }
        }
        if (spoken != null) viewModel.textToSpeechManager.readRendered(spoken)
        else viewModel.textToSpeechManager.readHtml(cleanReadingHtml(
            readerState.content.text.orEmpty(), readerState.author, readerState.link, readerState.feedName, readerState.title
        ))
    }
    val boldCharacters = LocalReadingBoldCharacters.current
    val coroutineScope = rememberCoroutineScope()
    var background by remember { mutableStateOf<GeckoBrowserActivity.BackgroundReader?>(null) }
    var status by remember(readerState.articleId) { mutableStateOf("Feed or saved article") }
    fun fetchReader() {
        val id = readerState.articleId ?: return
        val url = readerState.link ?: return
        if (!GeckoBrowserActivity.isWebUrl(url)) return
        background?.close()
        status = "Reading in Gecko…"
        val start = android.os.SystemClock.elapsedRealtime()
        runCatching {
            background = GeckoBrowserActivity.BackgroundReader(context, url) { html, reason ->
                background = null
                status = "$reason · ${(android.os.SystemClock.elapsedRealtime()-start)/1000}s"
                if (!html.isNullOrBlank()) viewModel.renderBrowserContent(id, html)
                else android.widget.Toast.makeText(context, reason, android.widget.Toast.LENGTH_LONG).show()
            }
        }.onFailure { status = "Browser unavailable"; viewModel.renderFullContent() }
    }
    androidx.compose.runtime.DisposableEffect(readerState.articleId) {
        onDispose { background?.close(); background = null }
    }
    LaunchedEffect(readerState.articleId, readerState.link) {
        kotlinx.coroutines.delay(750)
        val host = readerState.link?.toUri()?.host.orEmpty()
        if (background == null && readerState.content is ReaderState.Description &&
            (host == "www.epw.in" || host == "epw.in" || host == "medium.com" || host.endsWith(".medium.com") ||
            context.getSharedPreferences("readerRoutes",0).all.keys.any { it.startsWith("$host -> ") })) fetchReader()
    }
    val browserLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val id = result.data?.getStringExtra(GeckoBrowserActivity.RESULT_ARTICLE_ID)
            val token = result.data?.getStringExtra(GeckoBrowserActivity.RESULT_ARTICLE_HTML)
            if (id != null && token != null) coroutineScope.launch {
                val html = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    GeckoBrowserActivity.consumeArticle(context, token)
                }
                if (!html.isNullOrBlank()) viewModel.renderBrowserContent(id, html)
                else android.widget.Toast.makeText(context,"Article expired. Open the source again.",android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    // Never carry a hidden-toolbar state from an outgoing article to the next one.
    var isReaderScrollingDown by remember(readerState.articleId) { mutableStateOf(false) }
    var showFullScreenImageViewer by remember { mutableStateOf(false) }

    var currentImageData by remember { mutableStateOf(ImageData()) }

    val isShowToolBar =
        if (LocalReadingAutoHideToolbar.current.value) {
            readerState.articleId != null && !isReaderScrollingDown
        } else {
            true
        }

    var showTopDivider by remember(readerState.articleId) { mutableStateOf(false) }

    //    LaunchedEffect(readerState.listIndex) {
    //        readerState.listIndex?.let {
    //            navController.previousBackStackEntry?.savedStateHandle?.set("articleIndex", it)
    //        }
    //    }

    var bringToTop by remember { mutableStateOf(false) }

    val paperSnackbar = remember { androidx.compose.material3.SnackbarHostState() }
    Scaffold(
        snackbarHost = { androidx.compose.material3.SnackbarHost(paperSnackbar) },
        containerColor = MaterialTheme.colorScheme.surface,
        content = { paddings ->
            Box(modifier = Modifier.fillMaxSize()) {
                if (readerState.articleId != null) {
                    if (background != null && readerState.content !is ReaderState.Description) androidx.compose.material3.LinearProgressIndicator()
                    TopBar(
                        isShow = isShowToolBar,
                        onSharePdf = if (readerState.content.text.isNullOrBlank()) null else ({
                            coroutineScope.launch {
                                shareArticlePdf(context, readerState.title.orEmpty(), readerState.feedName,
                                    readerState.author, readerState.link, readerState.publishedDate,
                                    readerState.content.text.orEmpty())
                            }
                            Unit
                        }),
                        isScrolled = showTopDivider,
                        title = readerState.title,
                        link = readerState.link,
                        onClick = {
                            bringToTop = true
                            android.widget.Toast.makeText(context, status, android.widget.Toast.LENGTH_LONG).show()
                        },
                        navigationAction = navigationAction,
                        onNavButtonClick = onNavAction,
                        onNavigateToStylePage = onNavigateToStylePage,
                        onOpenBrowser = { url ->
                            readerState.articleId?.let { id ->
                                browserLauncher.launch(GeckoBrowserActivity.readerIntent(context, url, id))
                            }
                        },
                    )
                }

                val isNextArticleAvailable = readerState.nextArticle != null
                val isPreviousArticleAvailable = readerState.previousArticle != null

                if (readerState.articleId != null) {
                    // Content
                    AnimatedContent(
                        targetState = readerState,
                        transitionSpec = {
                            val direction =
                                when {
                                    initialState.nextArticle?.articleId == targetState.articleId ->
                                        UPWARD
                                    initialState.previousArticle?.articleId ==
                                        targetState.articleId -> DOWNWARD
                                    initialState.articleId == targetState.articleId -> {
                                        when (targetState.content) {
                                            is ReaderState.Description -> DOWNWARD
                                            else -> UPWARD
                                        }
                                    }

                                    else -> UPWARD
                                }
                            val exit = 100
                            val enter = exit * 2
                            (slideInVertically(
                                initialOffsetY = { (it * 0.2f * direction).toInt() },
                                animationSpec =
                                    spring(
                                        dampingRatio = .9f,
                                        stiffness = Spring.StiffnessLow,
                                        visibilityThreshold = IntOffset.VisibilityThreshold,
                                    ),
                            ) +
                                fadeIn(
                                    tween(
                                        delayMillis = exit,
                                        durationMillis = enter,
                                        easing = LinearOutSlowInEasing,
                                    )
                                )) togetherWith
                                (slideOutVertically(
                                    targetOffsetY = { (it * -0.2f * direction).toInt() },
                                    animationSpec =
                                        spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessLow,
                                            visibilityThreshold = IntOffset.VisibilityThreshold,
                                        ),
                                ) +
                                    fadeOut(
                                        tween(durationMillis = exit, easing = FastOutLinearInEasing)
                                    ))
                        },
                        label = "",
                    ) {
                        it
                            .run {
                                val state =
                                    rememberPullToLoadState(
                                        key = content,
                                        onLoadNext =
                                            if (isNextArticleAvailable) {
                                                {
                                                    val (id, index) = readerState.nextArticle
                                                    onLoadArticle(id, index)
                                                }
                                            } else null,
                                        onLoadPrevious =
                                            if (isPreviousArticleAvailable) {
                                                {
                                                    val (id, index) = readerState.previousArticle
                                                    onLoadArticle(id, index)
                                                }
                                            } else null,
                                    )

                                val listState =
                                    rememberSaveable(
                                        inputs = arrayOf(content),
                                        saver = LazyListState.Saver,
                                    ) {
                                        LazyListState()
                                    }

                                androidx.compose.runtime.SideEffect {
                                    if (articleId == readerState.articleId && content == readerState.content) activeList[0] = listState
                                }
                                val scrollState = rememberScrollState()
                                val current = readingUiState.articleWithFeed
                                if (current != null && articleId != null && current.article.id == articleId &&
                                    articleId == readerState.articleId && content == readerState.content &&
                                    background == null && (content is ReaderState.FullContent || (content is ReaderState.Description && content.text.orEmpty().length > 1100))) {
                                    TrackReading(current.feed.accountId,articleId,current.feed.id,current.feed.name,title.orEmpty(),
                                        content.text.orEmpty(),listState,scrollState,readingUiState.isStarred)
                                }
                                val isAtTop = scrollState.value == 0 && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                                LaunchedEffect(articleId, isAtTop) {
                                    if (articleId == readerState.articleId && isAtTop) isReaderScrollingDown = false
                                }

                                val scope = rememberCoroutineScope()

                                LaunchedEffect(bringToTop) {
                                    if (bringToTop) {
                                        scope
                                            .launch {
                                                if (scrollState.value != 0) {
                                                    scrollState.animateScrollTo(0)
                                                } else if (listState.firstVisibleItemIndex != 0) {
                                                    listState.animateScrollToItem(0)
                                                }
                                            }
                                            .invokeOnCompletion { bringToTop = false }
                                    }
                                }

                                showTopDivider =
                                    snapshotFlow {
                                            scrollState.value >= 120 ||
                                                listState.firstVisibleItemIndex != 0
                                        }
                                        .collectAsStateValue(initial = false)

                                CompositionLocalProvider(
                                    LocalTextStyle provides
                                        LocalTextStyle.current.run {
                                            merge(
                                                lineHeight =
                                                    if (lineHeight.isSpecified)
                                                        (lineHeight.value *
                                                                LocalReadingTextLineHeight.current)
                                                            .sp
                                                    else TextUnit.Unspecified
                                            )
                                        }
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Content(
                                            modifier =
                                                Modifier.pullToLoad(
                                                    state = state,
                                                    onScroll = { f ->
                                                        if (articleId == readerState.articleId && abs(f) > 2f) {
                                                            val hasScrolled = scrollState.value > 32 || listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 32
                                                            isReaderScrollingDown = hasScrolled && f < 0f
                                                        }
                                                    },
                                                    enabled = isPullToSwitchArticleEnabled,
                                                ),
                                            contentPadding = paddings,
                                            content = content.text ?: "",
                                            feedName = feedName,
                                            title = title.toString(),
                                            author = author,
                                            link = link,
                                            publishedDate = publishedDate,
                                            isLoading = content is ReaderState.Loading || (background != null && content is ReaderState.Description && articleId == readerState.articleId),
                                            scrollState = scrollState,
                                            listState = listState,
                                            onOpenLink = { url ->
                                                // Headline and exact original article links retain the native-reader result path.
                                                // Other HTTP(S) links still open Gecko, but cannot replace this article's content.
                                                if (GeckoBrowserActivity.isWebUrl(url)) {
                                                    val originalLink = link
                                                    val originalId = articleId
                                                    val sameArticle = originalLink != null && url.toUri().buildUpon().fragment(null).build() == originalLink.toUri().buildUpon().fragment(null).build()
                                                    if (sameArticle && originalId != null && originalId == readerState.articleId) {
                                                        browserLauncher.launch(GeckoBrowserActivity.readerIntent(context, url, originalId))
                                                    } else {
                                                        GeckoBrowserActivity.open(context, url)
                                                    }
                                                } else {
                                                    fallbackUriHandler.openUri(url)
                                                }
                                            },
                                            onImageClick = { imgUrl, altText ->
                                                currentImageData = ImageData(imgUrl, altText)
                                                showFullScreenImageViewer = true
                                            },
                                        )
                                        PullToLoadIndicator(
                                            state = state,
                                            canLoadPrevious = isPreviousArticleAvailable,
                                            canLoadNext = isNextArticleAvailable,
                                        )
                                    }
                                }
                            }
                    }
                }
                // Bottom Bar
                if (readerState.articleId != null) {
                    BottomBar(
                        isShow = isShowToolBar,
                        isUnread = readingUiState.isUnread,
                        isStarred = readingUiState.isStarred,
                        isNextArticleAvailable = isNextArticleAvailable,
                        isFullContent =
                            readerState.content is ReaderState.FullContent ||
                                readerState.content is ReaderState.Error,
                        isBoldCharacters = boldCharacters.value,
                        onUnread = { viewModel.updateReadStatus(it) },
                        onStarred = { starred ->
                            viewModel.updateStarredStatus(starred)
                            val paper = readerState.link.orEmpty()
                            if (starred && queuePaper(context,paper,readerState.title.orEmpty(),readerState.feedName.orEmpty())) {
                                coroutineScope.launch { paperSnackbar.showSnackbar("Zotero sync requested") }
                            } else if (starred && researchLink(paper) != null) {
                                coroutineScope.launch {
                                    if (paperSnackbar.showSnackbar("Paper starred", "Save to Zotero",
                                        duration = androidx.compose.material3.SnackbarDuration.Long) ==
                                        androidx.compose.material3.SnackbarResult.ActionPerformed) savePaper(context, paper)
                                }
                            }
                        },
                        onNextArticle = {
                            readerState.nextArticle?.let {
                                val (id, index) = it
                                onLoadArticle(id, index)
                            }
                        },
                        onFullContent = {
                            if (it) fetchReader()
                            else viewModel.renderDescriptionContent()
                        },
                        onBoldCharacters = { (!boldCharacters).put(context, coroutineScope) },
                        onReadAloud = {
                            speakVisible()
                        },
                        ttsButton = {
                            TtsButton(
                                voicePicker = { voices = true },
                                onClick = {
                                    when (it) {
                                        TextToSpeechManager.State.Error -> {
                                            context.showToast("TextToSpeech initialization failed")
                                        }

                                        TextToSpeechManager.State.Idle -> {
                                            speakVisible()
                                        }

                                        is TextToSpeechManager.State.Reading -> {
                                            viewModel.textToSpeechManager.stop()
                                        }

                                        TextToSpeechManager.State.Preparing -> {
                                            /* no-op */
                                        }
                                    }
                                },
                                state =
                                    viewModel.textToSpeechManager.stateFlow.collectAsStateValue(),
                            )
                        },
                    )
                }
            }
        },
    )
    if (showFullScreenImageViewer) {

        ReaderImageViewer(
            imageData = currentImageData,
            onDownloadImage = {
                viewModel.downloadImage(
                    it,
                    onSuccess = { context.showToast(context.getString(R.string.image_saved)) },
                    onFailure = {
                        // FIXME: crash the app for error report
                        th ->
                        throw th
                    },
                )
            },
            onDismissRequest = { showFullScreenImageViewer = false },
        )
    }
}

package me.ash.reader.infrastructure.rss

import android.content.Context
import coil.imageLoader
import androidx.annotation.CheckResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import me.ash.reader.domain.model.article.Article
import me.ash.reader.domain.service.AccountService
import me.ash.reader.infrastructure.di.IODispatcher

class ReaderCacheHelper
@Inject
constructor(
    @ApplicationContext private val context: Context,
    @IODispatcher private val ioDispatcher: CoroutineDispatcher,
    private val rssHelper: RssHelper,
    private val accountService: AccountService,
) {
    private val cacheDir = context.cacheDir.resolve("readability")
    private val md get() = MessageDigest.getInstance("SHA-256")

    private val currentCacheDir: File
        get() = cacheDir.resolve(accountService.getCurrentAccountId().toString())

    @OptIn(ExperimentalStdlibApi::class)
    private fun getFileNameFor(articleId: String): String {
        val bytes = articleId.toByteArray()
        val digest = md.digest(bytes)
        return digest.toHexString() + ".html"
    }

    private fun savedFile(id: String) = context.noBackupFilesDir.resolve("articles")
        .resolve(accountService.getCurrentAccountId().toString()).resolve(getFileNameFor(id))

    suspend fun saveBrowserCopy(id: String, html: String): Boolean =
        withContext(ioDispatcher) {
            runCatching {
                val file = savedFile(id)
                file.parentFile?.mkdirs()
                val target = android.util.AtomicFile(file)
                val stream = target.startWrite()
                try { stream.write(html.toByteArray()); target.finishWrite(stream) }
                catch (e: Exception) { target.failWrite(stream); throw e }
                true
            }.getOrDefault(false)
        }

    suspend fun browserCopy(id: String): String? =
        withContext(ioDispatcher) { runCatching { android.util.AtomicFile(savedFile(id)).openRead().bufferedReader().use { it.readText() } }.getOrNull() } ?: readFullContent("browser:$id").getOrNull()?.takeIf { it.isNotBlank() }

    // Keep the existing browser copy authoritative. Warm Coil only on unmetered connections.
    suspend fun prepareStar(article: Article) = withContext(ioDispatcher) {
        val network = context.getSystemService(android.net.ConnectivityManager::class.java)
        if (runCatching { network?.isActiveNetworkMetered != false }.getOrDefault(true)) return@withContext
        val account = accountService.getCurrentAccountId()
        if (account != article.accountId) return@withContext
        val html = browserCopy(article.id) ?: readOrFetchFullContent(article).getOrNull()
            ?.takeIf { it.isNotBlank() } ?: article.rawDescription.orEmpty()
        val images = org.jsoup.Jsoup.parseBodyFragment(html, article.link.orEmpty()).select("img[src]")
            .map { it.absUrl("src") }.filter { it.startsWith("https://") }.distinct().take(12)
        for (url in images) {
            if (account != accountService.getCurrentAccountId() || network?.isActiveNetworkMetered != false) break
            kotlinx.coroutines.withTimeoutOrNull(6000L) {
                context.imageLoader.execute(coil.request.ImageRequest.Builder(context).data(url).size(960,1200).build())
            }
        }
    }

    private suspend fun writeContentToCache(content: String, articleId: String): Boolean {
        return withContext(ioDispatcher) {
            runCatching {
                    currentCacheDir.run {
                        mkdirs()
                        resolve(getFileNameFor(articleId)).run {
                            createNewFile()
                            writeText(content)
                        }
                    }
                }
                .fold(onSuccess = { true }, onFailure = { false })
        }
    }

    @CheckResult
    suspend fun readFullContent(articleId: String): Result<String> {
        return withContext(ioDispatcher) {
            runCatching {
                val file = currentCacheDir.resolve(getFileNameFor(articleId))
                if (!file.exists()) return@withContext Result.failure(FileNotFoundException())
                file.readText()
            }
        }
    }

    private suspend fun fetchFullContentInternal(article: Article): Result<String> {
        return withContext(ioDispatcher) {
            runCatching {
                val fullContent = rssHelper.parseFullContent(article.link, article.title)
                if (fullContent.isNotBlank()) {
                    writeContentToCache(fullContent, article.id)
                    fullContent
                } else return@withContext Result.failure(Exception())
            }
        }
    }

    @CheckResult
    suspend fun readOrFetchFullContent(article: Article): Result<String> {
        return withContext(ioDispatcher) {
            runCatching {
                val result = readFullContent(article.id)
                if (result.isSuccess) return@withContext result
                return@withContext fetchFullContentInternal(article)
            }
        }
    }

    suspend fun checkOrFetchFullContent(article: Article): Boolean {
        return withContext(ioDispatcher) {
            val file = currentCacheDir.resolve(getFileNameFor(article.id))
            try {
                if (!file.exists()) {
                    return@withContext fetchFullContentInternal(article)
                        .fold(onFailure = { false }, onSuccess = { true })
                } else {
                    return@withContext true
                }
            } catch (_: SecurityException) {
                return@withContext false
            }
        }
    }

    suspend fun deleteCacheFor(articleId: String): Boolean {
        return withContext(ioDispatcher) {
            runCatching {
                    android.util.AtomicFile(savedFile(articleId)).delete()
                    currentCacheDir.resolve(getFileNameFor("browser:$articleId")).delete()
                    val file = currentCacheDir.resolve(getFileNameFor(articleId))
                    if (!file.exists()) return@runCatching false
                    return@runCatching file.delete()
                }
                .fold(onSuccess = { true }, onFailure = { false })
        }
    }

    suspend fun clearCache(): Boolean {
        return withContext(ioDispatcher) {
            runCatching {
                    savedFile("").parentFile?.deleteRecursively()
                    return@withContext currentCacheDir.deleteRecursively()
                }
                .fold(onSuccess = { true }, onFailure = { false })
        }
    }
}

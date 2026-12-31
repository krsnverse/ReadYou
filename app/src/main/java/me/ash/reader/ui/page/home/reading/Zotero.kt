package me.ash.reader.ui.page.home.reading

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.work.*
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

private const val alias = "ReadYou.Zotero.v1"
private fun Context.zPrefs() = getSharedPreferences("zotero_v1",Context.MODE_PRIVATE)
private fun secret(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(alias,null) as? SecretKey)?.let { return it }
    val generator = KeyGenerator.getInstance("AES","AndroidKeyStore")
    generator.init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
    return generator.generateKey()
}

@Composable
internal fun ZoteroSettings(close:()->Unit) {
    val context = LocalContext.current
    val prefs = context.zPrefs()
    var user by remember { mutableStateOf(prefs.getString("user","").orEmpty()) }
    var key by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest=close,title={ Text("Zotero sync") },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("New research stars from the reader on this device will send the title, journal and public link to your personal Zotero library. Unstarring keeps the record. PDFs stay local.")
            TextButton(onClick={
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://www.zotero.org/settings/keys")))
            }) { Text("Get user ID and personal write key") }
            OutlinedTextField(user,{user=it.trim()},label={Text("Numeric user ID")},singleLine=true)
            OutlinedTextField(key,{key=it.trim()},label={Text("API key")},singleLine=true,
                visualTransformation=PasswordVisualTransformation())
            Text(error.ifEmpty { prefs.getString("status","").orEmpty() },style=MaterialTheme.typography.bodySmall)
            if (prefs.contains("user")) TextButton(onClick={
                prefs.edit().clear().apply()
                WorkManager.getInstance(context).cancelAllWorkByTag(alias)
                close()
            }) { Text("Disconnect") }
        }
    },dismissButton={TextButton(onClick=close){Text("Cancel")}},confirmButton={
        TextButton(enabled=user.matches(Regex("[1-9][0-9]{0,14}")) && key.matches(Regex("[a-zA-Z0-9]{12,128}")),onClick={
            try {
                val cipher=Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE,secret())
                cipher.updateAAD(user.toByteArray())
                val encrypted=cipher.doFinal(key.toByteArray())
                prefs.edit().putString("user",user).putString("key",Base64.encodeToString(cipher.iv+encrypted,Base64.NO_WRAP))
                    .putString("status","Enabled. Credentials will be checked on the next save.").apply()
                close()
            } catch (_:Exception) { error="Device encryption unavailable" }
        }) { Text("Enable") }
    })
}

internal fun queuePaper(context:Context,url:String,title:String,journal:String):Boolean {
    val prefs=context.zPrefs()
    val user=prefs.getString("user",null) ?: return false
    val link=researchLink(url)?.takeIf { it.length <= 1200 } ?: return false
    val hash=MessageDigest.getInstance("SHA-256").digest((user+"|"+link).toByteArray())
        .joinToString("") { "%02x".format(it) }
    if (prefs.contains(hash)) return true
    val request=OneTimeWorkRequestBuilder<ZoteroWorker>().addTag(alias)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setInputData(workDataOf("user" to user,"url" to link,"title" to title.take(512),
            "journal" to journal.take(160),"hash" to hash)).build()
    WorkManager.getInstance(context).enqueueUniqueWork(alias+hash,ExistingWorkPolicy.KEEP,request)
    return true
}

class ZoteroWorker(context:Context,params:WorkerParameters):Worker(context,params) {
    override fun doWork(): Result {
        val prefs=applicationContext.zPrefs()
        val user=inputData.getString("user") ?: return Result.failure()
        val hash=inputData.getString("hash") ?: return Result.failure()
        if (prefs.getString("user",null)!=user || prefs.contains(hash)) return Result.success()
        val link=inputData.getString("url") ?: return Result.failure()
        fun failed(message:String):Result {
            prefs.edit().putString("status",message).apply()
            return Result.failure()
        }
        try {
            val raw=Base64.decode(prefs.getString("key",null) ?: return Result.failure(),Base64.NO_WRAP)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,secret(),GCMParameterSpec(128,raw.copyOfRange(0,12)))
            cipher.updateAAD(user.toByteArray())
            val apiKey=String(cipher.doFinal(raw.copyOfRange(12,raw.size)),Charsets.UTF_8)
            val item=JSONObject().put("itemType","journalArticle").put("title",inputData.getString("title").orEmpty().ifBlank { link })
                .put("url",link).put("publicationTitle",inputData.getString("journal"))
                .put("tags",JSONArray().put(JSONObject().put("tag","ReadYou")))
            if (link.startsWith("https://doi.org/")) item.put("DOI",link.removePrefix("https://doi.org/"))
            val conn=URL("https://api.zotero.org/users/"+user+"/items").openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects=false
                conn.connectTimeout=15000
                conn.readTimeout=20000
                conn.requestMethod="POST"
                conn.doOutput=true
                conn.setRequestProperty("Content-Type","application/json")
                conn.setRequestProperty("Zotero-API-Version","3")
                conn.setRequestProperty("Zotero-API-Key",apiKey)
                conn.setRequestProperty("Zotero-Write-Token",hash.take(32))
                conn.outputStream.use { it.write(JSONArray().put(item).toString().toByteArray()) }
                val code=conn.responseCode
                if ((code==429 || code>=500) && runAttemptCount<4) return Result.retry()
                if (code !in 200..299) return failed("Zotero returned HTTP "+code+". Check user ID and write permission.")
                val result=JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                if (result.optJSONObject("successful")?.has("0")!=true && result.optJSONObject("success")?.has("0")!=true)
                    return failed("Zotero rejected this record.")
                if (prefs.getString("user",null)==user)
                    prefs.edit().putBoolean(hash,true).putString("status","Last paper saved to Zotero").commit()
                return Result.success()
            } finally { conn.disconnect() }
        } catch (_:java.io.IOException) {
            return if (runAttemptCount<4) Result.retry() else failed("Network error. Retry from Share.")
        } catch (_:Exception) { return failed("Unable to sync. Check the key and reconnect.") }
    }
}

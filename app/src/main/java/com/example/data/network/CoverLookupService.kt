package com.example.data.network

import android.content.Context
import com.example.data.db.FolioDatabase
import com.example.data.model.WebCoverResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class CoverLookupService(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val coverDir: File by lazy {
        File(FolioDatabase.getDecoupledDbFolder(context), "covers").apply { mkdirs() }
    }

    suspend fun searchCovers(query: String): Result<List<WebCoverResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanQuery = query.trim()
            if (cleanQuery.isBlank()) return@runCatching emptyList()
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            val results = mutableListOf<WebCoverResult>()

            // 1. iTunes Audiobook Search API (zero API key, high-res square audiobook covers)
            runCatching {
                val itunesReq = Request.Builder()
                    .url("https://itunes.apple.com/search?term=$encoded&media=audiobook&limit=8")
                    .header("User-Agent", "FolioAudio/1.0")
                    .build()
                client.newCall(itunesReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        val arr = JSONObject(body).optJSONArray("results")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val item = arr.getJSONObject(i)
                                val art100 = item.optString("artworkUrl100")
                                if (art100.isNotBlank()) {
                                    val highRes = art100.replace("100x100bb", "600x600bb")
                                    results.add(
                                        WebCoverResult(
                                            title = item.optString("collectionName", cleanQuery),
                                            author = item.optString("artistName", "Unknown Author"),
                                            artworkUrl = highRes,
                                            source = "iTunes Audiobooks"
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Open Library Search API fallback/enrichment
            if (results.size < 4) {
                runCatching {
                    val olReq = Request.Builder()
                        .url("https://openlibrary.org/search.json?q=$encoded&limit=6")
                        .header("User-Agent", "FolioAudio/1.0")
                        .build()
                    client.newCall(olReq).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string().orEmpty()
                            val docs = JSONObject(body).optJSONArray("docs")
                            if (docs != null) {
                                for (i in 0 until docs.length()) {
                                    val doc = docs.getJSONObject(i)
                                    val coverId = doc.optInt("cover_i", -1)
                                    if (coverId > 0) {
                                        val authors = doc.optJSONArray("author_name")
                                        val authorName = if (authors != null && authors.length() > 0) {
                                            authors.optString(0, "Unknown Author")
                                        } else "Unknown Author"
                                        results.add(
                                            WebCoverResult(
                                                title = doc.optString("title", cleanQuery),
                                                author = authorName,
                                                artworkUrl = "https://covers.openlibrary.org/b/id/$coverId-L.jpg",
                                                source = "Open Library"
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            results.distinctBy { it.artworkUrl }
        }
    }

    suspend fun downloadCoverForBook(bookId: String, imageUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(imageUrl).header("User-Agent", "FolioAudio/1.0").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val bytes = resp.body?.bytes() ?: error("Empty image payload")
                val targetFile = File(coverDir, "web_${bookId}_${System.currentTimeMillis()}.jpg")
                targetFile.writeBytes(bytes)
                targetFile.absolutePath
            }
        }
    }
}

package com.nonggaon.app.data.remote

import com.google.gson.Gson
import com.nonggaon.app.data.local.AppPreferences
import com.nonggaon.app.data.model.CorpsResponse
import com.nonggaon.app.data.model.GradesResponse
import com.nonggaon.app.data.model.PricesResponse
import com.nonggaon.app.data.model.ServerMeta
import com.nonggaon.app.data.model.SourcesResponse
import com.nonggaon.app.data.model.SummaryResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 시세 서버(crazyoh-server) API 클라이언트.
 * 상류 전문은 서버가 수집·캐싱하므로 앱은 이 API만 호출한다.
 */
class NongGaonApi(
    private val prefs: AppPreferences,
    private val http: OkHttpClient = defaultClient(),
) {
    private val gson = Gson()

    suspend fun meta(): ServerMeta = get("api/v1/meta", ServerMeta::class.java)

    suspend fun summary(market: String): SummaryResponse =
        get("api/v1/summary?market=$market", SummaryResponse::class.java)

    suspend fun prices(
        market: String,
        itemId: String,
        days: Int = 30,
        grade: String = "0",
    ): PricesResponse = get(
        "api/v1/prices?market=$market&item=$itemId&days=$days&grade=$grade",
        PricesResponse::class.java,
    )

    suspend fun grades(market: String, itemId: String, date: String? = null): GradesResponse {
        val dateParam = if (date != null) "&date=$date" else ""
        return get("api/v1/grades?market=$market&item=$itemId$dateParam", GradesResponse::class.java)
    }

    suspend fun corps(market: String, itemId: String, date: String? = null): CorpsResponse {
        val dateParam = if (date != null) "&date=$date" else ""
        return get("api/v1/corps?market=$market&item=$itemId$dateParam", CorpsResponse::class.java)
    }

    suspend fun sources(): SourcesResponse = get("api/v1/sources", SourcesResponse::class.java)

    /** 서버 경유 최신 릴리즈 (GitHub 프록시). 응답 원본 JSON 문자열 반환 */
    suspend fun appLatestRaw(): String = getRaw("api/app/latest")

    private suspend fun <T> get(path: String, clazz: Class<T>): T {
        val body = getRaw(path)
        return gson.fromJson(body, clazz) ?: throw IOException("빈 응답: $path")
    }

    suspend fun getRaw(path: String): String = withContext(Dispatchers.IO) {
        val url = "${prefs.serverBaseUrl}/$path"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "NongGaOn-Android")
            .header("Accept", "application/json")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string() ?: throw IOException("빈 응답 본문")
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: ${body.take(200)}")
            }
            body
        }
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}

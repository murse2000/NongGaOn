package com.nonggaon.app.data.remote

import com.google.gson.Gson
import com.nonggaon.app.data.local.AppPreferences
import com.nonggaon.app.data.model.AuctionsResponse
import com.nonggaon.app.data.model.CorpBreakdownResponse
import com.nonggaon.app.data.model.CorpTrendResponse
import com.nonggaon.app.data.model.CorpsResponse
import com.nonggaon.app.data.model.GradesResponse
import com.nonggaon.app.data.model.MarketCompareResponse
import com.nonggaon.app.data.model.MarketsResponse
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

    suspend fun summary(market: String, date: String? = null): SummaryResponse {
        val dateParam = if (date != null) "&date=$date" else ""
        return get("api/v1/summary?market=$market$dateParam", SummaryResponse::class.java)
    }

    suspend fun auctions(market: String, itemId: String, date: String? = null): AuctionsResponse {
        val dateParam = if (date != null) "&date=$date" else ""
        return get("api/v1/auctions?market=$market&item=$itemId$dateParam", AuctionsResponse::class.java)
    }

    suspend fun prices(
        market: String,
        itemId: String,
        days: Int = 30,
        grade: String = "ALL",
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

    /** 법인(ALL=시장 평균)·등급·단위 가격 추이 (최근 days일) */
    suspend fun corpTrend(
        market: String,
        itemId: String,
        corp: String,
        grade: String,
        unit: String,
        days: Int,
    ): CorpTrendResponse {
        // 법인명·단위는 한글/특수문자가 올 수 있어 쿼리 인코딩한다
        val corpParam = java.net.URLEncoder.encode(corp, "UTF-8")
        val unitParam = java.net.URLEncoder.encode(unit, "UTF-8")
        return get(
            "api/v1/corps/trend?market=$market&item=$itemId&corp=$corpParam&grade=$grade&unit=$unitParam&days=$days",
            CorpTrendResponse::class.java,
        )
    }

    /** 낙찰 상세: 산지(출하지)·품종·친환경 구분별 평균가/물량 */
    suspend fun corpBreakdown(
        market: String,
        itemId: String,
        corp: String,
        grade: String,
        unit: String,
        date: String? = null,
    ): CorpBreakdownResponse {
        val corpParam = java.net.URLEncoder.encode(corp, "UTF-8")
        val unitParam = java.net.URLEncoder.encode(unit, "UTF-8")
        val dateParam = if (date != null) "&date=$date" else ""
        return get(
            "api/v1/corps/breakdown?market=$market&item=$itemId&corp=$corpParam&grade=$grade&unit=$unitParam$dateParam",
            CorpBreakdownResponse::class.java,
        )
    }

    suspend fun purchase(item: String, offset: Int, days: Int, anchor: String) =
        get("api/v1/purchase?item=$item&offset=$offset&days=$days" +
            if (anchor.isBlank()) "" else "&end=$anchor",
            com.nonggaon.app.data.model.PurchasePage::class.java)

    suspend fun sources(): SourcesResponse = get("api/v1/sources", SourcesResponse::class.java)

    /** 가락·강서(도매법인 평균)와 전국 시장·산지공판장 가격 비교 */
    suspend fun marketCompare(itemId: String): MarketCompareResponse =
        get("api/v1/market-compare?item=$itemId", MarketCompareResponse::class.java)

    /** 지원 도매시장 목록 (서버가 정본) */
    suspend fun markets(): MarketsResponse = get("api/v1/markets", MarketsResponse::class.java)

    /** 서버 경유 최신 릴리즈 (GitHub 프록시). 응답 원본 JSON 문자열 반환 */
    suspend fun appLatestRaw(): String = getRaw("api/app/latest")

    private suspend fun <T> get(path: String, clazz: Class<T>): T {
        val body = getRaw(path)
        return gson.fromJson(body, clazz) ?: throw IOException("빈 응답: $path")
    }

    suspend fun getRaw(path: String): String = withContext(Dispatchers.IO) {
        // 주소 폴백: 마지막 성공 주소 → 설정 주소 → 기본 후보 순으로 시도한다.
        // (집 공유기 헤어핀 NAT 등으로 도메인 접속이 안 될 때 LAN 주소로 자동 전환)
        val candidates = candidateBaseUrls()
        var lastError: IOException? = null
        for (baseUrl in candidates) {
            try {
                val body = getOnce(baseUrl, path)
                prefs.lastGoodServerUrl = baseUrl
                return@withContext body
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw lastError ?: IOException("서버에 연결할 수 없습니다")
    }

    private fun getOnce(baseUrl: String, path: String): String {
        val url = "$baseUrl/$path"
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
            return body
        }
    }

    private fun candidateBaseUrls(): List<String> {
        val ordered: List<String> = mutableListOf<String>().apply {
            add(prefs.lastGoodServerUrl)
            add(prefs.serverBaseUrl)
            addAll(DEFAULT_BASE_URLS)
        }
        return ordered
            .map { it.trimEnd('/') }
            .filter { it.isNotBlank() }
            .distinct()
    }

    companion object {
        /** 기본 서버 주소 후보 (도메인 → LAN → Tailscale 순) */
        private val DEFAULT_BASE_URLS = listOf(
            "https://nonggaon.dalbear.com",
            "http://192.168.1.201:8090",
            "http://100.115.233.123:8090",
        )

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}

package com.nonggaon.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.nonggaon.app.BuildConfig
import com.nonggaon.app.data.local.AppPreferences
import com.nonggaon.app.data.remote.NongGaonApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** GitHub 릴리즈 정보 (서버 프록시 또는 GitHub API 직접 조회 공용 파싱) */
data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val body: String,
    val publishedAt: String,
    val htmlUrl: String,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long,
) {
    val isNewer: Boolean
        get() = AppUpdater.compareVersions(versionName, BuildConfig.VERSION_NAME) > 0
}

sealed interface UpdateCheckResult {
    data class Available(val release: ReleaseInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data class Failed(val message: String) : UpdateCheckResult
}

/**
 * GitHub Releases 기반 자동 업데이트.
 * 1) 시세 서버 프록시(/api/app/latest) 우선 조회
 * 2) 실패 시 GitHub API 직접 조회 폴백
 */
class AppUpdater(
    private val context: Context,
    private val prefs: AppPreferences,
    private val api: NongGaonApi,
) {
    private val gson = Gson()
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun checkForUpdate(): UpdateCheckResult {
        val release = try {
            parseRelease(api.appLatestRaw())
        } catch (e: Exception) {
            try {
                fetchFromGitHub()
            } catch (direct: Exception) {
                return UpdateCheckResult.Failed(
                    "업데이트 확인 실패: ${e.message ?: direct.message ?: "네트워크 오류"}"
                )
            }
        }
        prefs.lastUpdateCheckAt = System.currentTimeMillis()
        return if (release.isNewer) UpdateCheckResult.Available(release)
        else UpdateCheckResult.UpToDate
    }

    private suspend fun fetchFromGitHub(): ReleaseInfo = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases/latest"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "NongGaOn-Android")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string() ?: throw IOException("빈 응답")
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            parseRelease(body)
        }
    }

    private fun parseRelease(json: String): ReleaseInfo {
        val root: JsonObject = gson.fromJson(json, JsonObject::class.java)
        val tag = root.get("tagName")?.asString ?: root.get("tag_name")?.asString
            ?: throw IOException("태그 없음")
        val version = tag.trimStart('v', 'V')
        val apkObj = root.getAsJsonObject("apk")
        val apkUrl: String
        val apkName: String
        val apkSize: Long
        if (apkObj != null && apkObj.has("url")) {
            apkUrl = apkObj.get("url").asString
            apkName = apkObj.get("name")?.asString ?: "nonggaon.apk"
            apkSize = apkObj.get("size")?.asLong ?: 0L
        } else {
            val assets = root.getAsJsonArray("assets")
            val apk = assets?.firstOrNull {
                it.asJsonObject.get("name")?.asString?.endsWith(".apk") == true
            }?.asJsonObject ?: throw IOException("APK 에셋 없음")
            apkUrl = apk.get("browser_download_url").asString
            apkName = apk.get("name").asString
            apkSize = apk.get("size")?.asLong ?: 0L
        }
        return ReleaseInfo(
            tagName = tag,
            versionName = version,
            body = root.get("body")?.let { if (it.isJsonNull) "" else it.asString } ?: "",
            publishedAt = root.get("publishedAt")?.asString
                ?: root.get("published_at")?.asString ?: "",
            htmlUrl = root.get("htmlUrl")?.asString ?: root.get("html_url")?.asString ?: "",
            apkUrl = apkUrl,
            apkName = apkName,
            apkSize = apkSize,
        )
    }

    /**
     * APK 다운로드. 진행률(0..1)을 콜백으로 전달한다.
     */
    suspend fun downloadApk(release: ReleaseInfo, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            // 에셋 이름에 경로 구분자가 있어도 캐시 디렉터리 밖으로 벗어나지 않도록 파일명만 사용
            val safeName = File(release.apkName).name.ifBlank { "nonggaon.apk" }
            val dest = File(dir, safeName)
            if (dest.exists()) dest.delete()
            val request = Request.Builder()
                .url(release.apkUrl)
                .header("User-Agent", "NongGaOn-Android")
                .get()
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("다운로드 실패 HTTP ${response.code}")
                val body = response.body ?: throw IOException("빈 본문")
                val total = body.contentLength()
                body.byteStream().use { input ->
                    dest.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var readBytes = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            readBytes += read
                            if (total > 0) onProgress(readBytes.toFloat() / total.toFloat())
                        }
                    }
                }
            }
            onProgress(1f)
            dest
        }

    /** 다른 앱 설치 권한이 없으면 설정 화면으로, 있으면 설치 인텐트를 실행한다 */
    fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun requestInstallPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun installApk(file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    companion object {
        /** "1.2.3" 형식 버전 비교. 양수면 a가 최신, 0이면 동일 (숫자 세그먼트만 비교) */
        fun compareVersions(a: String, b: String): Int {
            val pa = a.split(".", "-", "_").mapNotNull { it.toIntOrNull() }
            val pb = b.split(".", "-", "_").mapNotNull { it.toIntOrNull() }
            val len = maxOf(pa.size, pb.size)
            for (i in 0 until len) {
                val va = pa.getOrElse(i) { 0 }
                val vb = pb.getOrElse(i) { 0 }
                if (va != vb) return va.compareTo(vb)
            }
            return 0
        }
    }
}

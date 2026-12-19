package com.nonggaon.app.update

import com.nonggaon.app.data.local.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val release: ReleaseInfo) : UpdateUiState
    data class Downloading(val release: ReleaseInfo, val progress: Float) : UpdateUiState
    data class Downloaded(val release: ReleaseInfo, val file: File) : UpdateUiState
    data class Failed(val message: String) : UpdateUiState
}

/**
 * 자동 업데이트 상태 코디네이터.
 * 앱 시작 시 1회 확인(자동 체크 설정 시)하고, 다운로드를 진행한다.
 */
class UpdateCoordinator(
    private val updater: AppUpdater,
    private val prefs: AppPreferences,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    /** 마지막 전경(앱 실행·복귀) 확인 시각 — 잦은 복귀에서 중복 확인을 막는 최소 간격 */
    private var lastForegroundCheckAt = 0L

    /**
     * 앱이 화면에 나올 때(실행·복귀) 호출된다.
     * 자동 확인이 켜져 있으면 새 버전을 확인해 있으면 즉시 다이얼로그로 안내한다.
     */
    fun checkOnForeground() {
        if (!prefs.autoUpdateCheck) return
        val now = System.currentTimeMillis()
        if (now - lastForegroundCheckAt < FOREGROUND_CHECK_INTERVAL_MS) return
        lastForegroundCheckAt = now
        when (_state.value) {
            // 확인 중·다이얼로그 표시 중·다운로드 중에는 상태를 건드리지 않는다
            UpdateUiState.Idle, is UpdateUiState.UpToDate, is UpdateUiState.Failed ->
                runCheck(manual = false)
            else -> Unit
        }
    }

    fun checkNow(manual: Boolean = false) {
        // 확인 중이거나 다운로드 중이면 중복 확인으로 상태를 덮지 않는다
        if (_state.value is UpdateUiState.Checking || _state.value is UpdateUiState.Downloading) return
        if (manual) lastForegroundCheckAt = System.currentTimeMillis()
        runCheck(manual)
    }

    private fun runCheck(manual: Boolean) {
        _state.value = UpdateUiState.Checking
        scope.launch {
            when (val result = updater.checkForUpdate()) {
                is UpdateCheckResult.Available -> {
                    _state.value = UpdateUiState.Available(result.release)
                }
                UpdateCheckResult.UpToDate -> _state.value = UpdateUiState.UpToDate
                is UpdateCheckResult.Failed -> _state.value =
                    if (manual) UpdateUiState.Failed(result.message) else UpdateUiState.Idle
            }
        }
    }

    fun dismiss() {
        _state.value = UpdateUiState.Idle
    }

    fun startDownload(release: ReleaseInfo) {
        _state.value = UpdateUiState.Downloading(release, 0f)
        scope.launch {
            try {
                val file = updater.downloadApk(release) { progress ->
                    val current = _state.value
                    if (current is UpdateUiState.Downloading && current.release == release) {
                        _state.value = UpdateUiState.Downloading(release, progress)
                    }
                }
                _state.value = UpdateUiState.Downloaded(release, file)
            } catch (e: Exception) {
                _state.value = UpdateUiState.Failed("다운로드 실패: ${e.message}")
            }
        }
    }

    /** 다운로드 완료 파일의 설치를 실행한다 (권한 없으면 설정 화면) */
    fun install(file: File) {
        if (updater.canInstallPackages()) {
            updater.installApk(file)
        } else {
            updater.requestInstallPermission()
        }
    }

    fun canInstall(): Boolean = updater.canInstallPackages()

    companion object {
        /** 앱 전경 복귀 시 자동 확인 최소 간격 (1분) */
        const val FOREGROUND_CHECK_INTERVAL_MS = 60_000L
    }
}

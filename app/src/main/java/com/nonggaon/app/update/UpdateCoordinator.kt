package com.nonggaon.app.update

import android.content.Context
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
    private val context: Context,
    private val updater: AppUpdater,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private var lastCheckedReleaseTag: String? = null

    fun checkNow(manual: Boolean = false) {
        if (_state.value is UpdateUiState.Checking) return
        _state.value = UpdateUiState.Checking
        scope.launch {
            when (val result = updater.checkForUpdate()) {
                is UpdateCheckResult.Available -> {
                    lastCheckedReleaseTag = result.release.tagName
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
}

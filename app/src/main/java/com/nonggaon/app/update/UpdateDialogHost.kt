package com.nonggaon.app.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale

/** GitHub 릴리즈 자동 업데이트 다이얼로그 호스트 (앱 전역 1개) */
@Composable
fun UpdateDialogHost(coordinator: UpdateCoordinator) {
    val state by coordinator.state.collectAsState()

    when (val s = state) {
        is UpdateUiState.Available -> {
            val release = s.release
            AlertDialog(
                onDismissRequest = { coordinator.dismiss() },
                title = { Text("새 버전이 있습니다") },
                text = {
                    Column {
                        Text(
                            text = "v${release.versionName} 버전이 준비됐습니다.",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (release.body.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = release.body.take(600),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        if (release.apkSize > 0) {
                            Text(
                                text = "다운로드 크기: ${formatSize(release.apkSize)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { coordinator.startDownload(release) }) {
                        Text("지금 업데이트")
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { coordinator.dismiss() }) {
                        Text("나중에")
                    }
                },
            )
        }

        is UpdateUiState.Downloading -> {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("업데이트 다운로드 중") },
                text = {
                    Column {
                        Text(
                            text = "v${s.release.versionName} 설치 파일을 받는 중입니다.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(14.dp))
                        LinearProgressIndicator(
                            progress = { s.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "${(s.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = {},
                dismissButton = {},
            )
        }

        is UpdateUiState.Downloaded -> {
            AlertDialog(
                onDismissRequest = { coordinator.dismiss() },
                title = { Text("다운로드 완료") },
                text = {
                    Column {
                        Text(
                            text = "v${s.release.versionName} 업데이트 준비가 끝났습니다.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (!coordinator.canInstall()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "설치를 위해 '앱 설치 허용' 권한이 필요합니다. " +
                                    "설치 버튼을 누르면 설정 화면으로 이동합니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            coordinator.install(s.file)
                        },
                    ) { Text("설치하기") }
                },
                dismissButton = {
                    OutlinedButton(onClick = { coordinator.dismiss() }) {
                        Text("닫기")
                    }
                },
            )
        }

        else -> Unit
    }
}

private fun formatSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    val format = NumberFormat.getNumberInstance(Locale.KOREA).apply {
        maximumFractionDigits = 1
        minimumFractionDigits = 1
    }
    return "${format.format(mb)} MB"
}

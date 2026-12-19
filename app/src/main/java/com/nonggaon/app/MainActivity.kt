package com.nonggaon.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.nonggaon.app.data.local.AppPreferences
import com.nonggaon.app.ui.NongGaOnNav
import com.nonggaon.app.ui.theme.NongGaOnTheme
import com.nonggaon.app.update.UpdateCoordinator
import com.nonggaon.app.update.UpdateDialogHost

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as NongGaOnApp).container
        val prefs = container.preferences

        setContent {
            // 글자 크기 모드 (설정 변경 시 즉시 전역 반영)
            val fontLevel by prefs.fontScaleLevelFlow.collectAsState()
            val fontScale = AppPreferences.fontScaleFor(fontLevel)

            // 앱이 화면에 나올 때마다(실행·복귀) 새 버전을 확인해 바로 안내한다
            ForegroundUpdateCheck(container.updateCoordinator)

            NongGaOnTheme(fontScale = fontScale) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    NongGaOnNav(
                        container = container,
                        onServerChanged = { recreate() },
                    )
                    UpdateDialogHost(container.updateCoordinator)
                }
            }
        }
    }
}

/** 콜드 스타트(구성 직후)와 ON_RESUME(백그라운드 복귀) 모두에서 업데이트를 확인한다. */
@Composable
private fun ForegroundUpdateCheck(coordinator: UpdateCoordinator) {
    LaunchedEffect(Unit) { coordinator.checkOnForeground() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { coordinator.checkOnForeground() }
}

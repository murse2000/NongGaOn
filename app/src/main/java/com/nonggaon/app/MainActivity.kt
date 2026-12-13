package com.nonggaon.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.nonggaon.app.data.local.AppPreferences
import com.nonggaon.app.ui.NongGaOnNav
import com.nonggaon.app.ui.theme.NongGaOnTheme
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

            // 앱 시작 시 자동 업데이트 확인 (6시간 간격)
            LaunchedEffect(Unit) {
                val now = System.currentTimeMillis()
                if (prefs.autoUpdateCheck && now - prefs.lastUpdateCheckAt > 6 * 60 * 60 * 1000L) {
                    container.updateCoordinator.checkNow(manual = false)
                }
            }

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

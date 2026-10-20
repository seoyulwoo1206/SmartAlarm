package com.smartalarm.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.remember
import com.smartalarm.app.data.AlarmRepository
import com.smartalarm.app.ui.AlarmListScreen
import com.smartalarm.app.ui.PermissionCard

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 화면이 항상 어두우므로 상태바·내비게이션바 아이콘도 항상 밝은색으로.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            // 밤에 쓰는 앱이라 처음부터 어두운 색을 쓴다.
            MaterialTheme(colorScheme = darkColorScheme()) {
                val repository = remember { AlarmRepository(this) }
                AlarmListScreen(repository, header = { PermissionCard() })
            }
        }
    }
}

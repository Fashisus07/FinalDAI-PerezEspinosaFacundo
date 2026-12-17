package ar.edu.dai.robotmonitor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import ar.edu.dai.robotmonitor.ui.MonitorViewModel
import ar.edu.dai.robotmonitor.ui.RobotRoute

class MainActivity : ComponentActivity() {
    private val monitor by viewModels<MonitorViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RobotRoute(monitor) }
    }
}

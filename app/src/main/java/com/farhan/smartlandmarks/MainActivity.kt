package com.farhan.smartlandmarks

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.farhan.smartlandmarks.data.repository.LandmarkRepository
import com.farhan.smartlandmarks.ui.theme.SmartLandmarksTheme
import com.farhan.smartlandmarks.worker.VisitWorker

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        VisitWorker.enqueue(this)
        val repo = LandmarkRepository(this)
        setContent {
            SmartLandmarksTheme { AppRoot(repo) }
        }
    }
}
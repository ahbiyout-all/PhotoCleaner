package com.ahbiyout.photocleaner

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.ahbiyout.photocleaner.ui.PhotoCleanerTheme
import com.ahbiyout.photocleaner.ui.PhotoScreen
import com.ahbiyout.photocleaner.ui.PhotoViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as PhotoCleanerApp
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PhotoViewModel(app.photoRepository, app.gifCreator, app.mp4Creator, app.trashRepository, app.workspaceRepository, app.metadataEditor, app.applicationContext) as T
            }
        }
        val vm = ViewModelProvider(this, factory)[PhotoViewModel::class.java]

        setContent {
            PhotoCleanerTheme {
                PhotoScreen(vm)
            }
        }
    }
}

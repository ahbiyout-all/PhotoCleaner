package com.ahbiyout.photocleaner

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.ahbiyout.photocleaner.data.GifCreator
import com.ahbiyout.photocleaner.data.Mp4Creator
import com.ahbiyout.photocleaner.data.PhotoRepository
import com.ahbiyout.photocleaner.data.PhotoStore
import com.ahbiyout.photocleaner.data.TrashRepository
import com.ahbiyout.photocleaner.data.WorkspaceRepository
import com.ahbiyout.photocleaner.ui.PhotoCleanerTheme
import com.ahbiyout.photocleaner.ui.PhotoScreen
import com.ahbiyout.photocleaner.ui.PhotoViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val store = PhotoStore(this)
        val repository = PhotoRepository(this, store)
        val trashRepository = TrashRepository(this)
        val workspaceRepository = WorkspaceRepository(this)
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PhotoViewModel(repository, GifCreator(this@MainActivity), Mp4Creator(this@MainActivity), trashRepository, workspaceRepository) as T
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

package com.example.photocleaner

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.photocleaner.data.GifCreator
import com.example.photocleaner.data.Mp4Creator
import com.example.photocleaner.data.PhotoRepository
import com.example.photocleaner.data.PhotoStore
import com.example.photocleaner.data.TrashRepository
import com.example.photocleaner.data.WorkspaceRepository
import com.example.photocleaner.ui.PhotoCleanerTheme
import com.example.photocleaner.ui.PhotoScreen
import com.example.photocleaner.ui.PhotoViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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

package com.ahbiyout.photocleaner.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.ahbiyout.photocleaner.data.Grouping
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.TrashEntry
import com.ahbiyout.photocleaner.data.WorkspaceEntry
import com.ahbiyout.photocleaner.data.VideoFormatFilter
import com.ahbiyout.photocleaner.data.videoFormatOf
import com.ahbiyout.photocleaner.data.detectVideoFormat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun PhotoPreviewDialog(
    photos: List<Photo>,
    initialIndex: Int,
    vm: PhotoViewModel,
    onDismiss: () -> Unit,
    onDelete: (Photo) -> Unit,
    deleteLabel: String = "휴지통으로"
) {
    if (photos.isEmpty()) return
    var index by remember(photos, initialIndex) { mutableStateOf(initialIndex.coerceIn(0, photos.lastIndex)) }
    val photo = photos[index]
    var exif by remember(photo.id) { mutableStateOf(photo.exif) }
    LaunchedEffect(photo.id) { exif = vm.exifFor(photo) }
    var scale by remember(photo.id) { mutableStateOf(1f) }
    var offsetX by remember(photo.id) { mutableStateOf(0f) }
    var offsetY by remember(photo.id) { mutableStateOf(0f) }

    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { if (index > 0) index-- }, enabled = index > 0) { Text("이전") }
                    Text("${index + 1}/${photos.size}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { if (index < photos.lastIndex) index++ }, enabled = index < photos.lastIndex) { Text("다음") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { scale = 1f; offsetX = 0f; offsetY = 0f }) { Text("원본 크기") }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                        .pointerInput(photo.id) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 5f)
                                if (scale <= 1f) {
                                    offsetX = 0f; offsetY = 0f
                                } else {
                                    offsetX += pan.x
                                    offsetY += pan.y
                                }
                            }
                        }
                ) {
                    AsyncImage(
                        model = photo.uri,
                        contentDescription = photo.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offsetX
                                translationY = offsetY
                            }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(photo.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val kindLabel = if (photo.mediaKind == MediaKind.VIDEO) "동영상" else "사진"
                val duration = if (photo.mediaKind == MediaKind.VIDEO && photo.durationMs > 0) " · ${formatDuration(photo.durationMs)}" else ""
                Text("종류: $kindLabel$duration", style = MaterialTheme.typography.bodySmall)
                if (photo.mediaKind == MediaKind.VIDEO) {
                    Text(
                        "형식: ${videoFormatOf(photo).label} (${photo.mimeType.ifBlank { "알 수 없음" }})",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text("크기: ${formatBytes(photo.size)} · ${photo.width}x${photo.height}", style = MaterialTheme.typography.bodySmall)
                exif.camera?.let { Text("카메라: $it", style = MaterialTheme.typography.bodySmall) }
                exif.dateTime?.let { Text("촬영: $it", style = MaterialTheme.typography.bodySmall) }
                if (exif.latitude != null && exif.longitude != null) {
                    Text("위치: " + "%.6f, %.6f".format(exif.latitude, exif.longitude), style = MaterialTheme.typography.bodySmall)
                }
                exif.iso?.let { Text("ISO: $it", style = MaterialTheme.typography.bodySmall) }
                if (photo.blurScore >= 0) {
                    Text("흐림 점수: %.0f (낮을수록 흐림)".format(photo.blurScore), style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                Row {
                    TextButton(onClick = onDismiss) { Text("닫기") }
                    TextButton(onClick = { onDelete(photo) }) {
                        Text("이 ${kindLabel} $deleteLabel", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

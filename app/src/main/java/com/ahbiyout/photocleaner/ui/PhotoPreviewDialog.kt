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
import androidx.compose.ui.res.stringResource
import coil.compose.AsyncImage
import com.ahbiyout.photocleaner.data.Grouping
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.TrashEntry
import com.ahbiyout.photocleaner.data.WorkspaceEntry
import com.ahbiyout.photocleaner.data.VideoFormatFilter
import com.ahbiyout.photocleaner.data.videoFormatOf
import com.ahbiyout.photocleaner.data.detectVideoFormat
import com.ahbiyout.photocleaner.R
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
    deleteLabel: String? = null
) {
    if (photos.isEmpty()) return
    val resolvedDeleteLabel = deleteLabel ?: stringResource(R.string.action_to_trash)
    var index by remember(photos, initialIndex) { mutableStateOf(initialIndex.coerceIn(0, photos.lastIndex)) }
    val photo = photos[index]
    var exif by remember(photo.id) { mutableStateOf(photo.exif) }
    LaunchedEffect(photo.id) { exif = vm.exifFor(photo) }
    var scale by remember(photo.id) { mutableStateOf(1f) }
    var offsetX by remember(photo.id) { mutableStateOf(0f) }
    var offsetY by remember(photo.id) { mutableStateOf(0f) }
    var showMetadata by remember(photo.id) { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { if (index > 0) index-- }, enabled = index > 0) { Text(stringResource(R.string.action_previous)) }
                    Text("${index + 1}/${photos.size}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { if (index < photos.lastIndex) index++ }, enabled = index < photos.lastIndex) { Text(stringResource(R.string.action_next)) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { scale = 1f; offsetX = 0f; offsetY = 0f }) { Text(stringResource(R.string.action_original_size)) }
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
                val kindLabel = stringResource(if (photo.mediaKind == MediaKind.VIDEO) R.string.media_video else R.string.media_image)
                val duration = if (photo.mediaKind == MediaKind.VIDEO && photo.durationMs > 0) " · ${formatDuration(photo.durationMs)}" else ""
                Text(stringResource(R.string.preview_kind, kindLabel, duration), style = MaterialTheme.typography.bodySmall)
                if (photo.mediaKind == MediaKind.VIDEO) {
                    val mimeText = if (photo.mimeType.isBlank()) stringResource(R.string.label_unknown) else photo.mimeType
                    Text(
                        stringResource(R.string.preview_format, stringResource(videoFormatOf(photo).labelRes), mimeText),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text(stringResource(R.string.preview_size, formatBytes(photo.size), photo.width, photo.height), style = MaterialTheme.typography.bodySmall)
                exif.camera?.let { Text(stringResource(R.string.preview_camera, it), style = MaterialTheme.typography.bodySmall) }
                exif.dateTime?.let { Text(stringResource(R.string.preview_date_taken, it), style = MaterialTheme.typography.bodySmall) }
                exif.iso?.let { Text("ISO: $it", style = MaterialTheme.typography.bodySmall) }
                if (photo.blurScore >= 0) {
                    Text(stringResource(R.string.preview_blur_score, photo.blurScore), style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
                    TextButton(onClick = { showMetadata = true }) {
                        Text(stringResource(R.string.preview_metadata_action))
                    }
                }
                Row {
                    TextButton(onClick = { onDelete(photo) }) {
                        Text(stringResource(R.string.preview_delete_action, kindLabel, resolvedDeleteLabel), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (showMetadata) {
        MetadataEditorDialog(
            photo = photo,
            vm = vm,
            onDismiss = { showMetadata = false }
        )
    }
}

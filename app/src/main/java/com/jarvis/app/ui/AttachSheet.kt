package com.jarvis.app.ui

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.ui.theme.J

private fun loadUris(ctx: Context, uris: List<Uri>) {
    Thread {
        for (u in uris.take(6)) {
            val a = AttachHelper.loadAny(ctx, u)
            if (a != null) AttachHub.add(a)
        }
    }.start()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachButton() {
    val ctx = LocalContext.current
    val j = J()
    var open by remember { mutableStateOf(false) }
    var camUri by remember { mutableStateOf<Uri?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris -> loadUris(ctx, uris) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = camUri
        if (ok && u != null) {
            Thread {
                val a = AttachHelper.load(ctx, u)
                if (a != null) AttachHub.add(Attached(a.mime, a.bytes, "photo.jpg"))
            }.start()
        }
    }
    IconButton(onClick = { open = true }) {
        Icon(
            Icons.Filled.AttachFile,
            contentDescription = "Прикрепить",
            tint = if (AttachHub.items.isEmpty()) j.muted else j.accent
        )
    }
    if (open) {
        AttachSheet(
            onDismiss = { open = false },
            onCamera = {
                open = false
                try {
                    val v = ContentValues()
                    v.put(MediaStore.Images.Media.DISPLAY_NAME, "birfort_" + System.currentTimeMillis() + ".jpg")
                    v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    if (Build.VERSION.SDK_INT >= 29) v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Birfort")
                    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
                    if (uri != null) {
                        camUri = uri
                        take.launch(uri)
                    } else {
                        AttachHub.note = "Не удалось открыть камеру."
                    }
                } catch (e: Exception) {
                    AttachHub.note = "Камера недоступна на этом телефоне."
                }
            },
            onPhotos = {
                open = false
                pick.launch("image/*")
            },
            onFiles = {
                open = false
                pick.launch("*/*")
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachSheet(onDismiss: () -> Unit, onCamera: () -> Unit, onPhotos: () -> Unit, onFiles: () -> Unit) {
    val j = J()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = j.bg2) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Добавить в чат", color = j.text, fontSize = 18.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AttachTile("Камера", Icons.Filled.CameraAlt, Modifier.weight(1f), onCamera)
                AttachTile("Фото", Icons.Filled.Image, Modifier.weight(1f), onPhotos)
                AttachTile("Файлы", Icons.Filled.AttachFile, Modifier.weight(1f), onFiles)
            }
            Text("Фото, PDF и текстовые файлы (до 6 штук). Для разбора нужен ключ Claude или Gemini.", color = j.muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun AttachTile(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val j = J()
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.glass(shape, j.dark).clickable(onClick = onClick).padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = label, tint = j.accent)
        Text(label, color = j.text, fontSize = 14.sp)
    }
}

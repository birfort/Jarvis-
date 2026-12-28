package com.jarvis.app.share

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.app.ui.catalog.PlaylistImportViewModel
import com.jarvis.app.ui.catalog.PlaylistStart
import com.jarvis.app.ui.catalog.PlaylistsDialog
import com.jarvis.app.ui.listen.ListenNav

/** Разбирает присланное извне: импорт плейлиста или подтверждение входа в комнату. */
@Composable
fun IncomingShareHost() {
    val ctx = LocalContext.current.applicationContext
    val vm: PlaylistImportViewModel = viewModel()
    val incoming by SharedInput.pending.collectAsState()
    var importing by remember { mutableStateOf(false) }

    LaunchedEffect(incoming) {
        when (val item = incoming ?: return@LaunchedEffect) {
            is Incoming.Room -> {
                importing = false
                ListenNav.confirm(item.code)
            }
            is Incoming.Playlist -> {
                ListenNav.close()
                if (!vm.startFromLink(item.url)) {
                    Toast.makeText(ctx, "Сначала заверши или отмени текущий импорт", Toast.LENGTH_LONG).show()
                }
                importing = true
            }
            Incoming.Unsupported ->
                Toast.makeText(ctx, "Нужна ссылка на плейлист, альбом или приглашение в комнату", Toast.LENGTH_LONG).show()
        }
        SharedInput.pending.value = null
    }

    if (importing) PlaylistsDialog(PlaylistStart.IMPORT, vm) { importing = false }
}

package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ElevatedGlassSurface
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MidnightSlate
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle
import com.example.viewmodel.YtPlaylistImportUiState

/**
 * Studio-styled dialog for importing public or unlisted YouTube / YouTube Music playlists
 * by URL or Android Share intent, with paging progress, cancellation, 500-track cap + "Import more",
 * and optional "Download all" (queued, max concurrency 2).
 */
@Composable
fun YtPlaylistImportDialog(
    state: YtPlaylistImportUiState,
    onUrlChange: (String) -> Unit,
    onStartImport: () -> Unit,
    onCancelImport: () -> Unit,
    onImportMore: () -> Unit,
    onDownloadAll: () -> Unit,
    onOpenImportedPlaylist: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    if (!state.isDialogOpen) return
    val lighting = LocalStudioLighting.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MidnightSlate,
        titleContentColor = LuminousWhite,
        textContentColor = SecondaryInk,
        icon = {
            Icon(
                imageVector = Icons.Rounded.PlaylistAdd,
                contentDescription = null,
                tint = lighting.specularHighlight,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = "Import YouTube Playlist",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Paste a public or unlisted YouTube / YouTube Music playlist URL. Metadata is imported first (up to 500 tracks per batch) without downloading audio.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryInk
                )

                OutlinedTextField(
                    value = state.urlInput,
                    onValueChange = onUrlChange,
                    enabled = !state.isImporting,
                    singleLine = true,
                    label = { Text("Playlist URL") },
                    placeholder = { Text("https://music.youtube.com/playlist?list=...") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("yt_playlist_url_input")
                )

                if (state.isImporting) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ElevatedGlassSurface.copy(alpha = 0.8f))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = lighting.specularHighlight
                            )
                            val estimateText = if (state.totalEstimate > 0L) {
                                " / ${state.totalEstimate}"
                            } else ""
                            Text(
                                text = "Fetching tracks… ${state.loadedInCurrentBatch}$estimateText",
                                style = StudioMonoReadoutStyle,
                                color = LuminousWhite
                            )
                        }
                        if (state.totalEstimate > 0L && state.loadedInCurrentBatch > 0) {
                            val cap = minOf(state.totalEstimate, 500L).coerceAtLeast(1L)
                            LinearProgressIndicator(
                                progress = { (state.loadedInCurrentBatch.toFloat() / cap.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = lighting.specularHighlight,
                                trackColor = Color(0x28FFFFFF)
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = lighting.specularHighlight,
                                trackColor = Color(0x28FFFFFF)
                            )
                        }
                    }
                }

                if (state.errorMessage != null) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = DangerRose,
                        modifier = Modifier.testTag("yt_playlist_import_error")
                    )
                }

                if (state.importedPlaylistId != null && !state.isImporting) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(lighting.primaryGlow.copy(alpha = 0.16f))
                            .border(
                                1.dp,
                                lighting.specularHighlight.copy(alpha = 0.4f),
                                RoundedCornerShape(14.dp)
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = state.importedPlaylistName ?: "YouTube Playlist",
                            style = MaterialTheme.typography.titleSmall,
                            color = LuminousWhite
                        )
                        Text(
                            text = buildString {
                                append("Imported ${state.totalImportedCount} track${if (state.totalImportedCount == 1) "" else "s"}")
                                if (state.hasMore) append(" · More available (capped at 500/batch)")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryInk
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (state.hasMore) {
                                TextButton(
                                    onClick = onImportMore,
                                    modifier = Modifier.testTag("yt_playlist_import_more_btn")
                                ) {
                                    Text("Import more", color = lighting.specularHighlight)
                                }
                            }
                            if (state.remoteDownloadableCount > 0) {
                                TextButton(
                                    onClick = onDownloadAll,
                                    modifier = Modifier.testTag("yt_playlist_download_all_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDownload,
                                        contentDescription = null,
                                        tint = lighting.specularHighlight,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Download all", color = lighting.specularHighlight)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                state.isImporting -> {
                    TextButton(
                        onClick = onCancelImport,
                        modifier = Modifier.testTag("yt_playlist_cancel_import_btn")
                    ) {
                        Text("Cancel import", color = DangerRose)
                    }
                }
                state.importedPlaylistId != null -> {
                    TextButton(
                        onClick = {
                            val pid = state.importedPlaylistId
                            onDismiss()
                            onOpenImportedPlaylist(pid)
                        },
                        modifier = Modifier.testTag("yt_playlist_open_btn")
                    ) {
                        Text("Open Playlist", color = lighting.specularHighlight)
                    }
                }
                else -> {
                    TextButton(
                        onClick = onStartImport,
                        enabled = state.urlInput.isNotBlank(),
                        modifier = Modifier.testTag("yt_playlist_start_import_btn")
                    ) {
                        Text("Import", color = lighting.specularHighlight)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("yt_playlist_dismiss_btn")
            ) {
                Text("Close", color = SecondaryInk)
            }
        }
    )
}

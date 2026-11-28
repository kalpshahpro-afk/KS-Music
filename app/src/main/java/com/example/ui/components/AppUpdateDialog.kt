package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ElevatedGlassSurface
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MidnightSlate
import com.example.ui.theme.MutedInk
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle
import com.example.viewmodel.AppUpdateUiState

@Composable
fun AppUpdateDialog(
    state: AppUpdateUiState,
    onDismiss: () -> Unit,
    onDownloadAndInstall: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenInBrowser: (String) -> Unit
) {
    val release = state.availableRelease ?: return
    val lighting = LocalStudioLighting.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MidnightSlate,
        titleContentColor = LuminousWhite,
        textContentColor = SecondaryInk,
        icon = {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = lighting.specularHighlight,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Update Available",
                    style = MaterialTheme.typography.titleLarge,
                    color = LuminousWhite
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "v${BuildConfig.VERSION_NAME} → ${release.tagName}",
                    style = StudioMonoReadoutStyle,
                    color = lighting.specularHighlight
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ElevatedGlassSurface.copy(alpha = 0.7f))
                        .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = release.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = LuminousWhite.copy(alpha = 0.90f)
                    )
                }

                if (state.isDownloading) {
                    val progress = state.downloadProgressFraction
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                color = lighting.specularHighlight,
                                trackColor = Color(0x28FFFFFF),
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(
                                color = lighting.specularHighlight,
                                trackColor = Color(0x28FFFFFF),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        val sizeText = if (state.totalBytes > 0L) {
                            "${formatMegabytes(state.downloadedBytes)} / ${formatMegabytes(state.totalBytes)}"
                        } else {
                            "${formatMegabytes(state.downloadedBytes)} downloaded…"
                        }
                        Text(
                            text = "Downloading ${release.tagName} · $sizeText",
                            style = StudioMonoReadoutStyle,
                            color = SecondaryInk
                        )
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = DangerRose
                    )
                }

                TextButton(
                    onClick = { onOpenInBrowser(release.apkDownloadUrl ?: release.htmlUrl) },
                    modifier = Modifier.testTag("update_dialog_browser_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInBrowser,
                        contentDescription = null,
                        tint = SecondaryInk,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Download in browser instead", color = SecondaryInk)
                }
            }
        },
        confirmButton = {
            if (state.isDownloading) {
                TextButton(
                    onClick = onCancelDownload,
                    modifier = Modifier.testTag("update_dialog_cancel_download_btn")
                ) {
                    Text("Cancel Download", color = DangerRose)
                }
            } else {
                TextButton(
                    onClick = onDownloadAndInstall,
                    modifier = Modifier.testTag("update_dialog_install_btn")
                ) {
                    Text("Download & Install", color = lighting.specularHighlight)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("update_dialog_later_btn")
            ) {
                Text("Later", color = SecondaryInk)
            }
        }
    )
}

@Composable
fun OpenSourceLicensesDialog(
    onDismiss: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MidnightSlate,
        titleContentColor = LuminousWhite,
        textContentColor = SecondaryInk,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Description,
                contentDescription = null,
                tint = lighting.specularHighlight,
                modifier = Modifier.size(26.dp)
            )
        },
        title = {
            Text(
                text = "Open-Source Licenses",
                style = MaterialTheme.typography.titleLarge,
                color = LuminousWhite
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LicenseEntry(
                    name = "NewPipeExtractor (v0.27.1)",
                    license = "GNU General Public License v3.0 (GPLv3)",
                    details = "Maintained by TeamNewPipe (github.com/TeamNewPipe/NewPipeExtractor). " +
                        "Used strictly for the opt-in, disabled-by-default experimental YouTube Music feature. " +
                        "Distributing builds that include NewPipeExtractor requires compliance with GNU GPLv3, " +
                        "including providing corresponding source code and license text."
                )
                HorizontalDivider(color = Color(0x20FFFFFF))
                LicenseEntry(
                    name = "AndroidX Media3 / ExoPlayer",
                    license = "Apache License 2.0",
                    details = "Audio playback engine, MediaSessionService, and gapless PCM pipeline."
                )
                HorizontalDivider(color = Color(0x20FFFFFF))
                LicenseEntry(
                    name = "Jetpack Compose, Room, DataStore & Glance",
                    license = "Apache License 2.0",
                    details = "Material 3 UI framework, local SQLite persistence, preferences, and home-screen widget."
                )
                HorizontalDivider(color = Color(0x20FFFFFF))
                LicenseEntry(
                    name = "OkHttp & Coil",
                    license = "Apache License 2.0",
                    details = "HTTP client and hardware-accelerated album artwork loading."
                )
                HorizontalDivider(color = Color(0x20FFFFFF))
                LicenseEntry(
                    name = "LRCLIB",
                    license = "Community Public Lyrics API",
                    details = "Opt-in synced lyrics lookup (lrclib.net), disabled by default."
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("licenses_dialog_close_btn")
            ) {
                Text("Close", color = lighting.specularHighlight)
            }
        }
    )
}

@Composable
private fun LicenseEntry(
    name: String,
    license: String,
    details: String
) {
    val lighting = LocalStudioLighting.current
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            color = LuminousWhite
        )
        Text(
            text = license,
            style = StudioMonoReadoutStyle,
            color = lighting.specularHighlight
        )
        Text(
            text = details,
            style = MaterialTheme.typography.bodySmall,
            color = MutedInk
        )
    }
}

private fun formatMegabytes(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
    return "%.1f MB".format(mb)
}

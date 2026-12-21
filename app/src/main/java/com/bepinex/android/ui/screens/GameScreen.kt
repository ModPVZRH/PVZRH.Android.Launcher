package com.bepinex.android.ui.screens

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.automirrored.outlined.Announcement
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.bepinex.android.GameDetector
import com.bepinex.android.R
import com.bepinex.android.ui.components.rememberRemoteImage
import com.bepinex.android.ui.onboarding.LocalCoachMarkTargets
import com.bepinex.android.ui.theme.glassContainerColor
import com.bepinex.android.ui.theme.glassSurface
import com.bepinex.android.ui.theme.glassTopBarColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameScreen(
    listState: LazyListState,
    detectedGames: List<GameDetector.DetectedGame>,
    selectedGame: GameDetector.DetectedGame?,
    isScanning: Boolean,
    isFrameworkReady: Boolean,
    isExtracting: Boolean,
    extractionStatus: String,
    extractionError: String? = null,
    gameBannerUrl: String? = null,
    activeModpackName: String?,
    activeModpackEnabledCount: Int,
    activeModpackModCount: Int,
    onSelectGame: (GameDetector.DetectedGame) -> Unit,
    onRescan: () -> Unit,
    onLaunch: () -> Unit,
    onManageSaves: () -> Unit,
    onManageModpacks: () -> Unit,
    onExportLogs: () -> Unit,
    onShowAnnouncement: () -> Unit = {},
    showIncompleteBanner: Boolean = false,
    isSwitchingModpack: Boolean = false
) {
    Scaffold(
        containerColor = glassContainerColor(MaterialTheme.colorScheme.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    BoxWithConstraints {
                        val compact = maxWidth < 184.dp * LocalDensity.current.fontScale
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "PVZRH",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!compact) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Launcher",
                                    fontWeight = FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                ),
                modifier = Modifier.glassSurface(
                    RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
                ),
                colors = glassTopBarColors(),
                actions = {
                    val coachTargets = LocalCoachMarkTargets.current
                    IconButton(onClick = onShowAnnouncement) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Announcement,
                            contentDescription = stringResource(R.string.update_announcement)
                        )
                    }
                    IconButton(
                        onClick = onRescan,
                        enabled = !isScanning
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.rescan)
                        )
                    }
                    IconButton(
                        onClick = onExportLogs,
                        modifier = if (coachTargets != null) {
                            Modifier.onGloballyPositioned(coachTargets::updateExportLogs)
                        } else Modifier
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = stringResource(R.string.crash_export_logs)
                        )
                    }
                }
            )
        }
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val horizontalPadding = if (maxWidth >= 600.dp) 24.dp else 16.dp
            val twoColumns = maxWidth >= 640.dp

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = 960.dp)
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = horizontalPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)
            ) {
                if (showIncompleteBanner) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                com.bepinex.android.update.MarkdownText(
                                    rawText = stringResource(R.string.lang_incomplete_message),
                                    style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onErrorContainer),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                when {
                    isScanning -> item { ScanningCard() }
                    detectedGames.isEmpty() -> item { EmptyGamesCard(onRescan = onRescan) }
                }
                selectedGame?.let { game ->
                    item(key = "selected-${game.packageName}") {
                        val coachTargets = LocalCoachMarkTargets.current
                        val gameInfo: @Composable () -> Unit = {
                            GameHeader(game, gameBannerUrl, isFrameworkReady, isExtracting, extractionError, twoColumns)
                        }
                        val actions: @Composable () -> Unit = {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = MaterialTheme.shapes.extraLarge
                            ) {
                                Column {
                                    GameActionRow(
                                        icon = if (activeModpackName == null) Icons.Outlined.Block else Icons.Filled.FolderZip,
                                        title = activeModpackName ?: stringResource(R.string.modpack_vanilla),
                                        summary = if (activeModpackName == null) {
                                            stringResource(R.string.modpack_vanilla_desc)
                                        } else {
                                            stringResource(R.string.modpack_mod_count_ratio,
                                                activeModpackEnabledCount, activeModpackModCount)
                                        },
                                        onClick = onManageModpacks
                                    )
                                    HorizontalDivider(
                                        Modifier.padding(start = 68.dp, end = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f)
                                    )
                                    GameActionRow(
                                        icon = Icons.Outlined.Save,
                                        title = stringResource(R.string.game_manage_saves),
                                        summary = stringResource(R.string.game_manage_saves_desc),
                                        onClick = onManageSaves,
                                        modifier = if (coachTargets != null) {
                                            Modifier.onGloballyPositioned(coachTargets::updateSaves)
                                        } else Modifier
                                    )
                                }
                            }
                            LaunchButton(
                                isFrameworkReady, isExtracting, extractionStatus, extractionError,
                                isSwitchingModpack, onLaunch,
                                modifier = if (coachTargets != null) {
                                    Modifier.onGloballyPositioned(coachTargets::updateLaunch)
                                } else Modifier
                            )
                        }
                        if (twoColumns) {
                            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                Column(Modifier.weight(1f)) { gameInfo() }
                                Column(Modifier.weight(1f), Arrangement.spacedBy(16.dp)) { actions() }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                gameInfo()
                                actions()
                            }
                        }
                    }
                }

                // The selected install already has a launch panel. Only offer alternatives here.
                val alternatives = detectedGames.filterNot { it.packageName == selectedGame?.packageName }
                if (!isScanning && alternatives.isNotEmpty()) {
                    item {
                        Text(
                            stringResource(if (selectedGame == null) R.string.nav_games else R.string.other_games),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 8.dp).semantics { heading() }
                        )
                    }
                    items(alternatives, key = { it.packageName }) { game ->
                        GameSelectionCard(game, onClick = { onSelectGame(game) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanningCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.scanning),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EmptyGamesCard(onRescan: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Outlined.SearchOff,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.no_games_found),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.no_games_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onRescan) {
                Icon(Icons.Filled.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.scan_again))
            }
        }
    }
}

@Composable
private fun GameSelectionCard(
    game: GameDetector.DetectedGame,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GameIcon(game.icon, Modifier.size(52.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = game.label,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = game.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "v${game.versionName} · ${game.unityVersion ?: "Unity"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GameHeader(
    game: GameDetector.DetectedGame,
    bannerUrl: String?,
    ready: Boolean,
    extracting: Boolean,
    error: String?,
    twoColumns: Boolean
) {
    val colors = MaterialTheme.colorScheme
    val largeText = LocalDensity.current.fontScale > 1.3f
    val failed = !ready && !extracting && error != null
    Surface(color = colors.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
        Column {
            Box {
                Image(
                    bitmap = rememberRemoteImage(bannerUrl, maxEdge = 1280)
                        ?: ImageBitmap.imageResource(R.drawable.game_banner),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(if (twoColumns) 2.2f else 16f / 9f)
                )
                if (largeText) {
                    GameIcon(game.icon, Modifier.padding(16.dp).size(52.dp))
                } else {
                    Surface(
                        color = colors.surfaceContainerLow,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.padding(16.dp).fillMaxWidth(.62f).wrapContentWidth(Alignment.Start)
                    ) {
                        FrameworkStatus(ready, failed, Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }
            }
            Row(
                modifier = Modifier.padding(if (twoColumns) 14.dp else 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!largeText) GameIcon(game.icon, Modifier.size(if (twoColumns) 52.dp else 60.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (largeText) FrameworkStatus(ready, failed)
                    Text(
                        game.label,
                        style = if (largeText || twoColumns) MaterialTheme.typography.titleMedium
                            else MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        "v${game.versionName} · IL2CPP · arm64-v8a",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                    Text(
                        game.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun FrameworkStatus(ready: Boolean, failed: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (failed || ready) {
            Icon(
                if (failed) Icons.Filled.Warning else Icons.Filled.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (failed) colors.error else colors.primary
            )
        }
        Text(
            stringResource(when {
                ready -> R.string.framework_ready
                failed -> R.string.framework_setup_failed
                else -> R.string.framework_setting_up
            }),
            style = MaterialTheme.typography.labelMedium,
            color = if (failed) colors.error else colors.onSurface
        )
    }
}

@Composable
private fun GameActionRow(
    icon: ImageVector,
    title: String,
    summary: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.padding(9.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LaunchButton(
    ready: Boolean,
    extracting: Boolean,
    status: String,
    error: String?,
    switching: Boolean,
    onLaunch: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (extracting || switching) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        if (extracting && status.isNotBlank()) {
            Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else if (!error.isNullOrBlank()) {
        Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
    Button(
        onClick = onLaunch,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = RoundedCornerShape(18.dp),
        enabled = !extracting && !switching
    ) {
        if (!extracting && !switching) {
            Icon(if (ready) Icons.Filled.PlayArrow else Icons.Filled.Refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            stringResource(when {
                switching -> R.string.modpack_switching
                extracting -> R.string.framework_setting_up
                ready -> R.string.launch
                else -> R.string.framework_retry
            }),
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
fun GameIcon(drawable: Drawable?, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                shape = RoundedCornerShape(14.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        if (drawable != null) {
            val bitmap = remember(drawable) {
                runCatching { drawable.toBitmap().asImageBitmap() }.getOrNull()
            }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                FallbackGameIcon()
            }
        } else {
            FallbackGameIcon()
        }
    }
}

@Composable
private fun FallbackGameIcon() {
    Icon(
        imageVector = Icons.Filled.SportsEsports,
        contentDescription = null,
        modifier = Modifier.fillMaxSize(0.6f),
        tint = MaterialTheme.colorScheme.onPrimaryContainer
    )
}

fun formatFileSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "%.1f MB".format(bytes.toDouble() / (1024 * 1024))
}

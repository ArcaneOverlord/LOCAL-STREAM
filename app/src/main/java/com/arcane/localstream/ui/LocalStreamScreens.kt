@file:OptIn(ExperimentalMaterial3Api::class)

package com.arcane.localstream.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arcane.localstream.BuildConfig
import com.arcane.localstream.data.AccessRuleEntity
import com.arcane.localstream.data.AuditLogEntity
import com.arcane.localstream.data.DownloadPolicy
import com.arcane.localstream.data.KeyPolicy
import com.arcane.localstream.data.ShareEntity
import com.arcane.localstream.data.Visibility
import com.arcane.localstream.service.ServerStatus
import com.arcane.localstream.saf.PersistedSafGrant
import com.arcane.localstream.saf.PathGuard
import com.arcane.localstream.saf.PathGuardResult
import kotlinx.coroutines.delay
import java.util.Date
import java.text.DateFormat
import com.arcane.localstream.ui.qr.QrMatrixEncoder
import com.arcane.localstream.ui.theme.ObsidianTokens
import java.util.UUID

@Composable
private fun HairlineDivider(
    modifier: Modifier = Modifier,
    color: Color = ObsidianTokens.OutlineVariant.copy(alpha = 0.6f)
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(color)
    )
}

@Composable
fun LocalStreamApp(
    viewModel: LocalStreamViewModel,
    onRequestAddFolder: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val rules by viewModel.selectedShareRules.collectAsState()
    val clipboard = LocalClipboardManager.current

    val running = state.serverStatus as? ServerStatus.Running
    val primaryUrl = running?.addresses?.firstOrNull()?.let { "http://$it:${running.port}" }
        ?: "http://0.0.0.0:${state.port}"

    Scaffold(
        containerColor = ObsidianTokens.Surface,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianTokens.Surface)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            tint = ObsidianTokens.Primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Local Stream",
                            style = MaterialTheme.typography.headlineMedium,
                            color = ObsidianTokens.OnSurface
                        )
                    }
                    Surface(
                        color = ObsidianTokens.SurfaceContainerLow,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, ObsidianTokens.OutlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = ObsidianTokens.Secondary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "SAF · HTTP",
                                style = MaterialTheme.typography.labelSmall,
                                color = ObsidianTokens.OnSurfaceVariant
                            )
                        }
                    }
                }
                HairlineDivider()
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = ObsidianTokens.SurfaceContainerLowest,
                tonalElevation = 0.dp
            ) {
                AppTab.values().forEach { tab ->
                    val icon: ImageVector = when (tab) {
                        AppTab.SERVER -> Icons.Default.Home
                        AppTab.SHARES -> Icons.Default.Menu
                        AppTab.KEYS -> Icons.Default.Lock
                        AppTab.LOGS -> Icons.Default.List
                        AppTab.SETTINGS -> Icons.Default.Settings
                    }
                    NavigationBarItem(
                        selected = state.activeTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        icon = { Icon(icon, contentDescription = tab.label) },
                        label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = ObsidianTokens.Primary,
                            selectedTextColor = ObsidianTokens.Primary,
                            unselectedIconColor = ObsidianTokens.OnSurfaceVariant,
                            unselectedTextColor = ObsidianTokens.OnSurfaceVariant,
                            indicatorColor = ObsidianTokens.SurfaceContainerHigh
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (state.activeTab) {
                AppTab.SERVER -> ServerDashboardTab(
                    state = state,
                    primaryUrl = primaryUrl,
                    onToggleServer = viewModel::toggleServer,
                    onCopyUrl = { clipboard.setText(AnnotatedString(primaryUrl)) },
                    onShowQr = { viewModel.setShowQrSheet(true) },
                    onAddFolder = onRequestAddFolder,
                    onOpenShares = { viewModel.selectTab(AppTab.SHARES) }
                )
                AppTab.SHARES -> SharesRulesTab(
                    shares = state.shares,
                    rules = rules,
                    onAddFolder = onRequestAddFolder,
                    onSelectShare = viewModel::loadRulesForShare,
                    onToggleShare = viewModel::toggleShareEnabled,
                    onSaveRule = viewModel::saveRule,
                    onCopyShareId = { clipboard.setText(AnnotatedString(it)) },
                    onRevokeFolder = viewModel::revokeFolderAccess
                )
                AppTab.KEYS -> KeysManagerTab(
                    state = state,
                    onCopy = { clipboard.setText(AnnotatedString(it)) },
                    onCreateScopedKey = viewModel::createScopedKey,
                    onDismissGenerated = viewModel::clearLastGeneratedKey,
                    onRevoke = viewModel::revokeKey
                )
                AppTab.LOGS -> LogsTab(
                    logs = state.logs,
                    filter = state.logFilter,
                    onFilterChange = viewModel::setLogFilter
                )
                AppTab.SETTINGS -> SettingsTab(
                    port = state.port,
                    autoStopLabel = state.autoStopLabel,
                    persistedSafGrants = state.persistedSafGrants,
                    refreshedAtEpochMs = state.safPermissionsRefreshedAtEpochMs,
                    inspectorError = state.safPermissionInspectorError,
                    onRefreshSafPermissions = viewModel::refreshSafPermissions,
                    onPortChange = viewModel::setPort,
                    onAutoStopChange = viewModel::setAutoStopLabel
                )
            }
        }
    }

    if (state.showQrSheet) {
        val qrPayload = primaryUrl
        QrShareSheetDialog(
            payload = qrPayload,
            onCopy = { clipboard.setText(AnnotatedString(qrPayload)) },
            onDismiss = { viewModel.setShowQrSheet(false) }
        )
    }
}

@Composable
private fun ServerDashboardTab(
    state: DashboardUiState,
    primaryUrl: String,
    onToggleServer: () -> Unit,
    onCopyUrl: () -> Unit,
    onShowQr: () -> Unit,
    onAddFolder: () -> Unit,
    onOpenShares: () -> Unit
) {
    val isRunning = state.serverStatus is ServerStatus.Running
    val isError = state.serverStatus is ServerStatus.Error
    val totalBytes = remember(state.logs) { state.logs.sumOf { it.bytesSent } }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Surface(
                color = ObsidianTokens.SurfaceContainerLow,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, ObsidianTokens.OutlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val badgeColor = when {
                                    isError -> ObsidianTokens.Error
                                    isRunning -> ObsidianTokens.Primary
                                    else -> ObsidianTokens.OnSurfaceVariant
                                }
                                Surface(
                                    color = badgeColor.copy(alpha = 0.14f),
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(badgeColor)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = when (state.serverStatus) {
                                                is ServerStatus.Running -> "Running"
                                                is ServerStatus.Starting -> "Starting"
                                                is ServerStatus.Error -> "Error"
                                                ServerStatus.Stopped -> "Stopped"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = badgeColor
                                        )
                                    }
                                }
                                Text(
                                    text = "LAN · 0.0.0.0",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ObsidianTokens.OnSurfaceVariant
                                )
                            }
                            Text(
                                text = when (val s = state.serverStatus) {
                                    is ServerStatus.Running -> "Server online"
                                    is ServerStatus.Error -> s.message
                                    else -> "Server offline"
                                },
                                style = MaterialTheme.typography.headlineLarge,
                                color = ObsidianTokens.OnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(Modifier.width(12.dp))

                        Surface(
                            onClick = onToggleServer,
                            color = if (isRunning) ObsidianTokens.Primary else ObsidianTokens.SurfaceContainerHigh,
                            contentColor = if (isRunning) ObsidianTokens.OnPrimary else ObsidianTokens.OnSurface,
                            shape = RoundedCornerShape(8.dp),
                            border = if (isRunning) null else BorderStroke(1.dp, ObsidianTokens.OutlineVariant),
                            modifier = Modifier.size(56.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = if (isRunning) "Stop Server" else "Start Server",
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        color = ObsidianTokens.SurfaceContainerLowest,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, ObsidianTokens.OutlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "LAN endpoint",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ObsidianTokens.Outline
                                )
                                Text(
                                    text = primaryUrl,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isRunning) ObsidianTokens.Secondary else ObsidianTokens.Outline,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                IconButton(onClick = onCopyUrl) {
                                    Text(
                                        text = "CPY",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ObsidianTokens.OnSurface
                                    )
                                }
                                OutlinedButton(
                                    onClick = onShowQr,
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.Info, contentDescription = null, tint = ObsidianTokens.Secondary)
                                    Spacer(Modifier.width(4.dp))
                                    Text("QR", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }

                    HairlineDivider(color = ObsidianTokens.OutlineVariant.copy(alpha = 0.5f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Scoped Storage (SAF) · Private by default",
                            style = MaterialTheme.typography.bodySmall,
                            color = ObsidianTokens.OnSurfaceVariant
                        )
                        Text(
                            text = state.autoStopLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = ObsidianTokens.OnSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TelemetryCard(
                    modifier = Modifier.weight(1f),
                    title = "Audit events",
                    value = "${state.logs.size}",
                    subtitle = "${state.logs.count { it.statusCode >= 400 }} blocked",
                    accent = ObsidianTokens.Secondary
                )
                TelemetryCard(
                    modifier = Modifier.weight(1f),
                    title = "Bytes served",
                    value = formatBytesCompact(totalBytes),
                    subtitle = "${state.keys.size} keys · ${state.shares.count { it.isEnabled }} live",
                    accent = ObsidianTokens.Primary
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Active shares", style = MaterialTheme.typography.titleMedium, color = ObsidianTokens.OnSurface)
                    Surface(color = ObsidianTokens.SurfaceContainerHigh, shape = CircleShape) {
                        Text(
                            text = "${state.shares.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ObsidianTokens.OnSurface,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                TextButton(onClick = onAddFolder) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = ObsidianTokens.Primary)
                    Spacer(Modifier.width(4.dp))
                    Text("Add folder", color = ObsidianTokens.Primary)
                }
            }
        }

        if (state.shares.isEmpty()) {
            item {
                Surface(
                    color = ObsidianTokens.SurfaceContainerLow,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, ObsidianTokens.OutlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("No SAF folders added yet", style = MaterialTheme.typography.titleMedium, color = ObsidianTokens.OnSurface)
                        Text(
                            "Grant a persistable folder via Android's directory picker to expose it over LAN.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ObsidianTokens.OnSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(state.shares, key = { it.id }) { share ->
                Surface(
                    color = ObsidianTokens.SurfaceContainerLow,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, ObsidianTokens.OutlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenShares() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(share.alias, style = MaterialTheme.typography.titleMedium, color = ObsidianTokens.OnSurface)
                            Text(
                                text = "${share.defaultVisibility.name} · ${if (share.hasPersistableWrite) "RW-capable" else "Read-only"} · ${share.defaultDownloadPolicy.name}",
                                style = MaterialTheme.typography.bodySmall,
                                color = ObsidianTokens.OnSurfaceVariant
                            )
                        }
                        Icon(Icons.Default.ArrowForward, contentDescription = null, tint = ObsidianTokens.OnSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun formatBytesCompact(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format("%.1f MB", mb)
    return String.format("%.2f GB", mb / 1024.0)
}

@Composable
private fun TelemetryCard(
    modifier: Modifier,
    title: String,
    value: String,
    subtitle: String,
    accent: Color
) {
    Surface(
        modifier = modifier,
        color = ObsidianTokens.SurfaceContainerLow,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, ObsidianTokens.OutlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = ObsidianTokens.OnSurfaceVariant)
            Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.headlineMedium, color = accent)
            Text(subtitle, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = ObsidianTokens.Outline)
        }
    }
}

@Composable
private fun SharesRulesTab(
    shares: List<ShareEntity>,
    rules: List<AccessRuleEntity>,
    onAddFolder: () -> Unit,
    onSelectShare: (String) -> Unit,
    onToggleShare: (ShareEntity) -> Unit,
    onSaveRule: (AccessRuleEntity) -> Unit,
    onCopyShareId: (String) -> Unit,
    onRevokeFolder: (ShareEntity) -> Unit
) {
    var activeShare by remember { mutableStateOf<ShareEntity?>(null) }
    var pendingRevokeShare by remember { mutableStateOf<ShareEntity?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Shares & Rules", style = MaterialTheme.typography.headlineMedium, color = ObsidianTokens.OnSurface)
                Button(
                    onClick = onAddFolder,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ObsidianTokens.Primary,
                        contentColor = ObsidianTokens.OnPrimary
                    )
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Add folder")
                }
            }
        }

        item {
            Text(
                "Add a folder here, then copy its Share ID into the hosted browser. New shares are private and normally require the Master key from the Keys tab.",
                style = MaterialTheme.typography.bodySmall,
                color = ObsidianTokens.OnSurfaceVariant
            )
        }

        items(shares, key = { it.id }) { share ->
            Surface(
                color = ObsidianTokens.SurfaceContainerLow,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, ObsidianTokens.OutlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(share.alias, style = MaterialTheme.typography.titleMedium, color = ObsidianTokens.OnSurface)
                            Text(
                                text = share.treeUri,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                color = ObsidianTokens.Outline,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(checked = share.isEnabled, onCheckedChange = { onToggleShare(share) })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Share ID", style = MaterialTheme.typography.labelSmall, color = ObsidianTokens.Outline)
                            Text(share.id, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = ObsidianTokens.Secondary)
                        }
                        IconButton(onClick = { onCopyShareId(share.id) }) {
                            Text("COPY", style = MaterialTheme.typography.labelSmall, color = ObsidianTokens.Secondary)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                onSelectShare(share.id)
                                activeShare = share
                            }
                        ) {
                            Text("Edit rules")
                        }
                        OutlinedButton(
                            onClick = { pendingRevokeShare = share },
                            border = BorderStroke(1.dp, ObsidianTokens.Error.copy(alpha = 0.7f))
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = ObsidianTokens.Error)
                            Spacer(Modifier.width(4.dp))
                            Text("Revoke access", color = ObsidianTokens.Error)
                        }
                    }
                }
            }
        }
    }

    pendingRevokeShare?.let { share ->
        AlertDialog(
            onDismissRequest = { pendingRevokeShare = null },
            containerColor = ObsidianTokens.SurfaceContainerHigh,
            title = { Text("Revoke folder access?", color = ObsidianTokens.OnSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Local Stream will release its saved Android permission for “${share.alias}” and remove this folder from its shares.", color = ObsidianTokens.OnSurface)
                    Text("This also removes duplicate registrations of the same folder and their folder-scoped keys.", color = ObsidianTokens.OnSurfaceVariant)
                    Text("Your actual folder and every file inside it will remain untouched. You can share it again later by selecting it again.", color = ObsidianTokens.Secondary)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onRevokeFolder(share)
                    pendingRevokeShare = null
                    if (activeShare?.treeUri == share.treeUri) activeShare = null
                }) {
                    Text("Revoke access", color = ObsidianTokens.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRevokeShare = null }) {
                    Text("Keep access", color = ObsidianTokens.OnSurfaceVariant)
                }
            }
        )
    }

    activeShare?.let { share ->
        val shareRules = rules.filter { it.shareId == share.id }
        val rootRule = shareRules.firstOrNull { it.relativePath.isBlank() } ?: remember(share.id) {
            AccessRuleEntity(
                id = "rule_${share.id}_root",
                shareId = share.id,
                relativePath = "",
                visibility = share.defaultVisibility,
                allowRead = true,
                allowWrite = false,
                allowDelete = false,
                downloadPolicy = share.defaultDownloadPolicy,
                keyPolicy = share.defaultKeyPolicy
            )
        }
        var rulePath by remember(share.id) { mutableStateOf("") }
        val normalizedPathResult = PathGuard.normalizeRelativePath(if (rulePath.isEmpty()) "" else rulePath)
        val normalizedRulePath = (normalizedPathResult as? PathGuardResult.Valid)?.normalizedPath
        val selectedRule = shareRules.firstOrNull { it.relativePath == normalizedRulePath } ?: rootRule
        var visibility by remember(selectedRule.id, rulePath) { mutableStateOf(selectedRule.visibility) }
        var downloadPolicy by remember(selectedRule.id, rulePath) { mutableStateOf(selectedRule.downloadPolicy) }
        var keyPolicy by remember(selectedRule.id, rulePath) { mutableStateOf(selectedRule.keyPolicy) }
        var requiredKeyId by remember(selectedRule.id, rulePath) { mutableStateOf(selectedRule.requiredKeyId.orEmpty()) }
        var allowRead by remember(selectedRule.id, rulePath) { mutableStateOf(selectedRule.allowRead) }
        var allowWrite by remember(selectedRule.id, rulePath) { mutableStateOf(selectedRule.allowWrite) }
        var allowDelete by remember(selectedRule.id, rulePath) { mutableStateOf(selectedRule.allowDelete) }

        AlertDialog(
            onDismissRequest = { activeShare = null },
            containerColor = ObsidianTokens.SurfaceContainerHigh,
            title = { Text("Rule · ${share.alias}", color = ObsidianTokens.OnSurface) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = rulePath,
                        onValueChange = { rulePath = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Relative folder/file path (blank = root)") },
                        supportingText = { Text("Exact paths inherit to descendants only when they are folders. Example: Documents/Private") },
                        singleLine = true
                    )
                    if (normalizedRulePath == null) {
                        Text("Invalid path. Remove traversal, empty segments, encoded separators and backslashes.", color = ObsidianTokens.Error, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Visibility: ${visibility.name}", color = ObsidianTokens.OnSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Visibility.values().forEach { v ->
                            FilterChip(selected = visibility == v, onClick = { visibility = v; if (v != Visibility.PUBLIC && keyPolicy == KeyPolicy.NO_KEY) keyPolicy = KeyPolicy.MASTER_KEY }, label = { Text(v.name) })
                        }
                    }
                    Text("Download: ${downloadPolicy.name}", color = ObsidianTokens.OnSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(DownloadPolicy.STREAM_ONLY, DownloadPolicy.ALL, DownloadPolicy.NONE).forEach { dp ->
                            FilterChip(selected = downloadPolicy == dp, onClick = { downloadPolicy = dp }, label = { Text(dp.name) })
                        }
                    }
                    Text("Key policy: ${keyPolicy.name}", color = ObsidianTokens.OnSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        KeyPolicy.values().forEach { policy ->
                            FilterChip(
                                selected = keyPolicy == policy,
                                onClick = { keyPolicy = policy },
                                enabled = policy != KeyPolicy.NO_KEY || visibility == Visibility.PUBLIC,
                                label = { Text(policy.name) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = requiredKeyId,
                        onValueChange = { requiredKeyId = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Required key ID (optional)") },
                        singleLine = true
                    )
                    listOf(
                        Triple("Allow read", allowRead, { value: Boolean -> allowRead = value }),
                        Triple("Allow write (requires SAF grant)", allowWrite, { value: Boolean -> allowWrite = value }),
                        Triple("Allow delete (requires SAF grant)", allowDelete, { value: Boolean -> allowDelete = value })
                    ).forEach { (label, checked, onChange) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(label, color = ObsidianTokens.OnSurface)
                            Switch(
                                checked = checked,
                                onCheckedChange = onChange,
                                enabled = label == "Allow read" || share.hasPersistableWrite
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val path = normalizedRulePath ?: return@TextButton
                        val existing = shareRules.firstOrNull { it.relativePath == path }
                        val base = existing ?: if (path.isBlank()) rootRule else AccessRuleEntity(
                            id = "rule_${UUID.randomUUID().toString().take(8)}",
                            shareId = share.id,
                            relativePath = path
                        )
                        onSaveRule(
                            base.copy(
                                relativePath = path,
                                visibility = visibility,
                                allowRead = allowRead,
                                downloadPolicy = downloadPolicy,
                                keyPolicy = keyPolicy,
                                requiredKeyId = requiredKeyId.trim().ifBlank { null },
                                allowWrite = allowWrite && share.hasPersistableWrite,
                                allowDelete = allowDelete && share.hasPersistableWrite
                            )
                        )
                        activeShare = null
                    },
                    enabled = normalizedRulePath != null
                ) {
                    Text("Save", color = ObsidianTokens.Primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { activeShare = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun KeysManagerTab(
    state: DashboardUiState,
    onCopy: (String) -> Unit,
    onCreateScopedKey: (String, String?, Long?, Int?) -> Unit,
    onDismissGenerated: () -> Unit,
    onRevoke: (String) -> Unit
) {
    var labelInput by remember { mutableStateOf("") }
    var scopeInput by remember { mutableStateOf("") }
    var ttlHoursInput by remember { mutableStateOf("24") }
    var maxUsesInput by remember { mutableStateOf("") }
    var revealMasterKey by remember { mutableStateOf(false) }
    LaunchedEffect(revealMasterKey) {
        if (revealMasterKey) {
            delay(30_000L)
            revealMasterKey = false
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Keys", style = MaterialTheme.typography.headlineMedium, color = ObsidianTokens.OnSurface)
        }
        item {
            Surface(
                color = ObsidianTokens.SurfaceContainerLow,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, ObsidianTokens.OutlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Master key (Keystore-backed)", style = MaterialTheme.typography.titleMedium, color = ObsidianTokens.OnSurface)
                    Text(
                        text = state.masterKeyPlaintext?.let { if (revealMasterKey) it else "••••••••••••••••••••" } ?: "Unavailable",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = ObsidianTokens.Secondary
                    )
                    state.masterKeyPlaintext?.let { mk ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { revealMasterKey = !revealMasterKey }) {
                                Text(if (revealMasterKey) "Hide master key" else "Reveal master key")
                            }
                            OutlinedButton(onClick = { onCopy(mk) }) {
                                Text("Copy master key")
                            }
                        }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { labelInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("New key label") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = scopeInput,
                    onValueChange = { scopeInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Share ID scope (blank = all shares)") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ttlHoursInput,
                        onValueChange = { ttlHoursInput = it.filter { char -> char.isDigit() } },
                        modifier = Modifier.weight(1f),
                        label = { Text("Expiry hours (0 = never)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = maxUsesInput,
                        onValueChange = { maxUsesInput = it.filter(Char::isDigit) },
                        modifier = Modifier.weight(1f),
                        label = { Text("Max uses (blank = unlimited)") },
                        singleLine = true
                    )
                }
                Button(
                    onClick = {
                        val ttl = ttlHoursInput.toLongOrNull()?.takeIf { it > 0L }
                        val maxUses = maxUsesInput.toIntOrNull()?.takeIf { it > 0 }
                        onCreateScopedKey(labelInput, scopeInput.trim().ifBlank { null }, ttl, maxUses)
                        labelInput = ""
                        scopeInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ObsidianTokens.Primary,
                        contentColor = ObsidianTokens.OnPrimary
                    )
                ) {
                    Text("Create key")
                }
            }
        }
        state.lastGeneratedKeyPlaintext?.let { secret ->
            item {
                Surface(
                    color = ObsidianTokens.SurfaceContainerHigh,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, ObsidianTokens.Primary)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Copy once — shown only now:", style = MaterialTheme.typography.labelMedium, color = ObsidianTokens.Primary)
                        Text(secret, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = ObsidianTokens.OnSurface)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { onCopy(secret) }) { Text("Copy") }
                            TextButton(onClick = onDismissGenerated) { Text("Dismiss") }
                        }
                    }
                }
            }
        }
        items(state.keys, key = { it.id }) { key ->
            Surface(
                color = ObsidianTokens.SurfaceContainerLow,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, ObsidianTokens.OutlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(key.label, style = MaterialTheme.typography.titleMedium, color = ObsidianTokens.OnSurface)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = key.id,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                color = ObsidianTokens.Secondary
                            )
                            TextButton(onClick = { onCopy(key.id) }) { Text("Copy ID") }
                        }
                        Text(
                            text = "Scope: ${key.scopeShareId ?: "Global"} · Uses: ${key.usesCount}/${key.maxUses?.toString() ?: "∞"} · Expires: ${key.expiresAtEpochMs?.let { java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) } ?: "Never"}",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                            color = ObsidianTokens.OnSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onRevoke(key.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Revoke key", tint = ObsidianTokens.Error)
                    }
                }
            }
        }
    }
}

@Composable
private fun LogsTab(
    logs: List<AuditLogEntity>,
    filter: String,
    onFilterChange: (String) -> Unit
) {
    val filtered = remember(logs, filter) {
        when (filter) {
            "DENIED" -> logs.filter { it.statusCode >= 400 }
            "OK" -> logs.filter { it.statusCode in 200..299 }
            else -> logs
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL", "OK", "DENIED").forEach { tag ->
                    FilterChip(
                        selected = filter == tag,
                        onClick = { onFilterChange(tag) },
                        label = { Text(tag) }
                    )
                }
            }
        }
        items(filtered, key = { it.id }) { entry ->
            val isDenied = entry.statusCode >= 400
            Surface(
                color = ObsidianTokens.SurfaceContainerLow,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, if (isDenied) ObsidianTokens.Error.copy(alpha = 0.5f) else ObsidianTokens.OutlineVariant)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = "${entry.method} ${entry.statusCode} · ${entry.outcome}",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isDenied) ObsidianTokens.Error else ObsidianTokens.Primary
                        )
                        Text(
                            text = "${entry.bytesSent} B",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                            color = ObsidianTokens.OnSurfaceVariant
                        )
                    }
                    Text(
                        text = entry.path,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = ObsidianTokens.OnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    port: Int,
    autoStopLabel: String,
    persistedSafGrants: List<PersistedSafGrant>,
    refreshedAtEpochMs: Long?,
    inspectorError: String?,
    onRefreshSafPermissions: () -> Unit,
    onPortChange: (Int) -> Unit,
    onAutoStopChange: (String) -> Unit
) {
    if (BuildConfig.DEBUG) {
        LaunchedEffect(Unit) { onRefreshSafPermissions() }
    }
    var portText by remember(port) { mutableStateOf(port.toString()) }

    Column(
        modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = ObsidianTokens.OnSurface)
        OutlinedTextField(
            value = portText,
            onValueChange = { raw ->
                portText = raw.filter { it.isDigit() }
                portText.toIntOrNull()?.let(onPortChange)
            },
            label = { Text("Server port (1024–65535)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text("Auto-stop timer", style = MaterialTheme.typography.titleMedium, color = ObsidianTokens.OnSurface)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Auto-stop 15m", "Auto-stop 1h", "Auto-stop 4h", "Never").forEach { label ->
                FilterChip(
                    selected = autoStopLabel == label,
                    onClick = { onAutoStopChange(label) },
                    label = { Text(label) }
                )
            }
        }
        if (BuildConfig.DEBUG) {
        HairlineDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("SAF permission inspector (debug testing)", style = MaterialTheme.typography.titleLarge, color = ObsidianTokens.OnSurface)
        Text(
            "Read-only diagnostic of Android persisted folder grants. It does not change permissions or prove that a provider can open a file; temporary grants are not listed.",
            style = MaterialTheme.typography.bodySmall,
            color = ObsidianTokens.OnSurfaceVariant
        )
        OutlinedButton(onClick = onRefreshSafPermissions) {
            Icon(Icons.Default.Refresh, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Refresh permissions")
        }
        refreshedAtEpochMs?.let { checkedAt ->
            Text(
                "Last checked: ${DateFormat.getTimeInstance().format(Date(checkedAt))}",
                style = MaterialTheme.typography.labelSmall,
                color = ObsidianTokens.OnSurfaceVariant
            )
        }
        inspectorError?.let { error ->
            Text(error, style = MaterialTheme.typography.bodySmall, color = ObsidianTokens.Error)
        }
        Text(
            "Persisted grants: ${persistedSafGrants.size}",
            style = MaterialTheme.typography.titleMedium,
            color = ObsidianTokens.OnSurface
        )
        if (persistedSafGrants.isEmpty()) {
            Text(
                "No persisted SAF folder grants were reported at the last refresh.",
                style = MaterialTheme.typography.bodySmall,
                color = ObsidianTokens.OnSurfaceVariant
            )
        } else {
            persistedSafGrants.forEach { grant ->
                Surface(
                    color = ObsidianTokens.SurfaceContainerLow,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, ObsidianTokens.OutlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            grant.uri,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                            color = ObsidianTokens.OnSurface,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Read: ${if (grant.canRead) "GRANTED" else "NO"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (grant.canRead) ObsidianTokens.Primary else ObsidianTokens.Error
                            )
                            Text(
                                "Write: ${if (grant.canWrite) "GRANTED" else "NO"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (grant.canWrite) ObsidianTokens.Primary else ObsidianTokens.OnSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun QrShareSheetDialog(
    payload: String,
    onCopy: () -> Unit,
    onDismiss: () -> Unit
) {
    val qrBitmap = remember(payload) { QrMatrixEncoder.encode(payload) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianTokens.SurfaceContainerHigh,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Scan to connect", color = ObsidianTokens.OnSurface)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = ObsidianTokens.OnSurface)
                }
            }
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                qrBitmap?.let { bmp ->
                    Surface(
                        color = ObsidianTokens.OnSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.padding(4.dp)
                    ) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "QR code for $payload",
                            modifier = Modifier
                                .size(196.dp)
                                .padding(10.dp)
                        )
                    }
                }
                Surface(
                    color = ObsidianTokens.SurfaceContainerLowest,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, ObsidianTokens.OutlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = payload,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = ObsidianTokens.Secondary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCopy) {
                Text("Copy URL", color = ObsidianTokens.Primary)
            }
        }
    )
}

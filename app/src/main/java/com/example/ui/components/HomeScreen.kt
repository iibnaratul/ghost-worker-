package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.Formatters
import com.example.data.local.database.ActivityLogEntity
import com.example.data.local.database.AuthorizedFolderEntity
import com.example.data.local.preferences.GhostUserPrefs
import com.example.domain.model.AgentPipelineStage
import com.example.domain.model.DailyBrief
import com.example.domain.model.DeviceHardwareSnapshot
import com.example.domain.model.ModelRuntimeState
import com.example.domain.model.ModelRuntimeStatus
import com.example.ui.GhostTab
import com.example.ui.theme.DotMatrixBackgroundBand
import com.example.ui.theme.DotMatrixDivider
import com.example.ui.theme.GhostPanel
import com.example.ui.theme.GlyphDim
import com.example.ui.theme.GlyphGrey
import com.example.ui.theme.GlyphWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MetricReadout
import com.example.ui.theme.PipelineStrip
import com.example.ui.theme.SectionHeader
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberDim
import com.example.ui.theme.SignalBadge
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalGreenDim
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SignalRedDim
import com.example.ui.theme.StatusGlyph
import com.example.ui.theme.SurfacePanel

@Composable
fun HomeScreen(
    pipelineStage: AgentPipelineStage,
    isScanning: Boolean,
    activeScanMessage: String?,
    allFilesAccessGranted: Boolean,
    modelState: ModelRuntimeState,
    userPrefs: GhostUserPrefs,
    folders: List<AuthorizedFolderEntity>,
    fileCount: Int,
    extractedCount: Int,
    pendingCount: Int,
    executedCount: Int,
    duplicateCount: Int,
    indexedBytes: Long,
    hardware: DeviceHardwareSnapshot,
    recentLogs: List<ActivityLogEntity>,
    onScanAll: () -> Unit,
    onPickFolder: () -> Unit,
    onNavigate: (GhostTab) -> Unit,
    onQuickCommand: (String) -> Unit,
    dailyBrief: DailyBrief? = null,
    onOpenSkills: () -> Unit = {},
    onOpenTerminal: () -> Unit = {},
    onOpenSelfReport: () -> Unit = {},
    onOpenHealth: () -> Unit = {},
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Hero Agent Status Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, HairlineBorder, RoundedCornerShape(2.dp))
            ) {
                DotMatrixBackgroundBand(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(128.dp),
                    accentColor = if (isScanning || pipelineStage != AgentPipelineStage.IDLE) SignalCyan else SignalRed,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusGlyph(
                                color = when {
                                    isScanning -> SignalCyan
                                    pendingCount > 0 -> SignalAmber
                                    else -> SignalGreen
                                },
                                pulsing = isScanning || pipelineStage != AgentPipelineStage.IDLE,
                                size = 8.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isScanning) "AGENT // ACTIVE" else "AGENT // STANDBY",
                                style = MaterialTheme.typography.labelLarge,
                                color = GlyphWhite,
                            )
                        }
                        SignalBadge(
                            text = "OFFLINE",
                            color = SignalGreen,
                            backgroundColor = SignalGreenDim,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Column {
                            Text(
                                text = "GHOST//WORKER",
                                style = MaterialTheme.typography.displaySmall,
                                color = GlyphWhite,
                            )
                            Text(
                                text = activeScanMessage ?: "MODE: LOCAL-FIRST · ${hardware.cpuAbi.uppercase()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = GlyphGrey,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "v1.0.0",
                            style = MaterialTheme.typography.labelSmall,
                            color = GlyphDim,
                        )
                    }

                    PipelineStrip(activeStage = pipelineStage.index)
                }
            }
            if (isScanning) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = SignalCyan,
                    trackColor = SurfacePanel,
                )
            }
        }

        // Honest Daily Brief (real battery, storage, pending approvals, reminders)
        dailyBrief?.let { brief ->
            item {
                GhostPanel(borderColor = HairlineBorder, padding = 12.dp) {
                    SectionHeader(title = "DAILY BRIEF", meta = "VERIFIED · ${if (brief.batteryPercent >= 0) "${brief.batteryPercent}%" else "—"}")
                    Spacer(Modifier.height(4.dp))
                    Text(brief.greeting, style = MaterialTheme.typography.labelLarge, color = GlyphWhite)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Battery ${brief.batteryPercent}%${if (brief.isCharging) "⚡" else ""} · ${Formatters.bytes(brief.freeStorageBytes)} free · ${brief.pendingApprovals} pending · ${brief.remindersToday.size} reminder(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalCyan,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(brief.observation, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                }
            }
        }

        // Jarvis Modules Quick Hub
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickActionTile(
                    icon = Icons.Outlined.AutoAwesome,
                    label = "SKILLS",
                    onClick = onOpenSkills,
                    modifier = Modifier.weight(1f).testTag("home_open_skills"),
                )
                QuickActionTile(
                    icon = Icons.Outlined.Bolt,
                    label = "TERMINAL",
                    onClick = onOpenTerminal,
                    modifier = Modifier.weight(1f).testTag("home_open_terminal"),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickActionTile(
                    icon = Icons.Outlined.Description,
                    label = "SELF-REPORT",
                    onClick = onOpenSelfReport,
                    modifier = Modifier.weight(1f).testTag("home_open_self_report"),
                )
                QuickActionTile(
                    icon = Icons.Outlined.Refresh,
                    label = "HEALTH",
                    onClick = onOpenHealth,
                    modifier = Modifier.weight(1f).testTag("home_open_health"),
                )
            }
        }

        // Pending Approval Alert Strip
        if (pendingCount > 0) {
            item {
                GhostPanel(
                    borderColor = SignalAmber,
                    backgroundColor = SignalAmberDim,
                    onClick = { onNavigate(GhostTab.ACTIVITY) },
                    modifier = Modifier.testTag("home_pending_alert"),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$pendingCount OPERATION(S) AWAITING APPROVAL",
                                style = MaterialTheme.typography.labelLarge,
                                color = SignalAmber,
                            )
                            Text(
                                text = "Guardian held Level 3/4 mutations until you confirm.",
                                style = MaterialTheme.typography.bodySmall,
                                color = GlyphWhite,
                            )
                        }
                        Text("REVIEW →", style = MaterialTheme.typography.labelLarge, color = SignalAmber)
                    }
                }
            }
        }

        // Model & Watcher Status Pair
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val modelColor = when (modelState.status) {
                    ModelRuntimeStatus.READY_LOADED -> SignalGreen
                    ModelRuntimeStatus.READY_UNLOADED -> SignalCyan
                    ModelRuntimeStatus.MISSING_NATIVE_LIB -> SignalAmber
                    else -> SignalRed
                }
                GhostPanel(
                    modifier = Modifier.weight(1f),
                    padding = 12.dp,
                    onClick = { onNavigate(GhostTab.BRAIN) },
                ) {
                    Text("LOCAL AI ENGINE", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = modelState.status.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = modelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = modelState.modelDisplayName ?: "Qwen3-1.7B GGUF",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                GhostPanel(
                    modifier = Modifier.weight(1f),
                    padding = 12.dp,
                    onClick = { onNavigate(GhostTab.SETTINGS) },
                ) {
                    Text("GHOST//WATCHER", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (userPrefs.watcherEnabled) "WORKMANAGER ON" else "MANUAL ONLY",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (userPrefs.watcherEnabled) SignalGreen else GlyphGrey,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${folders.size} tree(s) · ${userPrefs.scanIntervalMinutes}m",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphDim,
                    )
                }
            }
        }

        // Core Telemetry Grid
        item {
            SectionHeader(title = "LOCAL INDEX", meta = "${Formatters.bytes(indexedBytes)} TRACKED")
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val lastScanTs = folders.mapNotNull { it.lastScanAt }.maxOrNull()
                MetricReadout(
                    label = "FILES INDEXED",
                    value = fileCount.toString().padStart(2, '0'),
                    subtext = "${folders.size} root(s) · ${if (allFilesAccessGranted) "ALL FILES" else "SAF ONLY"} · ${lastScanTs?.let { Formatters.shortTime(it) } ?: "never"}",
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(GhostTab.FILES) },
                )
                MetricReadout(
                    label = "DOCUMENTS",
                    value = extractedCount.toString().padStart(2, '0'),
                    subtext = "extracted locally",
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(GhostTab.MEMORY) },
                )
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricReadout(
                    label = "PENDING OPS",
                    value = pendingCount.toString().padStart(2, '0'),
                    valueColor = if (pendingCount > 0) SignalAmber else GlyphWhite,
                    subtext = "approval queue",
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(GhostTab.ACTIVITY) },
                )
                MetricReadout(
                    label = "COMPLETED",
                    value = executedCount.toString().padStart(2, '0'),
                    valueColor = if (executedCount > 0) SignalGreen else GlyphWhite,
                    subtext = if (duplicateCount > 0) "receipts in LOG · $duplicateCount dup cluster(s)" else "receipts in LOG (0 dups)",
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(GhostTab.ACTIVITY) },
                )
            }
        }

        // Real Hardware Telemetry (Nothing Phone 3a / Device RAM + Storage via real Android APIs)
        item {
            GhostPanel(padding = 12.dp) {
                SectionHeader(title = "DEVICE MEMORY & STORAGE", meta = "${hardware.coreCount} CORES")
                Spacer(Modifier.height(10.dp))
                val usedRam = (hardware.totalRamBytes - hardware.availableRamBytes).coerceAtLeast(0L)
                val ramFrac = if (hardware.totalRamBytes > 0L) usedRam.toFloat() / hardware.totalRamBytes else 0f
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("RAM (ActivityManager)", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                    Text(
                        "${Formatters.bytes(usedRam)} / ${Formatters.bytes(hardware.totalRamBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hardware.lowMemory) SignalRed else GlyphWhite,
                    )
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { ramFrac.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = if (hardware.lowMemory) SignalRed else GlyphWhite,
                    trackColor = HairlineBorder,
                )
                Spacer(Modifier.height(10.dp))
                val usedStore = (hardware.totalStorageBytes - hardware.freeStorageBytes).coerceAtLeast(0L)
                val storeFrac = if (hardware.totalStorageBytes > 0L) usedStore.toFloat() / hardware.totalStorageBytes else 0f
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("INTERNAL /data (StatFs)", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                    Text(
                        "${Formatters.bytes(hardware.freeStorageBytes)} free / ${Formatters.bytes(hardware.totalStorageBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphWhite,
                    )
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { storeFrac.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = GlyphGrey,
                    trackColor = HairlineBorder,
                )
            }
        }

        // Quick Actions
        item {
            SectionHeader(title = "QUICK ACTIONS", accentDotColor = SignalRed)
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickActionTile(
                        icon = if (folders.isEmpty()) Icons.Outlined.FolderOpen else Icons.Outlined.Refresh,
                        label = if (folders.isEmpty()) "GRANT FOLDER" else "SCAN FOLDERS",
                        onClick = { if (folders.isEmpty()) onPickFolder() else onScanAll() },
                        modifier = Modifier.weight(1f).testTag("home_quick_scan"),
                    )
                    QuickActionTile(
                        icon = Icons.Outlined.CleaningServices,
                        label = "ORGANIZE FILES",
                        onClick = {
                            onQuickCommand("Organize my Downloads folder.")
                            onNavigate(GhostTab.BRAIN)
                        },
                        modifier = Modifier.weight(1f).testTag("home_quick_organize"),
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickActionTile(
                        icon = Icons.Outlined.Description,
                        label = "SUMMARIZE PDFS",
                        onClick = {
                            onQuickCommand("Summarize every PDF in my Documents folder.")
                            onNavigate(GhostTab.BRAIN)
                        },
                        modifier = Modifier.weight(1f).testTag("home_quick_docs"),
                    )
                    QuickActionTile(
                        icon = Icons.Outlined.Bolt,
                        label = "WORKFLOWS",
                        onClick = { onNavigate(GhostTab.WORKFLOWS) },
                        modifier = Modifier.weight(1f).testTag("home_quick_workflows"),
                    )
                }
                QuickActionTile(
                    icon = Icons.Outlined.AutoAwesome,
                    label = "OPEN GHOST//BRAIN COMMAND TERMINAL",
                    onClick = { onNavigate(GhostTab.BRAIN) },
                    modifier = Modifier.fillMaxWidth().testTag("home_quick_brain"),
                    highlighted = true,
                )
            }
        }

        // Recent Activity Trace
        item {
            DotMatrixDivider()
            Spacer(Modifier.height(6.dp))
            SectionHeader(title = "RECENT TRACE", meta = "${recentLogs.size} EVENTS")
        }

        if (recentLogs.isEmpty()) {
            item {
                GhostPanel {
                    Text(
                        text = "No agent events recorded yet. Grant a folder via SAF to start local perception.",
                        style = MaterialTheme.typography.bodySmall,
                        color = GlyphGrey,
                    )
                }
            }
        } else {
            items(recentLogs.take(6), key = { it.id }) { log ->
                GhostPanel(padding = 10.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val badgeColor = when (log.severity) {
                                "ERROR" -> SignalRed
                                "WARN" -> SignalAmber
                                "SECURITY" -> SignalCyan
                                "SUCCESS" -> SignalGreen
                                else -> GlyphGrey
                            }
                            SignalBadge(
                                text = log.permissionLevel,
                                color = badgeColor,
                                backgroundColor = if (log.severity == "ERROR") SignalRedDim else SurfacePanel,
                            )
                            Text(log.actor, style = MaterialTheme.typography.labelMedium, color = GlyphWhite)
                        }
                        Text(Formatters.shortTime(log.timestamp), style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = log.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = GlyphGrey,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    Row(
        modifier = modifier
            .height(52.dp)
            .background(if (highlighted) GlyphWhite else SurfacePanel, RoundedCornerShape(2.dp))
            .border(1.dp, if (highlighted) GlyphWhite else HairlineBorder, RoundedCornerShape(2.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (highlighted) com.example.ui.theme.OledBlack else GlyphWhite,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (highlighted) com.example.ui.theme.OledBlack else GlyphWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

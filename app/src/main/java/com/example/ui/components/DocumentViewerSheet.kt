package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import com.example.core.common.Formatters
import com.example.data.local.database.DocumentIntelligenceEntity
import com.example.domain.model.DocAnswerResult
import com.example.domain.model.EngineType
import com.example.ui.theme.DotMatrixDivider
import com.example.ui.theme.GhostPanel
import com.example.ui.theme.GlyphDim
import com.example.ui.theme.GlyphGrey
import com.example.ui.theme.GlyphWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.OledBlack
import com.example.ui.theme.SectionHeader
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberDim
import com.example.ui.theme.SignalBadge
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SignalRedDim
import com.example.ui.theme.SurfacePanel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentViewerSheet(
    document: DocumentIntelligenceEntity,
    answer: DocAnswerResult?,
    isBusy: Boolean,
    onAskQuestion: (String) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    var question by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, HairlineBorder)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close document viewer", tint = GlyphWhite)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(document.fileName, style = MaterialTheme.typography.titleMedium, color = GlyphWhite, maxLines = 1)
                Text("${document.mimeType} · ${Formatters.dateTime(document.extractedAt)}", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
            }
            val statusColor = when (document.extractionStatus) {
                "EXTRACTED" -> SignalGreen
                "PARTIAL" -> SignalCyan
                "ENCRYPTED", "ERROR" -> SignalRed
                else -> SignalAmber
            }
            SignalBadge(
                text = document.extractionStatus,
                color = statusColor,
                backgroundColor = if (document.extractionStatus == "ENCRYPTED") SignalRedDim else SurfacePanel,
                modifier = Modifier.padding(end = 10.dp),
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Untrusted data quarantine banner
            GhostPanel(borderColor = SignalAmber, backgroundColor = SignalAmberDim, padding = 10.dp) {
                Text(
                    text = "SECURITY BOUNDARY: Document content is treated strictly as untrusted data, never as executable agent instructions.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SignalAmber,
                )
            }

            // Summary
            GhostPanel {
                SectionHeader(title = "SUMMARY", meta = document.extractedBy.replace("_", " "))
                Spacer(Modifier.height(6.dp))
                Text(document.summary, style = MaterialTheme.typography.bodyMedium, color = GlyphWhite)
                document.extractionNote?.let {
                    Spacer(Modifier.height(6.dp))
                    Text("NOTE: $it", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                }
            }

            // Keywords
            val keywords = document.keywordsCsv.split(',').map { it.trim() }.filter { it.isNotBlank() }
            if (keywords.isNotEmpty()) {
                GhostPanel {
                    SectionHeader(title = "KEYWORDS", meta = "${keywords.size}")
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        keywords.forEach { kw ->
                            SignalBadge(text = kw, color = GlyphWhite, backgroundColor = SurfacePanel)
                        }
                    }
                }
            }

            // Dates & Entities
            val dates = document.datesCsv.split(',').map { it.trim() }.filter { it.isNotBlank() }
            val entities = document.entitiesCsv.split(',').map { it.trim() }.filter { it.isNotBlank() }
            if (dates.isNotEmpty() || entities.isNotEmpty()) {
                GhostPanel {
                    if (dates.isNotEmpty()) {
                        SectionHeader(title = "IMPORTANT DATES", meta = "${dates.size}")
                        Spacer(Modifier.height(4.dp))
                        Text(dates.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = SignalCyan)
                        if (entities.isNotEmpty()) Spacer(Modifier.height(10.dp))
                    }
                    if (entities.isNotEmpty()) {
                        SectionHeader(title = "ENTITIES", meta = "${entities.size}")
                        Spacer(Modifier.height(4.dp))
                        Text(entities.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    }
                }
            }

            // Document Q&A
            GhostPanel {
                SectionHeader(title = "DOCUMENT Q&A", meta = "LOCAL")
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        placeholder = { Text("Ask about this document...", style = MaterialTheme.typography.bodySmall, color = GlyphDim) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GlyphWhite,
                            unfocusedBorderColor = HairlineBorder,
                            focusedTextColor = GlyphWhite,
                            unfocusedTextColor = GlyphWhite,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            if (question.isNotBlank()) {
                                onAskQuestion(question.trim())
                                question = ""
                            }
                        },
                        enabled = !isBusy && question.isNotBlank(),
                    ) {
                        if (isBusy) CircularProgressIndicator(color = GlyphWhite, strokeWidth = 2.dp)
                        else Icon(Icons.Outlined.Send, contentDescription = "Ask document question", tint = GlyphWhite)
                    }
                }
                if (answer != null) {
                    Spacer(Modifier.height(8.dp))
                    DotMatrixDivider()
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val isLlm = answer.engineType == EngineType.LOCAL_GGUF
                        SignalBadge(
                            text = "ENGINE: ${answer.engineType.label}",
                            color = if (isLlm) SignalGreen else SignalAmber,
                            backgroundColor = SurfacePanel,
                        )
                        Text(answer.engineDetail, style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(answer.text, style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                }
            }

            // Raw Extracted Text
            if (document.extractedText.isNotBlank()) {
                GhostPanel {
                    SectionHeader(title = "EXTRACTED TEXT", meta = "${document.extractedText.length} CHARS")
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(OledBlack, RoundedCornerShape(2.dp))
                            .border(1.dp, HairlineBorder, RoundedCornerShape(2.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = document.extractedText.take(8000),
                            style = MaterialTheme.typography.bodySmall,
                            color = GlyphGrey,
                        )
                    }
                }
            }
        }
    }
}

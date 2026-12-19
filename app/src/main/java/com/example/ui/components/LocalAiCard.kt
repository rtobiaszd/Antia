package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ModelDownloadState
import com.example.model.RemoteRules
import com.example.services.FeedbackStats
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.ShieldEmeraldBright
import com.example.ui.theme.ShieldEmeraldContainer
import java.util.Locale

@Composable
fun LocalAiOnnxCard(
    localAiEnabled: Boolean,
    modelUrl: String,
    modelState: ModelDownloadState,
    feedbackStats: FeedbackStats,
    onToggleLocalAi: (Boolean) -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: () -> Unit,
    onSaveModelUrl: (String) -> Unit,
    onResetFeedbackLearning: () -> Unit,
) {
    var showUrlDialog by remember { mutableStateOf(false) }

    if (showUrlDialog) {
        UrlConfigDialog(
            title = "URL do Modelo ONNX",
            description = "Informe um link HTTPS para um classificador visual quantizado (.onnx) AI vs Real (entrada 224x224 RGB).",
            currentUrl = modelUrl,
            onDismiss = { showUrlDialog = false },
            onSave = {
                onSaveModelUrl(it)
                showUrlDialog = false
            },
        )
    }

    val isReady = modelState is ModelDownloadState.Ready
    val isDownloading = modelState is ModelDownloadState.Downloading
    val badgeText = when (modelState) {
        ModelDownloadState.NotDownloaded -> "NÃO BAIXADO"
        is ModelDownloadState.Downloading -> "${modelState.progressPercent}%"
        is ModelDownloadState.Ready -> when {
            modelState.isEmbedded && modelState.isSessionLoaded -> "EMBUTIDO • ATIVO"
            modelState.isEmbedded -> "EMBUTIDO • PRONTO"
            modelState.isSessionLoaded -> "ATIVO ON-DEVICE"
            else -> "PRONTO"
        }
        is ModelDownloadState.Error -> "ERRO"
    }
    val badgeColor = when (modelState) {
        is ModelDownloadState.Ready -> ShieldEmeraldBright
        is ModelDownloadState.Downloading -> MaterialTheme.colorScheme.secondary
        is ModelDownloadState.Error -> MaterialTheme.colorScheme.error
        ModelDownloadState.NotDownloaded -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (localAiEnabled && isReady) {
                ShieldEmerald.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.outline
            },
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (localAiEnabled && isReady) {
                                    ShieldEmeraldContainer
                                } else {
                                    MaterialTheme.colorScheme.secondaryContainer
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = null,
                            tint = if (localAiEnabled && isReady) {
                                ShieldEmeraldBright
                            } else {
                                MaterialTheme.colorScheme.secondary
                            },
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "IA Local Integrada (Offline)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Já vem no APK • sem download",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Switch(
                    checked = localAiEnabled,
                    onCheckedChange = onToggleLocalAi,
                    enabled = isReady || localAiEnabled,
                    modifier = Modifier.testTag("switch_local_ai_onnx"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = ShieldEmerald,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = badgeColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f)),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showUrlDialog = true },
                        modifier = Modifier.testTag("edit_onnx_url_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Configurar URL do modelo ONNX",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (isReady && modelState is ModelDownloadState.Ready && !modelState.isEmbedded) {
                        IconButton(
                            onClick = onDeleteModel,
                            modifier = Modifier.testTag("delete_onnx_model_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Restaurar modelo ONNX embutido",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = isDownloading) {
                if (modelState is ModelDownloadState.Downloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LinearProgressIndicator(
                            progress = { (modelState.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = MaterialTheme.colorScheme.secondary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val mbRead = formatMb(modelState.bytesDownloaded)
                            val totalLabel = if (modelState.totalBytes > 0) {
                                " / ${formatMb(modelState.totalBytes)}"
                            } else {
                                ""
                            }
                            Text(
                                text = "Baixando modelo: $mbRead$totalLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                onClick = onCancelDownload,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Cancelar", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            when (modelState) {
                ModelDownloadState.NotDownloaded -> {
                    Button(
                        onClick = onDeleteModel,
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ShieldEmerald,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("download_onnx_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Ativar IA embutida no APK",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                is ModelDownloadState.Error -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            text = modelState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    Button(
                        onClick = onDeleteModel,
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("retry_onnx_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Restaurar IA embutida",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                is ModelDownloadState.Ready -> {
                    Text(
                        text = if (modelState.isEmbedded) {
                            "Modelo ViT ONNX (${formatMb(modelState.sizeBytes)}) já está embutido no app — funciona offline sem download. Analisa vídeos e imagens visíveis (>350ms, limiar 72%)."
                        } else {
                            "Modelo local pronto (${formatMb(modelState.sizeBytes)}). Imagens e vídeos visíveis por >350ms são analisados em fila (limiar 72%)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is ModelDownloadState.Downloading -> Unit
            }

            // Aprendizado contínuo com feedback do usuário
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Aprendizado local: ${feedbackStats.aiExamples} IA • ${feedbackStats.realExamples} reais",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (feedbackStats.totalExamples == 0) {
                                "Use o botão \"Marcar IA\" dentro das redes para ensinar o detector"
                            } else {
                                "${feedbackStats.fingerprintCount} assinaturas visuais salvas no aparelho"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (feedbackStats.totalExamples > 0) {
                        TextButton(
                            onClick = onResetFeedbackLearning,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("reset_feedback_learning_button"),
                        ) {
                            Text("Limpar", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RemoteRulesSyncCard(
    rules: RemoteRules,
    rulesUrl: String,
    isSyncing: Boolean,
    feedback: String?,
    onRefreshRules: () -> Unit,
    onSaveRulesUrl: (String) -> Unit,
) {
    var showUrlDialog by remember { mutableStateOf(false) }

    if (showUrlDialog) {
        UrlConfigDialog(
            title = "URL de rules.json",
            description = "Informe um link HTTPS público (GitHub Raw / Gist / Pages) contendo aiLabels, blockedProfiles, aiHashtags e selectors.",
            currentUrl = rulesUrl,
            onDismiss = { showUrlDialog = false },
            onSave = {
                onSaveRulesUrl(it)
                showUrlDialog = false
            },
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = if (isSyncing) Icons.Rounded.CloudSync else Icons.Rounded.CloudDone,
                        contentDescription = null,
                        tint = ShieldEmeraldBright,
                        modifier = Modifier.size(18.dp),
                    )
                    Column {
                        Text(
                            text = "Regras Dinâmicas (${rules.source.labelPt})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${rules.aiLabels.size} etiquetas • ${rules.aiHashtags.size} hashtags • ${rules.blockedProfiles.size} perfis",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showUrlDialog = true },
                        modifier = Modifier.testTag("edit_rules_url_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Configurar URL de rules.json",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onRefreshRules,
                        enabled = !isSyncing,
                        modifier = Modifier.testTag("refresh_rules_button"),
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = ShieldEmeraldBright,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Atualizar regras remotas",
                                tint = ShieldEmeraldBright,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            if (!feedback.isNullOrBlank()) {
                Text(
                    text = feedback,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun UrlConfigDialog(
    title: String,
    description: String,
    currentUrl: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draft by remember(currentUrl) { mutableStateOf(currentUrl) }
    val valid = draft.trim().startsWith("https://")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Text(text = title, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = false,
                    maxLines = 3,
                    isError = !valid,
                    supportingText = if (!valid) {
                        { Text("Use uma URL iniciando com https://") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(draft) },
                enabled = valid,
            ) {
                Text("Salvar", color = ShieldEmeraldBright)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

private fun formatMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

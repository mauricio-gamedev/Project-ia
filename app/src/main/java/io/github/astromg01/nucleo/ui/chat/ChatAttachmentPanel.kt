package io.github.astromg01.nucleo.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.astromg01.nucleo.domain.chat.PendingChatAttachment

@Composable
internal fun ChatAttachmentPanel(
    attachments: List<PendingChatAttachment>,
    importing: Boolean,
    inspection: String,
    onInspect: () -> Unit,
    onRemove: (PendingChatAttachment) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (attachments.isEmpty()) return
    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.AttachFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text("Ferramentas de arquivos", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Área privada · inspeção sem executar código",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onClear, enabled = !importing) { Text("Limpar") }
            }
            attachments.forEach { attachment ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val icon = when (attachment.kind) {
                        "IMAGE" -> Icons.Outlined.Image
                        "PDF" -> Icons.Outlined.PictureAsPdf
                        "ARCHIVE" -> Icons.Outlined.FolderZip
                        else -> Icons.Outlined.AttachFile
                    }
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(attachment.displayName, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        Text(
                            attachment.kind + " · " + readableSize(attachment.sizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onRemove(attachment) }, enabled = !importing) {
                        Icon(Icons.Outlined.Close, contentDescription = "Remover " + attachment.displayName)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onInspect, enabled = !importing) {
                    Text(if (importing) "Importando…" else "Inspecionar arquivos")
                }
                Text(
                    "Os arquivos só são enviados ao provedor quando você envia a mensagem.",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (inspection.isNotBlank()) {
                Text(
                    inspection,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 12,
                )
            }
        }
    }
}

private fun readableSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format("%.0f KB", bytes / 1024.0)
    else -> bytes.toString() + " B"
}

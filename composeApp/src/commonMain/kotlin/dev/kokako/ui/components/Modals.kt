package dev.kokako.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.theme.KokakoTheme

@Composable
fun QrConnectDialog(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    Dialog(onDismissRequest = { actions.setShowQrModal(false) }) {
        Column(
            modifier =
                Modifier
                    .width(480.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(14.dp))
                    .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Mobile Proxy & Root CA Setup", color = c.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                CompactIconButton(Icons.Rounded.Close, "Close") { actions.setShowQrModal(false) }
            }
            Spacer(Modifier.height(14.dp))

            QrCodeCard(qr = state.qrCode, sizeDp = 176.dp)
            Spacer(Modifier.height(14.dp))

            Text(
                text = "Configure device HTTP Proxy to ${state.status.ip}:${state.status.proxyPort}",
                color = c.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Scan QR or visit http://mitm.it or http://kokako.ca on the device browser to install the Root CA.",
                color = c.textSecondary,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(12.dp))

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.codeBackground)
                        .border(1.dp, c.border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
            ) {
                Text("SHA-256 Fingerprint", color = c.textMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(state.caFingerprint, color = c.accentCyan, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }

            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactActionButton("Export PEM (.crt)", Icons.Rounded.Download) {
                    actions.exportCaCert(der = false)
                }
                CompactActionButton("Export DER (.der)", Icons.Rounded.Download) {
                    actions.exportCaCert(der = true)
                }
                CompactActionButton("Copy URL", Icons.Rounded.ContentCopy) {
                    actions.copyToClipboard(state.qrCode.targetUrl, "Copied CA portal URL")
                }
            }
        }
    }
}

@Composable
fun ExcludeHostQuickDialog(
    initialHost: String,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    var pattern by remember(initialHost) { mutableStateOf(initialHost) }
    var note by remember { mutableStateOf("Added from Inspector") }

    Dialog(onDismissRequest = { actions.openExcludeHostPrompt(null) }) {
        Column(
            modifier =
                Modifier
                    .width(420.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(14.dp))
                    .padding(20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Block, contentDescription = null, tint = c.warning)
                    Text("Exclude Host from MITM", color = c.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                CompactIconButton(Icons.Rounded.Close, "Cancel") { actions.openExcludeHostPrompt(null) }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Excluded hosts use direct raw TCP passthrough without TLS interception, mocking, or recording. Supports exact host, *.domain.com, host:port, or regex:...",
                color = c.textSecondary,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = pattern,
                onValueChange = { pattern = it },
                label = { Text("Host Pattern") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Note (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                CompactActionButton("Cancel") { actions.openExcludeHostPrompt(null) }
                Spacer(Modifier.width(8.dp))
                CompactActionButton("Exclude Host", Icons.Rounded.Block, active = true) {
                    if (pattern.isNotBlank()) actions.confirmQuickExcludeHost(pattern.trim(), note.trim())
                }
            }
        }
    }
}

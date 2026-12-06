package com.gpudm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpudm.gpu.GpuReport

@Composable
fun DashboardScreen(vm: DashboardViewModel) {
    val report by vm.report.collectAsState()
    val loading by vm.loading.collectAsState()
    val clipboard = LocalClipboardManager.current

    Scaffold { pad ->
        Column(Modifier.padding(pad).padding(16.dp)) {
            Text("GPU Driver Manager", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Fase 1: deteksi root & informasi GPU (hanya baca)",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.refresh() }, enabled = !loading) {
                    Text(if (loading) "Memuat..." else "Segarkan")
                }
                OutlinedButton(
                    onClick = { report?.let { clipboard.setText(AnnotatedString(it.toText())) } },
                    enabled = report != null
                ) { Text("Salin laporan") }
            }
            Spacer(Modifier.height(12.dp))
            report?.let { ReportList(it) }
        }
    }
}

@Composable
private fun ReportList(r: GpuReport) {
    val cards = buildList {
        add("Root" to "${r.root.provider.label}\nizin: ${r.root.granted}\nversi: ${r.root.version}\n${r.root.detail}")
        add(
            "GL/EGL runtime" to (r.gl?.let {
                "renderer: ${it.renderer}\nvendor: ${it.vendor}\nversion: ${it.version}\n" +
                    "EGL: ${it.eglVendor} ${it.eglVersion}"
            } ?: "gagal membuat konteks EGL")
        )
        add("API dideklarasikan" to "GLES: ${r.glEsDeclared}\nVulkan HW: ${r.vulkanHw}")
        r.sections.forEach { (k, v) -> add(k to v.ifBlank { "(kosong)" }) }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(cards) { (title, body) ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(body, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }
        }
    }
}

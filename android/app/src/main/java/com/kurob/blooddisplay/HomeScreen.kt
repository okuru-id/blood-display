package com.kurob.blooddisplay

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Halaman utama Material 3: keadaan sambungan, Wi-Fi, panel, versi, dan catatan.
 * Pasangan `HomeView` + `WifiSection` + `PairingView` di iOS.
 *
 * Keadaan dibaca langsung dari [StreamModel] lewat snapshot state Compose yang diperbarui
 * dari utas utama; tidak ada ViewModel terpisah karena modelnya sudah memegang keadaannya.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(model: StreamModel) {
    val context = LocalContext.current
    val state = model.state
    var askingRemove by remember { mutableStateOf<PairedLaptops.Laptop?>(null) }
    var showsNumbers by remember { mutableStateOf(model.showsNumbers) }
    var wifiOn by remember { mutableStateOf(model.wifiOn) }
    var pairingOpen by remember { mutableStateOf(model.pairingCode != null) }

    LaunchedEffect(model.pairingCode) {
        pairingOpen = model.pairingCode != null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Laptop
            SectionTitle(stringResource(R.string.section_laptop))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    ConnectionStatus(state, model)
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.show_numbers),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = showsNumbers,
                            onCheckedChange = {
                                showsNumbers = it
                                model.applyShowsNumbers(it)
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.stop_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Wi-Fi
            SectionTitle(stringResource(R.string.section_wifi))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.wifi_connection)) },
                        leadingContent = {
                            CircleIcon(
                                Icons.Filled.Wifi,
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = wifiOn,
                                onCheckedChange = { checked ->
                                    wifiOn = checked
                                    if (checked) {
                                        (context as? MainActivity)?.requestWifiPermissionIfNeeded()
                                    }
                                    model.applyWifiOn(checked)
                                },
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    )
                    model.wifiTrouble?.let { trouble ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    trouble,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            },
                            leadingContent = {
                                Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        )
                    }
                    if (wifiOn) {
                        for (laptop in model.laptops) {
                            ListItem(
                                headlineContent = { Text(laptop.name) },
                                leadingContent = {
                                    CircleIcon(
                                        Icons.Filled.Laptop,
                                        MaterialTheme.colorScheme.secondaryContainer,
                                        MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                },
                                trailingContent = {
                                    IconButton(onClick = { askingRemove = laptop }) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = stringResource(R.string.remove),
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                },
                                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            )
                        }
                        Button(
                            onClick = { model.openPairing() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(stringResource(R.string.pair_a_laptop))
                        }
                    }
                }
            }
            Text(
                stringResource(if (model.wifiOn) R.string.wifi_footer_on else R.string.wifi_footer_off),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            // Panel
            SectionTitle(stringResource(R.string.section_panel))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column {
                    val metrics = context.resources.displayMetrics
                    InfoRow(
                        stringResource(R.string.window_size),
                        stringResource(R.string.pixels, "${metrics.widthPixels} x ${metrics.heightPixels}"),
                    )
                    InfoRow(stringResource(R.string.scale), "%.1f".format(metrics.density))
                    InfoRow(
                        stringResource(R.string.maximum_refresh_rate),
                        stringResource(
                            R.string.hz,
                            try {
                                val mode = (context as? MainActivity)?.display?.supportedModes?.maxByOrNull { it.refreshRate }
                                (mode?.refreshRate?.toInt() ?: 60).toString()
                            } catch (_: Exception) {
                                "60"
                            },
                        ),
                    )
                    InfoRow(
                        stringResource(R.string.measured_refresh_rate),
                        "%.1f Hz".format(model.measuredRate),
                        dividerAfter = false,
                    )
                }
            }

            // App
            SectionTitle(stringResource(R.string.section_app))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column {
                    val version = remember {
                        try {
                            val info = context.packageManager.getPackageInfo(context.packageName, 0)
                            "${info.versionName} (${info.longVersionCode})"
                        } catch (_: Exception) {
                            "?"
                        }
                    }
                    InfoRow(stringResource(R.string.version), version)
                    InfoRow(stringResource(R.string.android), android.os.Build.VERSION.RELEASE ?: "?", dividerAfter = false)
                }
            }

            // Log
            SectionTitle(stringResource(R.string.section_log))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    val lines = model.log.lines
                    if (lines.isEmpty()) {
                        Text(
                            stringResource(R.string.log_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        // Area catatan digulir sendiri supaya kartu tidak terlalu panjang;
                        // halaman utamanya tetap bisa digulir biasa di sekitarnya.
                        val logScroll = rememberScrollState()
                        LaunchedEffect(lines.size) {
                            logScroll.scrollTo(Int.MAX_VALUE)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(logScroll),
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = lines.joinToString("\n"),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, model.log.text)
                            }
                            context.startActivity(
                                Intent.createChooser(intent, context.getString(R.string.share_log)),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = lines.isNotEmpty(),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null)
                        Text(stringResource(R.string.share_log), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }

            // Test
            SectionTitle(stringResource(R.string.section_test))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    var askingCrash by remember { mutableStateOf(false) }
                    Button(
                        onClick = { askingCrash = true },
                        modifier = Modifier.fillMaxWidth(),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null)
                        Text(
                            stringResource(R.string.make_test_crash),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.test_crash_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (askingCrash) {
                        AlertDialog(
                            onDismissRequest = { askingCrash = false },
                            title = { Text(stringResource(R.string.test_crash_title)) },
                            confirmButton = {
                                TextButton(onClick = { throw RuntimeException("Crash uji dari tombol") }) {
                                    Text(stringResource(R.string.crash), color = MaterialTheme.colorScheme.error)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { askingCrash = false }) {
                                    Text(stringResource(R.string.cancel))
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    askingRemove?.let { laptop ->
        AlertDialog(
            onDismissRequest = { askingRemove = null },
            title = { Text(stringResource(R.string.remove_confirm, laptop.name)) },
            text = { Text(stringResource(R.string.remove_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        model.forget(laptop)
                        askingRemove = null
                    },
                ) {
                    Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { askingRemove = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (pairingOpen) {
        PairingDialogCompose(model) { pairingOpen = false }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}

/** Ikon dalam lingkaran berwarna, seperti baris-baris di Pengaturan Samsung. */
@Composable
private fun CircleIcon(
    icon: ImageVector,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.White,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(container, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = content)
    }
}

@Composable
private fun ConnectionStatus(state: StreamModel.State, model: StreamModel) {
    val (icon, text, tint) = when (state) {
        StreamModel.State.Starting -> Triple(
            Icons.Filled.HourglassEmpty,
            stringResource(R.string.state_starting),
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        StreamModel.State.Waiting -> Triple(
            Icons.Filled.Cable,
            stringResource(
                if (model.wifiOn) R.string.state_waiting_wifi else R.string.state_waiting_cable,
            ),
            MaterialTheme.colorScheme.primary,
        )
        is StreamModel.State.Blocked -> Triple(
            Icons.Filled.Warning,
            state.why,
            MaterialTheme.colorScheme.error,
        )
        is StreamModel.State.Playing -> Triple(
            Icons.Filled.Cable,
            stringResource(R.string.state_playing, "${state.width}x${state.height}"),
            MaterialTheme.colorScheme.primary,
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .padding(start = 12.dp)
                .weight(1f),
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String, dividerAfter: Boolean = true) {
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface) },
        trailingContent = {
            Text(
                value,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    )
    if (dividerAfter) {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp),
        )
    }
}

/** Dialog pemasangan: kode besar dan tombol tutup. Pasangan `PairingView` di iOS. */
@Composable
private fun PairingDialogCompose(model: StreamModel, onClose: () -> Unit) {
    val code = model.pairingCode
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000)
            model.checkPairing()
        }
    }
    AlertDialog(
        onDismissRequest = {
            model.closePairing()
            onClose()
        },
        title = { Text(stringResource(R.string.pair_a_laptop)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.pairing_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                val digits = code?.let {
                    if (it.length == 6) "${it.substring(0, 3)} ${it.substring(3)}" else it
                } ?: ""
                Text(
                    text = digits,
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.pairing_page_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    model.closePairing()
                    onClose()
                },
            ) {
                Icon(Icons.Filled.Close, contentDescription = null)
                Text(stringResource(R.string.close), modifier = Modifier.padding(start = 8.dp))
            }
        },
    )
}

/** Angka di pojok layar saat tersambung. Pasangan `NumbersView` di iOS. */
@Composable
fun NumbersOverlay(report: StreamStats.Report?, model: StreamModel) {
    if (!model.showsNumbers) return
    val shape = RoundedCornerShape(8.dp)
    Card(
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.8f),
        ),
        modifier = Modifier
            .padding(12.dp)
            .border(1.dp, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.18f), shape),
    ) {
        Text(
            text = if (report == null) {
                stringResource(R.string.measuring)
            } else {
                val ms: (Double?) -> String = { v -> v?.let { "%.0f ms".format(it) } ?: "?" }
                val speed = "%.0f fps  %.1f Mbps".format(report.fps, report.mbps)
                val delay = stringResource(R.string.delay_line, ms(report.delay50), ms(report.delay95))
                val decoding = stringResource(R.string.decoding_line, ms(report.decode50))
                val pointer = stringResource(
                    R.string.pointer_line,
                    "%.0f".format(report.pointers),
                    ms(report.pointerGap50),
                    ms(report.pointerGap95),
                )
                val way = if (report.udp) "$pointer, UDP" else pointer
                val drawn = report.drawn?.let {
                    stringResource(
                        R.string.drawn_line,
                        "%.0f".format(it.perSecond),
                        ms(it.heldBack),
                        "%.0f%%".format(it.missed * 100),
                    )
                }
                listOfNotNull(speed, delay, decoding, way, drawn).joinToString("\n")
            },
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
            ),
            color = androidx.compose.ui.graphics.Color.White,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

/** Pilihan ikon untuk keadaan yang tidak memakai ikon bawaan di atas. */
private val UNUSED_ICONS: List<ImageVector> = listOf(Icons.Filled.Info)

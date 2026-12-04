package com.pixelmaster.camera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelmaster.camera.model.DeviceInspectionReport
import com.pixelmaster.camera.ui.components.CameraCard
import com.pixelmaster.camera.ui.components.DiagnosticSection
import com.pixelmaster.camera.ui.components.ExpandableMonospaceList
import com.pixelmaster.camera.ui.components.TechRow
import com.pixelmaster.camera.ui.theme.PixelColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticScreen(
    uiState: DiagnosticUiState,
    snackbarHostState: SnackbarHostState,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
    onExport: () -> Unit,
    onSaveCopyAs: () -> Unit,
    onClose: (() -> Unit)? = null
) {
    Scaffold(
        containerColor = PixelColors.Background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = PixelColors.Background,
                    titleContentColor = PixelColors.TextPrimary
                ),
                title = {
                    Column {
                        Text(
                            text = "Hardware Diagnostics",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = "Camera2 Capability Inspector",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                },
                actions = {
                    if (onClose != null) {
                        TextButton(onClick = onClose) {
                            Text("Camera", color = PixelColors.Primary)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding)
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ActionToolbar(
                    isInspecting = uiState.isInspecting,
                    isExporting = uiState.isExporting,
                    hasReport = uiState.report != null,
                    onRefresh = onRefresh,
                    onExport = onExport,
                    onSaveCopyAs = onSaveCopyAs
                )
            }

            if (!uiState.hasCameraPermission) {
                item {
                    PermissionBanner(
                        permissionRequestedOnce = uiState.permissionRequestedOnce,
                        onRequestPermission = onRequestPermission,
                        onOpenSettings = onOpenSettings
                    )
                }
            }

            if (uiState.isInspecting && uiState.report == null) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = PixelColors.Primary)
                            Spacer(Modifier.height(12.dp))
                            Text("Querying CameraManager characteristics...", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            uiState.report?.let { report ->
                item {
                    DeviceSummaryCard(report)
                }

                if (!report.globalError.isNullOrBlank()) {
                    item {
                        DiagnosticSection(title = "CameraManager Error") {
                            TechRow("Error", report.globalError)
                        }
                    }
                }

                if (report.cameras.isEmpty()) {
                    item {
                        DiagnosticSection(title = "Cameras") {
                            Text(
                                text = "No cameras exposed via CameraManager.cameraIdList.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                } else {
                    item {
                        Text(
                            text = "Accessible Cameras (${report.cameras.size})",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                        )
                    }
                    itemsIndexed(
                        items = report.cameras,
                        key = { _, cam -> cam.cameraId }
                    ) { index, cam ->
                        CameraCard(
                            camera = cam,
                            initiallyExpanded = index == 0
                        )
                    }
                }

                if (report.unknownOrInaccessibleNotes.isNotEmpty() || report.implementationLimitations.isNotEmpty()) {
                    item {
                        DiagnosticSection(title = "Summary: Unknowns & Limitations", initiallyExpanded = false) {
                            if (report.unknownOrInaccessibleNotes.isNotEmpty()) {
                                ExpandableMonospaceList("Unknown or Inaccessible", report.unknownOrInaccessibleNotes, previewCount = 6)
                            }
                            if (report.implementationLimitations.isNotEmpty()) {
                                ExpandableMonospaceList("Potential Implementation Limitations", report.implementationLimitations, previewCount = 6)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionToolbar(
    isInspecting: Boolean,
    isExporting: Boolean,
    hasReport: Boolean,
    onRefresh: () -> Unit,
    onExport: () -> Unit,
    onSaveCopyAs: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = onRefresh,
            enabled = !isInspecting,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = PixelColors.Primary,
                contentColor = PixelColors.OnPrimary
            ),
            modifier = Modifier.weight(1f)
        ) {
            if (isInspecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = PixelColors.OnPrimary
                )
            } else {
                Text("Refresh", maxLines = 1)
            }
        }

        OutlinedButton(
            onClick = onExport,
            enabled = hasReport && !isExporting && !isInspecting,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(if (isExporting) "Exporting..." else "Export report")
        }

        if (hasReport) {
            TextButton(
                onClick = onSaveCopyAs,
                enabled = !isExporting && !isInspecting
            ) {
                Text("Save As", fontSize = 12.sp, color = PixelColors.Primary)
            }
        }
    }
}

@Composable
private fun PermissionBanner(
    permissionRequestedOnce: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(PixelColors.RuntimeTestBg)
            .border(1.dp, PixelColors.RuntimeTestFg.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
            .padding(14.dp)
    ) {
        Text(
            text = "Camera permission not granted",
            style = MaterialTheme.typography.titleMedium,
            color = PixelColors.RuntimeTestFg
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Android withholds permission-gated CameraCharacteristics keys until CAMERA permission is granted. Static queries remain safe and will never crash.",
            style = MaterialTheme.typography.bodySmall,
            color = PixelColors.TextPrimary
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onRequestPermission,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PixelColors.RuntimeTestFg,
                    contentColor = PixelColors.Background
                )
            ) {
                Text("Grant camera permission")
            }
            if (permissionRequestedOnce) {
                OutlinedButton(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("App settings", color = PixelColors.TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun DeviceSummaryCard(report: DeviceInspectionReport) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(PixelColors.Surface)
            .border(1.dp, PixelColors.Outline, RoundedCornerShape(22.dp))
            .padding(14.dp)
    ) {
        Text("Device & Camera System", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${report.manufacturer} ${report.model}",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Android ${report.androidVersion} (SDK ${report.sdkVersion}) · ${report.device}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = PixelColors.TextSecondary
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${report.cameraCount} cameras",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = PixelColors.Primary
                )
                Text(
                    text = if (report.hasCameraPermission) "Perm: Granted" else "Perm: Denied",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = if (report.hasCameraPermission) PixelColors.SupportedFg else PixelColors.RuntimeTestFg
                )
            }
        }
        if (report.concurrentCameraSets.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            TechRow(
                "Concurrent Camera Sets",
                report.concurrentCameraSets.joinToString("; ") { it.joinToString(" + ") }
            )
        }
        report.identifiedPixel?.let { px ->
            Spacer(Modifier.height(6.dp))
            TechRow("Auto-Identified Profile", px.summaryBadge)
            TechRow("Optical Setup", px.spec.rearOpticalSetup)
        }
    }
}

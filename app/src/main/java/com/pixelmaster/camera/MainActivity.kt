package com.pixelmaster.camera

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixelmaster.camera.data.ReportFormatter
import com.pixelmaster.camera.ui.CameraUiEvent
import com.pixelmaster.camera.ui.DiagnosticViewModel
import com.pixelmaster.camera.ui.MasterCameraScreen
import com.pixelmaster.camera.ui.MasterCameraViewModel
import com.pixelmaster.camera.ui.UiEvent
import com.pixelmaster.camera.ui.theme.PixelMasterTheme

class MainActivity : ComponentActivity() {

    private val cameraViewModel: MasterCameraViewModel by viewModels()
    private val diagnosticViewModel: DiagnosticViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        setContent {
            PixelMasterTheme {
                val cameraState by cameraViewModel.uiState.collectAsStateWithLifecycle()
                val diagnosticState by diagnosticViewModel.uiState.collectAsStateWithLifecycle()
                val cameraSnackbar = remember { SnackbarHostState() }
                val diagnosticSnackbar = remember { SnackbarHostState() }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    cameraViewModel.onPermissionOutcome(granted)
                    diagnosticViewModel.onPermissionOutcome(granted)
                }

                val createDocumentLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("text/plain")
                ) { uri ->
                    if (uri != null) {
                        diagnosticViewModel.exportToUri(uri)
                    }
                }

                LaunchedEffect(Unit) {
                    if (!cameraViewModel.hasCameraPermission() && !cameraState.permissionRequestedOnce) {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                }

                val config = LocalConfiguration.current
                val hostView = LocalView.current
                LaunchedEffect(config) {
                    val rot = hostView.display?.rotation ?: Surface.ROTATION_0
                    cameraViewModel.updateDisplayRotation(rot)
                }

                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    cameraViewModel.onResumeLifecycle()
                    diagnosticViewModel.syncPermissionOnResume()
                }

                LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
                    cameraViewModel.onPauseLifecycle()
                }

                LaunchedEffect(Unit) {
                    cameraViewModel.events.collect { event ->
                        when (event) {
                            is CameraUiEvent.ToastMessage -> {
                                cameraSnackbar.showSnackbar(
                                    message = event.message,
                                    duration = SnackbarDuration.Short
                                )
                            }
                        }
                    }
                }

                LaunchedEffect(Unit) {
                    diagnosticViewModel.events.collect { event ->
                        when (event) {
                            is UiEvent.ShowMessage -> {
                                val result = diagnosticSnackbar.showSnackbar(
                                    message = event.message,
                                    actionLabel = if (event.offerSaveAsFallback) "Save As" else null,
                                    duration = SnackbarDuration.Long
                                )
                                if (result == SnackbarResult.ActionPerformed && event.offerSaveAsFallback) {
                                    createDocumentLauncher.launch(ReportFormatter.reportFileNameFor(diagnosticState.report))
                                }
                            }
                        }
                    }
                }

                MasterCameraScreen(
                    uiState = cameraState,
                    diagnosticState = diagnosticState,
                    glRenderer = cameraViewModel.glRenderer,
                    snackbarHostState = cameraSnackbar,
                    diagnosticSnackbarState = diagnosticSnackbar,
                    onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    onOpenSettingsApp = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", packageName, null)
                        )
                        startActivity(intent)
                    },
                    onCycleFormat = { cameraViewModel.cycleCaptureFormat() },
                    onCyclePipeline = { cameraViewModel.cycleCapturePipeline() },
                    onSetCaptureFormat = { cameraViewModel.setCaptureFormat(it) },
                    onSetCapturePipeline = { cameraViewModel.setCapturePipeline(it) },
                    onSetIspMode = { cameraViewModel.setIspMode(it) },
                    onToggleUltraHdr = { cameraViewModel.toggleUltraHdr() },
                    onToggleHighRes = { cameraViewModel.toggleHighResMode() },
                    onSetAspectRatio = { cameraViewModel.setAspectRatio(it) },
                    onSetJpegSize = { cameraViewModel.setJpegSize(it) },
                    onSetRawSize = { cameraViewModel.setRawSize(it) },
                    onCycleFlash = { cameraViewModel.cycleFlash() },
                    onSetFlashMode = { cameraViewModel.setFlashMode(it) },
                    onSetGridMode = { cameraViewModel.setGridMode(it) },
                    onToggleHistogram = { cameraViewModel.toggleHistogram() },
                    onToggleZebras = { cameraViewModel.toggleZebras() },
                    onTogglePeaking = { cameraViewModel.togglePeaking() },
                    onToggleLevel = { cameraViewModel.toggleLevel() },
                    onSelectLens = { cameraViewModel.selectLens(it) },
                    onFlipCamera = { cameraViewModel.flipCamera() },
                    onSelectDialTab = { cameraViewModel.selectDialTab(it) },
                    onSetIso = { cameraViewModel.setIso(it) },
                    onSetShutter = { cameraViewModel.setExposureTimeNs(it) },
                    onSetFocus = { cameraViewModel.setFocusDistance(it) },
                    onSetEvSteps = { cameraViewModel.setEvSteps(it) },
                    onSetWbMode = { cameraViewModel.setWbMode(it) },
                    onSetWbKelvin = { cameraViewModel.setWbKelvin(it) },
                    onSelectColorProfile = { cameraViewModel.selectColorProfile(it) },
                    onUpdateGrading = { cameraViewModel.updateGrading(it) },
                    onResetManual = { cameraViewModel.resetManualControls() },
                    onViewfinderTap = { x, y -> cameraViewModel.onViewfinderTap(x, y) },
                    onCapture = { cameraViewModel.capturePhoto() },
                    onOpenGallery = {
                        val uri = cameraState.lastSavedPhoto?.uri ?: return@MasterCameraScreen
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, if (cameraState.lastSavedPhoto?.isRaw == true) "image/x-adobe-dng" else "image/jpeg")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching { startActivity(intent) }
                    },
                    onOpenSettingsPage = { cameraViewModel.openSettings() },
                    onOpenDiagnostics = {
                        diagnosticViewModel.refreshInspection()
                        cameraViewModel.openDiagnostics()
                    },
                    onCloseOverlay = { cameraViewModel.closeOverlay() },
                    onCloseToCamera = { cameraViewModel.closeToCamera() },
                    onRefreshDiagnostics = { diagnosticViewModel.refreshInspection() },
                    onExportDiagnostics = { diagnosticViewModel.exportToDownloads() },
                    onSaveDiagnosticsAs = {
                        createDocumentLauncher.launch(ReportFormatter.reportFileNameFor(diagnosticState.report))
                    }
                )
            }
        }
    }
}

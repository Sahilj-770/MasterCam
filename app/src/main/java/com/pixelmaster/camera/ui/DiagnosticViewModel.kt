package com.pixelmaster.camera.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pixelmaster.camera.data.ExportResult
import com.pixelmaster.camera.data.ReportExporter
import com.pixelmaster.camera.data.ReportFormatter
import com.pixelmaster.camera.inspector.Camera2CapabilityInspector
import com.pixelmaster.camera.model.DeviceInspectionReport
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiagnosticUiState(
    val hasCameraPermission: Boolean = false,
    val permissionRequestedOnce: Boolean = false,
    val isInspecting: Boolean = false,
    val isExporting: Boolean = false,
    val report: DeviceInspectionReport? = null,
    val formattedReportText: String? = null
)

sealed interface UiEvent {
    data class ShowMessage(val message: String, val offerSaveAsFallback: Boolean = false) : UiEvent
}

class DiagnosticViewModel(application: Application) : AndroidViewModel(application) {

    private val inspector = Camera2CapabilityInspector(application.applicationContext)
    private val exporter = ReportExporter(application.applicationContext)
    private var inspectionJob: Job? = null

    private val _uiState = MutableStateFlow(
        DiagnosticUiState(hasCameraPermission = checkCameraPermission())
    )
    val uiState: StateFlow<DiagnosticUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    fun checkCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            getApplication(),
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun onPermissionOutcome(granted: Boolean) {
        _uiState.update {
            it.copy(
                hasCameraPermission = granted,
                permissionRequestedOnce = true
            )
        }
        refreshInspection()
    }

    fun syncPermissionOnResume() {
        val grantedNow = checkCameraPermission()
        val state = _uiState.value
        if (grantedNow != state.hasCameraPermission || (state.report == null && (grantedNow || state.permissionRequestedOnce))) {
            _uiState.update { it.copy(hasCameraPermission = grantedNow) }
            refreshInspection()
        }
    }

    fun refreshInspection() {
        inspectionJob?.cancel()
        val hasPerm = checkCameraPermission()
        _uiState.update { it.copy(isInspecting = true, hasCameraPermission = hasPerm) }

        inspectionJob = viewModelScope.launch {
            val report = inspector.inspectAll(hasCameraPermission = hasPerm)
            val text = ReportFormatter.format(report)
            _uiState.update {
                it.copy(
                    isInspecting = false,
                    hasCameraPermission = hasPerm,
                    report = report,
                    formattedReportText = text
                )
            }
        }
    }

    fun exportToDownloads() {
        val text = _uiState.value.formattedReportText
        if (text == null) {
            _events.tryEmit(UiEvent.ShowMessage("Run inspection first before exporting."))
            return
        }
        if (_uiState.value.isExporting) return
        _uiState.update { it.copy(isExporting = true) }

        viewModelScope.launch {
            val fileName = ReportFormatter.reportFileNameFor(_uiState.value.report)
            val result = exporter.saveToDownloads(text, fileName)
            _uiState.update { it.copy(isExporting = false) }
            when (result) {
                is ExportResult.Success -> _events.tryEmit(
                    UiEvent.ShowMessage("Exported to ${result.locationLabel}", offerSaveAsFallback = true)
                )
                is ExportResult.Failure -> _events.tryEmit(
                    UiEvent.ShowMessage("Downloads export failed (${result.reason}). Try Save As.", offerSaveAsFallback = true)
                )
            }
        }
    }

    fun exportToUri(uri: Uri) {
        val text = _uiState.value.formattedReportText ?: return
        _uiState.update { it.copy(isExporting = true) }
        viewModelScope.launch {
            val result = exporter.writeToUri(uri, text)
            _uiState.update { it.copy(isExporting = false) }
            when (result) {
                is ExportResult.Success -> _events.tryEmit(
                    UiEvent.ShowMessage("Saved report to ${result.locationLabel}")
                )
                is ExportResult.Failure -> _events.tryEmit(
                    UiEvent.ShowMessage("Export failed: ${result.reason}")
                )
            }
        }
    }
}

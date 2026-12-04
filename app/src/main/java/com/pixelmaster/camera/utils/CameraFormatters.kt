package com.pixelmaster.camera.utils

import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.DynamicRangeProfiles
import android.util.Range
import android.util.Rational
import android.util.Size
import android.util.SizeF
import java.util.Locale
import kotlin.math.roundToInt

object CameraFormatters {

    fun lensFacing(value: Int?): String = when (value) {
        CameraMetadata.LENS_FACING_BACK -> "BACK"
        CameraMetadata.LENS_FACING_FRONT -> "FRONT"
        CameraMetadata.LENS_FACING_EXTERNAL -> "EXTERNAL"
        null -> "Unknown"
        else -> "OTHER ($value)"
    }

    fun hardwareLevel(value: Int?): String = when (value) {
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
        null -> "Unknown"
        else -> "UNKNOWN ($value)"
    }

    fun capabilityName(value: Int): String = when (value) {
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE -> "BACKWARD_COMPATIBLE"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR -> "MANUAL_SENSOR"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING -> "MANUAL_POST_PROCESSING"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW -> "RAW"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_PRIVATE_REPROCESSING -> "PRIVATE_REPROCESSING"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_READ_SENSOR_SETTINGS -> "READ_SENSOR_SETTINGS"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE -> "BURST_CAPTURE"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING -> "YUV_REPROCESSING"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT -> "DEPTH_OUTPUT"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO -> "CONSTRAINED_HIGH_SPEED_VIDEO"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MOTION_TRACKING -> "MOTION_TRACKING"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA -> "LOGICAL_MULTI_CAMERA"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MONOCHROME -> "MONOCHROME"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_SECURE_IMAGE_DATA -> "SECURE_IMAGE_DATA"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_SYSTEM_CAMERA -> "SYSTEM_CAMERA"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_OFFLINE_PROCESSING -> "OFFLINE_PROCESSING"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR -> "ULTRA_HIGH_RESOLUTION_SENSOR"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_REMOSAIC_REPROCESSING -> "REMOSAIC_REPROCESSING"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT -> "DYNAMIC_RANGE_TEN_BIT"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_STREAM_USE_CASE -> "STREAM_USE_CASE"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES -> "COLOR_SPACE_PROFILES"
        else -> "CAPABILITY_$value"
    }

    fun afMode(value: Int): String = when (value) {
        CameraMetadata.CONTROL_AF_MODE_OFF -> "OFF"
        CameraMetadata.CONTROL_AF_MODE_AUTO -> "AUTO"
        CameraMetadata.CONTROL_AF_MODE_MACRO -> "MACRO"
        CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO -> "CONTINUOUS_VIDEO"
        CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE -> "CONTINUOUS_PICTURE"
        CameraMetadata.CONTROL_AF_MODE_EDOF -> "EDOF"
        else -> "AF_$value"
    }

    fun aeMode(value: Int): String = when (value) {
        CameraMetadata.CONTROL_AE_MODE_OFF -> "OFF"
        CameraMetadata.CONTROL_AE_MODE_ON -> "ON"
        CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH -> "ON_AUTO_FLASH"
        CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH -> "ON_ALWAYS_FLASH"
        CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH_REDEYE -> "ON_AUTO_FLASH_REDEYE"
        CameraMetadata.CONTROL_AE_MODE_ON_EXTERNAL_FLASH -> "ON_EXTERNAL_FLASH"
        CameraMetadata.CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY -> "ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY"
        else -> "AE_$value"
    }

    fun awbMode(value: Int): String = when (value) {
        CameraMetadata.CONTROL_AWB_MODE_OFF -> "OFF"
        CameraMetadata.CONTROL_AWB_MODE_AUTO -> "AUTO"
        CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT -> "INCANDESCENT"
        CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT -> "FLUORESCENT"
        CameraMetadata.CONTROL_AWB_MODE_WARM_FLUORESCENT -> "WARM_FLUORESCENT"
        CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT -> "DAYLIGHT"
        CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT -> "CLOUDY_DAYLIGHT"
        CameraMetadata.CONTROL_AWB_MODE_TWILIGHT -> "TWILIGHT"
        CameraMetadata.CONTROL_AWB_MODE_SHADE -> "SHADE"
        else -> "AWB_$value"
    }

    fun focusCalibration(value: Int?): String = when (value) {
        CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED -> "UNCALIBRATED"
        CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE -> "APPROXIMATE"
        CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED -> "CALIBRATED"
        null -> "Unknown"
        else -> "UNKNOWN ($value)"
    }

    fun oisMode(value: Int): String = when (value) {
        CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF -> "OFF"
        CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON -> "ON"
        else -> "OIS_$value"
    }

    fun videoStabilizationMode(value: Int): String = when (value) {
        CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF -> "OFF"
        CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON -> "ON"
        CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION -> "PREVIEW_STABILIZATION"
        else -> "VS_$value"
    }

    fun distortionCorrectionMode(value: Int): String = when (value) {
        CameraMetadata.DISTORTION_CORRECTION_MODE_OFF -> "OFF"
        CameraMetadata.DISTORTION_CORRECTION_MODE_FAST -> "FAST"
        CameraMetadata.DISTORTION_CORRECTION_MODE_HIGH_QUALITY -> "HIGH_QUALITY"
        else -> "DIST_$value"
    }

    fun colorCorrectionMode(value: Int): String = when (value) {
        CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX -> "TRANSFORM_MATRIX"
        CameraMetadata.COLOR_CORRECTION_MODE_FAST -> "FAST"
        CameraMetadata.COLOR_CORRECTION_MODE_HIGH_QUALITY -> "HIGH_QUALITY"
        CameraMetadata.COLOR_CORRECTION_MODE_CCT -> "CCT"
        else -> "CC_$value"
    }

    fun aberrationMode(value: Int): String = when (value) {
        CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_OFF -> "OFF"
        CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_FAST -> "FAST"
        CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY -> "HIGH_QUALITY"
        else -> "ABERR_$value"
    }

    fun noiseReductionMode(value: Int): String = when (value) {
        CameraMetadata.NOISE_REDUCTION_MODE_OFF -> "OFF"
        CameraMetadata.NOISE_REDUCTION_MODE_FAST -> "FAST"
        CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY -> "HIGH_QUALITY"
        CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL -> "MINIMAL"
        CameraMetadata.NOISE_REDUCTION_MODE_ZERO_SHUTTER_LAG -> "ZERO_SHUTTER_LAG"
        else -> "NR_$value"
    }

    fun edgeMode(value: Int): String = when (value) {
        CameraMetadata.EDGE_MODE_OFF -> "OFF"
        CameraMetadata.EDGE_MODE_FAST -> "FAST"
        CameraMetadata.EDGE_MODE_HIGH_QUALITY -> "HIGH_QUALITY"
        CameraMetadata.EDGE_MODE_ZERO_SHUTTER_LAG -> "ZERO_SHUTTER_LAG"
        else -> "EDGE_$value"
    }

    fun toneMapMode(value: Int): String = when (value) {
        CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE -> "CONTRAST_CURVE"
        CameraMetadata.TONEMAP_MODE_FAST -> "FAST"
        CameraMetadata.TONEMAP_MODE_HIGH_QUALITY -> "HIGH_QUALITY"
        CameraMetadata.TONEMAP_MODE_GAMMA_VALUE -> "GAMMA_VALUE"
        CameraMetadata.TONEMAP_MODE_PRESET_CURVE -> "PRESET_CURVE"
        else -> "TONEMAP_$value"
    }

    fun colorFilterArrangement(value: Int?): String = when (value) {
        CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB -> "RGGB"
        CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG -> "GRBG"
        CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG -> "GBRG"
        CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR -> "BGGR"
        CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGB -> "RGB"
        CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_MONO -> "MONO"
        CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_NIR -> "NIR"
        null -> "Unknown"
        else -> "CFA_$value"
    }

    fun imageFormatName(format: Int): String = when (format) {
        ImageFormat.JPEG -> "JPEG"
        ImageFormat.JPEG_R -> "JPEG_R"
        ImageFormat.HEIC -> "HEIC"
        ImageFormat.HEIC_ULTRAHDR -> "HEIC_ULTRAHDR"
        ImageFormat.YUV_420_888 -> "YUV_420_888"
        ImageFormat.YCBCR_P010 -> "YCBCR_P010"
        ImageFormat.RAW_SENSOR -> "RAW_SENSOR"
        ImageFormat.RAW_PRIVATE -> "RAW_PRIVATE"
        ImageFormat.RAW10 -> "RAW10"
        ImageFormat.RAW12 -> "RAW12"
        ImageFormat.RAW14 -> "RAW14"
        ImageFormat.PRIVATE -> "PRIVATE"
        ImageFormat.DEPTH16 -> "DEPTH16"
        ImageFormat.DEPTH_JPEG -> "DEPTH_JPEG"
        ImageFormat.DEPTH_POINT_CLOUD -> "DEPTH_POINT_CLOUD"
        ImageFormat.NV21 -> "NV21"
        ImageFormat.YV12 -> "YV12"
        ImageFormat.Y8 -> "Y8"
        else -> "FORMAT_0x${format.toString(16)}"
    }

    fun dynamicRangeProfileName(profile: Long): String = when (profile) {
        DynamicRangeProfiles.STANDARD -> "STANDARD"
        DynamicRangeProfiles.HLG10 -> "HLG10"
        DynamicRangeProfiles.HDR10 -> "HDR10"
        DynamicRangeProfiles.HDR10_PLUS -> "HDR10_PLUS"
        DynamicRangeProfiles.DOLBY_VISION_10B_HDR_REF -> "DOLBY_VISION_10B_HDR_REF"
        DynamicRangeProfiles.DOLBY_VISION_10B_HDR_REF_PO -> "DOLBY_VISION_10B_HDR_REF_PO"
        DynamicRangeProfiles.DOLBY_VISION_10B_HDR_OEM -> "DOLBY_VISION_10B_HDR_OEM"
        DynamicRangeProfiles.DOLBY_VISION_10B_HDR_OEM_PO -> "DOLBY_VISION_10B_HDR_OEM_PO"
        DynamicRangeProfiles.DOLBY_VISION_8B_HDR_REF -> "DOLBY_VISION_8B_HDR_REF"
        DynamicRangeProfiles.DOLBY_VISION_8B_HDR_REF_PO -> "DOLBY_VISION_8B_HDR_REF_PO"
        DynamicRangeProfiles.DOLBY_VISION_8B_HDR_OEM -> "DOLBY_VISION_8B_HDR_OEM"
        DynamicRangeProfiles.DOLBY_VISION_8B_HDR_OEM_PO -> "DOLBY_VISION_8B_HDR_OEM_PO"
        DynamicRangeProfiles.STANDARD_SMPTE_2094_50 -> "STANDARD_SMPTE_2094_50"
        DynamicRangeProfiles.HLG10_SMPTE_2094_50 -> "HLG10_SMPTE_2094_50"
        DynamicRangeProfiles.HDR10_SMPTE_2094_50 -> "HDR10_SMPTE_2094_50"
        DynamicRangeProfiles.HDR10_PLUS_SMPTE_2094_50 -> "HDR10_PLUS_SMPTE_2094_50"
        else -> "DR_PROFILE_0x${profile.toString(16)}"
    }

    fun formatDurationNs(ns: Long): String {
        return when {
            ns >= 1_000_000_000L -> {
                val sec = ns / 1_000_000_000.0
                String.format(Locale.US, "%.2f s", sec)
            }
            ns >= 1_000_000L -> {
                val denom = (1_000_000_000.0 / ns).roundToInt()
                val ms = ns / 1_000_000.0
                if (denom > 1) String.format(Locale.US, "%.2f ms (~1/%d s)", ms, denom)
                else String.format(Locale.US, "%.2f ms", ms)
            }
            ns >= 1_000L -> {
                val denom = (1_000_000_000.0 / ns).roundToInt()
                val us = ns / 1_000.0
                String.format(Locale.US, "%.1f us (1/%d s)", us, denom)
            }
            else -> "$ns ns"
        }
    }

    fun formatExposureRange(range: Range<Long>?): String? {
        if (range == null) return null
        return "${range.lower} .. ${range.upper} ns (${formatDurationNs(range.lower)} .. ${formatDurationNs(range.upper)})"
    }

    fun formatFocusDistance(diopters: Float?): String? {
        if (diopters == null) return null
        if (diopters <= 0f) return "0.00 D (Fixed / infinity)"
        val meters = 1.0f / diopters
        val cm = meters * 100f
        return if (cm < 100f) {
            String.format(Locale.US, "%.2f D (%.1f cm)", diopters, cm)
        } else {
            String.format(Locale.US, "%.2f D (%.2f m)", diopters, meters)
        }
    }

    fun formatRect(rect: Rect?): String? {
        if (rect == null) return null
        return "${rect.width()}x${rect.height()} [${rect.left}, ${rect.top}, ${rect.right}, ${rect.bottom}]"
    }

    fun formatSize(size: Size?): String? {
        if (size == null) return null
        val mp = (size.width.toLong() * size.height.toLong()) / 1_000_000.0
        return String.format(Locale.US, "%dx%d (%.2f MP)", size.width, size.height, mp)
    }

    fun formatSizes(sizes: Array<Size>?): List<String> {
        if (sizes == null) return emptyList()
        return sizes
            .sortedWith(compareByDescending<Size> { it.width.toLong() * it.height.toLong() }.thenByDescending { it.width })
            .map { "${it.width}x${it.height}" }
    }

    fun formatSizeF(size: SizeF?): String? {
        if (size == null) return null
        return String.format(Locale.US, "%.2f x %.2f mm", size.width, size.height)
    }

    fun formatAeCompensation(range: Range<Int>?, step: Rational?): Pair<String?, String?> =
        formatAeCompensationValues(
            minStep = range?.lower,
            maxStep = range?.upper,
            stepNum = step?.numerator,
            stepDen = step?.denominator
        )

    fun formatAeCompensationValues(
        minStep: Int?,
        maxStep: Int?,
        stepNum: Int?,
        stepDen: Int?
    ): Pair<String?, String?> {
        val rangeStr = if (minStep != null && maxStep != null) "[$minStep, $maxStep]" else null
        val stepStr = when {
            stepNum == null || stepDen == null -> null
            stepDen == 0 -> "$stepNum/$stepDen"
            minStep != null && maxStep != null -> {
                val stepEv = stepNum.toDouble() / stepDen.toDouble()
                val minEv = minStep * stepEv
                val maxEv = maxStep * stepEv
                String.format(Locale.US, "%d/%d (%.3f EV), range [%.2f .. %+.2f EV]", stepNum, stepDen, stepEv, minEv, maxEv)
            }
            else -> "$stepNum/$stepDen"
        }
        return rangeStr to stepStr
    }
}

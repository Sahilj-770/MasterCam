package com.pixelmaster.camera.model

import android.os.Build
import java.util.Locale

enum class PixelSocFamily(val label: String) {
    SNAPDRAGON_LEGACY("Qualcomm Snapdragon (Pixel 1–3a)"),
    SNAPDRAGON_MID_HIGH("Qualcomm Snapdragon (Pixel 4–5a)"),
    TENSOR_G1("Google Tensor (G1)"),
    TENSOR_G2("Google Tensor G2"),
    TENSOR_G3("Google Tensor G3"),
    TENSOR_G4("Google Tensor G4"),
    TENSOR_G5("Google Tensor G5"),
    UNKNOWN("Unclassified SoC")
}

enum class PixelFormFactor(val label: String) {
    CANDYBAR("Phone"),
    FOLDABLE("Foldable"),
    TABLET("Tablet")
}

data class PixelSpec(
    val codename: String,
    val marketName: String,
    val generation: Int,
    val soc: PixelSocFamily,
    val formFactor: PixelFormFactor = PixelFormFactor.CANDYBAR,
    val rearOpticalSetup: String,
    val expectsExtensionServices: Boolean = true,
    val expectsUltraHdrJpegR: Boolean = false
)

data class ResolvedPixelDevice(
    val isGooglePixel: Boolean,
    val isExactMatch: Boolean,
    val spec: PixelSpec,
    val buildModel: String,
    val buildDevice: String,
    val buildHardware: String,
    val socModel: String?
) {
    val reportFileName: String
        get() {
            val slug = spec.marketName.lowercase(Locale.US)
                .replace("google ", "")
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .ifBlank { spec.codename.ifBlank { "pixel" } }
            return "${slug}_camera_capability_report.txt"
        }

    val summaryBadge: String
        get() = if (isGooglePixel) {
            "${spec.marketName} (${spec.codename}) · ${spec.soc.label}"
        } else {
            "$buildModel ($buildDevice) · Generic Camera2"
        }
}

object PixelDeviceCatalog {

    private val CATALOG: Map<String, PixelSpec> = listOf(
        // Pixel 1..3a
        PixelSpec("sailfish", "Pixel", 1, PixelSocFamily.SNAPDRAGON_LEGACY, rearOpticalSetup = "1x 12.3MP Wide", expectsExtensionServices = false),
        PixelSpec("marlin", "Pixel XL", 1, PixelSocFamily.SNAPDRAGON_LEGACY, rearOpticalSetup = "1x 12.3MP Wide", expectsExtensionServices = false),
        PixelSpec("walleye", "Pixel 2", 2, PixelSocFamily.SNAPDRAGON_LEGACY, rearOpticalSetup = "1x 12.2MP Wide", expectsExtensionServices = false),
        PixelSpec("taimen", "Pixel 2 XL", 2, PixelSocFamily.SNAPDRAGON_LEGACY, rearOpticalSetup = "1x 12.2MP Wide", expectsExtensionServices = false),
        PixelSpec("blueline", "Pixel 3", 3, PixelSocFamily.SNAPDRAGON_LEGACY, rearOpticalSetup = "1x 12.2MP Wide", expectsExtensionServices = false),
        PixelSpec("crosshatch", "Pixel 3 XL", 3, PixelSocFamily.SNAPDRAGON_LEGACY, rearOpticalSetup = "1x 12.2MP Wide", expectsExtensionServices = false),
        PixelSpec("sargo", "Pixel 3a", 3, PixelSocFamily.SNAPDRAGON_LEGACY, rearOpticalSetup = "1x 12.2MP Wide", expectsExtensionServices = false),
        PixelSpec("bonito", "Pixel 3a XL", 3, PixelSocFamily.SNAPDRAGON_LEGACY, rearOpticalSetup = "1x 12.2MP Wide", expectsExtensionServices = false),

        // Pixel 4..5a
        PixelSpec("flame", "Pixel 4", 4, PixelSocFamily.SNAPDRAGON_MID_HIGH, rearOpticalSetup = "1x Wide + ~1.8x Tele", expectsExtensionServices = false),
        PixelSpec("coral", "Pixel 4 XL", 4, PixelSocFamily.SNAPDRAGON_MID_HIGH, rearOpticalSetup = "1x Wide + ~1.8x Tele", expectsExtensionServices = false),
        PixelSpec("sunfish", "Pixel 4a", 4, PixelSocFamily.SNAPDRAGON_MID_HIGH, rearOpticalSetup = "1x 12.2MP Wide", expectsExtensionServices = false),
        PixelSpec("bramble", "Pixel 4a (5G)", 4, PixelSocFamily.SNAPDRAGON_MID_HIGH, rearOpticalSetup = "0.6x UW + 1x Wide", expectsExtensionServices = false),
        PixelSpec("redfin", "Pixel 5", 5, PixelSocFamily.SNAPDRAGON_MID_HIGH, rearOpticalSetup = "0.6x UW + 1x Wide", expectsExtensionServices = false),
        PixelSpec("barbet", "Pixel 5a", 5, PixelSocFamily.SNAPDRAGON_MID_HIGH, rearOpticalSetup = "0.6x UW + 1x Wide", expectsExtensionServices = false),

        // Pixel 6 series (Tensor G1)
        PixelSpec("oriole", "Pixel 6", 6, PixelSocFamily.TENSOR_G1, rearOpticalSetup = "0.7x UW + 1x 50MP Wide"),
        PixelSpec("raven", "Pixel 6 Pro", 6, PixelSocFamily.TENSOR_G1, rearOpticalSetup = "0.7x UW + 1x 50MP Wide + 4x Tele"),
        PixelSpec("bluejay", "Pixel 6a", 6, PixelSocFamily.TENSOR_G1, rearOpticalSetup = "0.6x UW + 1x 12.2MP Wide"),

        // Pixel 7 series + Fold + Tablet (Tensor G2)
        PixelSpec("panther", "Pixel 7", 7, PixelSocFamily.TENSOR_G2, rearOpticalSetup = "0.7x UW + 1x 50MP Wide", expectsUltraHdrJpegR = true),
        PixelSpec("cheetah", "Pixel 7 Pro", 7, PixelSocFamily.TENSOR_G2, rearOpticalSetup = "0.5x UW + 1x 50MP Wide + 5x Tele", expectsUltraHdrJpegR = true),
        PixelSpec("lynx", "Pixel 7a", 7, PixelSocFamily.TENSOR_G2, rearOpticalSetup = "0.5x UW + 1x 64MP Wide", expectsUltraHdrJpegR = true),
        PixelSpec("felix", "Pixel Fold", 7, PixelSocFamily.TENSOR_G2, PixelFormFactor.FOLDABLE, rearOpticalSetup = "0.6x UW + 1x 48MP Wide + 5x Tele", expectsUltraHdrJpegR = true),
        PixelSpec("tangorpro", "Pixel Tablet", 7, PixelSocFamily.TENSOR_G2, PixelFormFactor.TABLET, rearOpticalSetup = "1x 8MP Wide (Fixed Focus)"),

        // Pixel 8 series (Tensor G3)
        PixelSpec("shiba", "Pixel 8", 8, PixelSocFamily.TENSOR_G3, rearOpticalSetup = "0.5x UW + 1x 50MP Wide", expectsUltraHdrJpegR = true),
        PixelSpec("husky", "Pixel 8 Pro", 8, PixelSocFamily.TENSOR_G3, rearOpticalSetup = "0.5x UW + 1x 50MP Wide + 5x Tele (50MP Pro)", expectsUltraHdrJpegR = true),
        PixelSpec("akita", "Pixel 8a", 8, PixelSocFamily.TENSOR_G3, rearOpticalSetup = "0.5x UW + 1x 64MP Wide", expectsUltraHdrJpegR = true),

        // Pixel 9 series (Tensor G4)
        PixelSpec("tokay", "Pixel 9", 9, PixelSocFamily.TENSOR_G4, rearOpticalSetup = "0.5x UW + 1x 50MP Wide", expectsUltraHdrJpegR = true),
        PixelSpec("caiman", "Pixel 9 Pro", 9, PixelSocFamily.TENSOR_G4, rearOpticalSetup = "0.5x UW + 1x 50MP Wide + 5x Tele (50MP Pro)", expectsUltraHdrJpegR = true),
        PixelSpec("komodo", "Pixel 9 Pro XL", 9, PixelSocFamily.TENSOR_G4, rearOpticalSetup = "0.5x UW + 1x 50MP Wide + 5x Tele (50MP Pro)", expectsUltraHdrJpegR = true),
        PixelSpec("comet", "Pixel 9 Pro Fold", 9, PixelSocFamily.TENSOR_G4, PixelFormFactor.FOLDABLE, rearOpticalSetup = "0.5x UW + 1x 48MP Wide + 5x Tele", expectsUltraHdrJpegR = true),
        PixelSpec("tegu", "Pixel 9a", 9, PixelSocFamily.TENSOR_G4, rearOpticalSetup = "0.5x UW + 1x 48MP Wide", expectsUltraHdrJpegR = true),

        // Pixel 10 series (Tensor G5 / Stallion)
        PixelSpec("frankel", "Pixel 10", 10, PixelSocFamily.TENSOR_G5, rearOpticalSetup = "0.6x UW + 1x Wide + 5x Tele", expectsUltraHdrJpegR = true),
        PixelSpec("blazer", "Pixel 10 Pro", 10, PixelSocFamily.TENSOR_G5, rearOpticalSetup = "0.5x UW + 1x 50MP Wide + 5x Tele (50MP Pro)", expectsUltraHdrJpegR = true),
        PixelSpec("mustang", "Pixel 10 Pro XL", 10, PixelSocFamily.TENSOR_G5, rearOpticalSetup = "0.5x UW + 1x 50MP Wide + 5x Tele (50MP Pro)", expectsUltraHdrJpegR = true),
        PixelSpec("rango", "Pixel 10 Pro Fold", 10, PixelSocFamily.TENSOR_G5, PixelFormFactor.FOLDABLE, rearOpticalSetup = "0.5x UW + 1x Wide + 5x Tele", expectsUltraHdrJpegR = true),
        PixelSpec("stallion", "Pixel 10a", 10, PixelSocFamily.TENSOR_G4, rearOpticalSetup = "0.6x UW + 1x 48MP Wide", expectsUltraHdrJpegR = true)
    ).associateBy { it.codename }

    fun identifyCurrentDevice(): ResolvedPixelDevice {
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.orEmpty().ifBlank { null }
        } else null
        return identify(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            device = Build.DEVICE.orEmpty(),
            hardware = Build.HARDWARE.orEmpty(),
            product = Build.PRODUCT.orEmpty(),
            model = Build.MODEL.orEmpty(),
            socModel = soc
        )
    }

    fun identify(
        manufacturer: String,
        brand: String,
        device: String,
        hardware: String,
        product: String,
        model: String,
        socModel: String? = null
    ): ResolvedPixelDevice {
        val candidates = listOf(device, hardware, product)
            .map { it.lowercase(Locale.US).removePrefix("aosp_").removePrefix("lineage_").trim() }
            .filter { it.isNotEmpty() }

        val matched = candidates.firstNotNullOfOrNull { CATALOG[it] }
        if (matched != null) {
            return ResolvedPixelDevice(
                isGooglePixel = true,
                isExactMatch = true,
                spec = matched,
                buildModel = model.ifBlank { matched.marketName },
                buildDevice = device,
                buildHardware = hardware,
                socModel = socModel
            )
        }

        val isGoogleHardware = brand.equals("google", ignoreCase = true) ||
            manufacturer.equals("google", ignoreCase = true) ||
            model.contains("pixel", ignoreCase = true)

        val inferredFold = model.contains("fold", ignoreCase = true)
        val inferredTablet = model.contains("tablet", ignoreCase = true)
        val formFactor = when {
            inferredFold -> PixelFormFactor.FOLDABLE
            inferredTablet -> PixelFormFactor.TABLET
            else -> PixelFormFactor.CANDYBAR
        }
        val inferredGen = Regex("pixel\\s+(\\d+)", RegexOption.IGNORE_CASE)
            .find(model)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val socLower = socModel.orEmpty().lowercase(Locale.US)
        val inferredSoc = when {
            socLower.contains("tensor g5") || inferredGen >= 10 -> PixelSocFamily.TENSOR_G5
            socLower.contains("tensor g4") || inferredGen == 9 -> PixelSocFamily.TENSOR_G4
            socLower.contains("tensor g3") || inferredGen == 8 -> PixelSocFamily.TENSOR_G3
            socLower.contains("tensor g2") || inferredGen == 7 -> PixelSocFamily.TENSOR_G2
            socLower.contains("tensor") || inferredGen == 6 -> PixelSocFamily.TENSOR_G1
            else -> PixelSocFamily.UNKNOWN
        }

        val fallbackSpec = PixelSpec(
            codename = candidates.firstOrNull() ?: "unknown",
            marketName = model.ifBlank { "Pixel (Detected)" },
            generation = inferredGen,
            soc = inferredSoc,
            formFactor = formFactor,
            rearOpticalSetup = "Auto-discovered via Camera2",
            expectsExtensionServices = inferredGen >= 6,
            expectsUltraHdrJpegR = inferredGen >= 7
        )

        return ResolvedPixelDevice(
            isGooglePixel = isGoogleHardware,
            isExactMatch = false,
            spec = fallbackSpec,
            buildModel = model.ifBlank { "Unknown" },
            buildDevice = device,
            buildHardware = hardware,
            socModel = socModel
        )
    }

    fun allKnownSpecs(): List<PixelSpec> = CATALOG.values.toList()
}

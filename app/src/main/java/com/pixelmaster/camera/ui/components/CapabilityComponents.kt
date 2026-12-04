package com.pixelmaster.camera.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelmaster.camera.model.CapabilityItem
import com.pixelmaster.camera.model.CapabilityStatus
import com.pixelmaster.camera.ui.theme.PixelColors

@Composable
fun StatusPill(
    status: CapabilityStatus,
    modifier: Modifier = Modifier
) {
    val (fg, bg) = when (status) {
        CapabilityStatus.SUPPORTED -> PixelColors.SupportedFg to PixelColors.SupportedBg
        CapabilityStatus.UNSUPPORTED -> PixelColors.UnsupportedFg to PixelColors.UnsupportedBg
        CapabilityStatus.UNKNOWN -> PixelColors.UnknownFg to PixelColors.UnknownBg
        CapabilityStatus.REQUIRES_RUNTIME_TESTING -> PixelColors.RuntimeTestFg to PixelColors.RuntimeTestBg
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, fg.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp)
    ) {
        Text(
            text = status.label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun TechRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = PixelColors.TextPrimary
        )
    }
}

@Composable
fun CapabilityStatusRow(
    item: CapabilityItem,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )
            StatusPill(status = item.status)
        }
        if (!item.detail.isNullOrBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = item.detail,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = PixelColors.TextSecondary
            )
        }
    }
}

@Composable
fun DiagnosticSection(
    title: String,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PixelColors.SurfaceElevated)
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = if (expanded) "Hide" else "Show",
                fontSize = 12.sp,
                color = PixelColors.TextSecondary
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = PixelColors.Outline.copy(alpha = 0.6f))
                Spacer(Modifier.height(6.dp))
                content()
            }
        }
    }
}

@Composable
fun ExpandableMonospaceList(
    label: String,
    items: List<String>,
    emptyText: String = "None",
    previewCount: Int = 6
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$label (${items.size})",
                style = MaterialTheme.typography.bodySmall
            )
            if (items.size > previewCount) {
                Text(
                    text = if (expanded) "Collapse" else "Show all ${items.size}",
                    fontSize = 12.sp,
                    color = PixelColors.Primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        if (items.isEmpty()) {
            Text(
                text = emptyText,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = PixelColors.TextSecondary
            )
        } else {
            val shown = if (expanded || items.size <= previewCount) items else items.take(previewCount)
            Text(
                text = shown.joinToString("\n"),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                color = PixelColors.TextPrimary
            )
            if (!expanded && items.size > previewCount) {
                Text(
                    text = "... +${items.size - previewCount} more",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = PixelColors.TextSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

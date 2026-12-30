package com.salab.accounting.features.flags

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salab.accounting.ui.theme.*

object OnboardingPrefs {
    private const val PREF_NAME = "salab_onboarding_prefs"
    private const val KEY_PRESET_DONE = "preset_onboarding_done"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isDone(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PRESET_DONE, false)

    fun markDone(context: Context) {
        prefs(context).edit().putBoolean(KEY_PRESET_DONE, true).apply()
    }

    fun reset(context: Context) {
        prefs(context).edit().putBoolean(KEY_PRESET_DONE, false).apply()
    }
}

private data class OnboardingOption(
    val preset: FeaturePreset,
    val subtitle: String,
    val icon: ImageVector
)

@Composable
fun OnboardingPresetCard(
    onApplied: (FeaturePreset) -> Unit,
    onSkip: () -> Unit,
    onCustomize: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer

    val options = listOf(
        OnboardingOption(FeaturePreset.WHOLESALE, "Variants, Bilty, GST", Icons.Default.LocalShipping),
        OnboardingOption(FeaturePreset.RETAIL, "Fast Bill, MRP, Stock", Icons.Default.Storefront),
        OnboardingOption(FeaturePreset.FACTORY, "BOM, Costing, Godown", Icons.Default.PrecisionManufacturing),
        OnboardingOption(FeaturePreset.SERVICE, "Estimates, Clean UI", Icons.Default.Description)
    )

    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(0.9.dp, primaryTone.copy(alpha = 0.28f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Quick Start — Apna Business Mode",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = TextDark
                    )
                    Text(
                        "Sirf starting default hai. Baad me koi bhi feature freely ON/OFF kar sakte hain.",
                        fontSize = 11.5.sp,
                        color = TextMuted,
                        lineHeight = 15.sp
                    )
                }
                TextButton(
                    onClick = {
                        OnboardingPrefs.markDone(context)
                        onSkip()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.heightIn(min = 36.dp)
                ) {
                    Text("Skip", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextMuted)
                }
            }

            options.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pair.forEach { opt ->
                        Surface(
                            color = SurfaceTonal,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.8.dp, BorderSubtle),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 54.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    BusinessFeatureFlags.applyPreset(context, opt.preset)
                                    OnboardingPrefs.markDone(context)
                                    onApplied(opt.preset)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(primarySoft),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        opt.icon,
                                        contentDescription = opt.preset.label,
                                        tint = primaryTone,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        opt.preset.label,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TextDark,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        opt.subtitle,
                                        fontSize = 10.sp,
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = {
                        OnboardingPrefs.markDone(context)
                        onCustomize()
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = primaryTone, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Custom Mix Open Karein", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = primaryTone)
                }
            }
        }
    }
}

package com.avoluproject.youtubeglass

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
import com.kyant.backdrop.catalog.components.LiquidButton
import com.kyant.backdrop.catalog.components.LiquidSlider
import com.kyant.backdrop.catalog.components.LiquidToggle

private val TextMain = Color(0xFFF5F7FC)
private val TextMuted = Color(0xFF9DA9BD)
private val Accent = Color(0xFF9DC5FF)

@Composable
fun YouTubeGlassApp() {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(SettingsStore.load(context)) }
    var previewSlider by remember { mutableFloatStateOf(0.68f) }
    var previewToggle by remember { mutableStateOf(true) }
    val backdrop = rememberLayerBackdrop()

    fun commit(next: GlassSettings) {
        settings = next
        SettingsStore.saveAndRestart(context, next)
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF101A2B),
                            Color(0xFF17283D),
                            Color(0xFF090D16)
                        )
                    )
                )
                .layerBackdrop(backdrop)
        )

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(17.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                BasicText("YouTubeGlass", style = TextStyle(TextMain, 30.sp, FontWeight.Bold))
                BasicText(
                    "Native YouTube controls · Liquid Glass 2.0.1",
                    style = TextStyle(TextMuted, 13.sp)
                )
                BasicText("ROOT  •  LSPOSED  •  ANDROID", style = TextStyle(Accent, 11.sp, FontWeight.SemiBold))
            }

            GlassSectionTitle("LIVE COMPONENT PREVIEW")
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BasicText("Liquid toggle", style = TextStyle(TextMain, 14.sp))
                    LiquidToggle(
                        selected = { previewToggle },
                        onSelect = { previewToggle = it },
                        backdrop = backdrop
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    BasicText("Liquid slider", style = TextStyle(TextMain, 14.sp))
                    LiquidSlider(
                        value = { previewSlider },
                        onValueChange = { previewSlider = it },
                        valueRange = 0f..1f,
                        visibilityThreshold = 0.001f,
                        backdrop = backdrop,
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    )
                }
                LiquidButton(
                    onClick = { previewToggle = !previewToggle },
                    backdrop = backdrop,
                    modifier = Modifier.fillMaxWidth(),
                    tint = Color(0x338AB4F8)
                ) {
                    BasicText("Liquid Glass button", style = TextStyle(TextMain, 14.sp, FontWeight.Medium))
                }
                LiquidBottomTabs(
                    selectedTabIndex = { 1 },
                    onTabSelected = {},
                    backdrop = backdrop,
                    tabsCount = 4,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf("Home", "Shorts", "Create", "You").forEach { label ->
                        LiquidBottomTab(onClick = {}) {
                            BasicText(label, style = TextStyle(TextMain, 10.sp))
                        }
                    }
                }
            }

            GlassSectionTitle("YOUTUBE HOOKS")
            FeatureRow("Master hook", "Aktifkan seluruh efek di proses YouTube.", settings.enabled, backdrop) {
                commit(settings.copy(enabled = it))
            }
            FeatureRow("Bottom navigation", "Glass capsule dan selected-tab lens.", settings.navigation, backdrop) {
                commit(settings.copy(navigation = it))
            }
            FeatureRow("Toggle / switch", "Ganti track dan thumb native dengan LiquidToggle.", settings.toggles, backdrop) {
                commit(settings.copy(toggles = it))
            }
            FeatureRow("Slider / seek bar", "Ganti progress track dan thumb dengan LiquidSlider.", settings.sliders, backdrop) {
                commit(settings.copy(sliders = it))
            }
            FeatureRow("Buttons", "Glass surface untuk tombol native yang terdeteksi.", settings.buttons, backdrop) {
                commit(settings.copy(buttons = it))
            }

            GlassSectionTitle("RENDER")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText(
                    "Glass intensity  ${settings.intensity.toInt()}%",
                    style = TextStyle(TextMain, 14.sp, FontWeight.Medium)
                )
                LiquidSlider(
                    value = { settings.intensity / 100f },
                    onValueChange = {
                        settings = settings.copy(intensity = it.coerceIn(0.2f, 1f) * 100f)
                    },
                    valueRange = 0.2f..1f,
                    visibilityThreshold = 0.005f,
                    backdrop = backdrop,
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                )
                BasicText(
                    "Atur nilai, lalu Apply. Perubahan kategori langsung menyimpan konfigurasi dan force-stop YouTube.",
                    style = TextStyle(TextMuted, 12.sp)
                )
                LiquidButton(
                    onClick = { SettingsStore.saveAndRestart(context, settings) },
                    backdrop = backdrop,
                    modifier = Modifier.fillMaxWidth(),
                    tint = Color(0x448AB4F8)
                ) {
                    BasicText("APPLY & RESTART YOUTUBE", style = TextStyle(TextMain, 13.sp, FontWeight.Bold))
                }
            }

            Spacer(Modifier.height(24.dp))
            BasicText(
                "Engine: Kyant0 / AndroidLiquidGlass 2.0.1 · Apache-2.0",
                style = TextStyle(TextMuted, 10.sp)
            )
            BasicText(
                "Hook selector adaptif. Elemen YouTube custom/Compose yang tidak memakai widget Android standar mungkin perlu selector tambahan.",
                style = TextStyle(TextMuted, 11.sp)
            )
        }
    }
}

@Composable
private fun GlassSectionTitle(title: String) {
    BasicText(title, style = TextStyle(Accent, 11.sp, FontWeight.Bold))
}

@Composable
private fun FeatureRow(
    title: String,
    description: String,
    enabled: Boolean,
    backdrop: Backdrop,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            Modifier.fillMaxWidth(0.72f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            BasicText(title, style = TextStyle(TextMain, 15.sp, FontWeight.Medium))
            BasicText(description, style = TextStyle(TextMuted, 11.sp))
        }
        LiquidToggle(selected = { enabled }, onSelect = onChange, backdrop = backdrop)
    }
}

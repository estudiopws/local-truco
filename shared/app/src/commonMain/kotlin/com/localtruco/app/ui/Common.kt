package com.localtruco.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localtruco.app.i18n.S
import com.localtruco.app.theme.Palette
import com.localtruco.engine.GameFormat
import com.localtruco.engine.GameOptions
import com.localtruco.engine.OptionSpec

/** Dark felt backdrop with a scrollable, centred content column. */
@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFF1B5A3F), Color(0xFF0E3325), Color(0xFF07180F)),
                    radius = 1400f,
                ),
            ),
    ) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    TextButton(onBack) { Text("‹ " + S.back, color = Color.White.copy(alpha = 0.85f)) }
                }
                Spacer(Modifier.weight(1f))
                actions()
            }
            Column(
                Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (title.isNotEmpty()) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Palette.Brass,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                    )
                }
                content()
            }
        }
    }
}

@Composable
fun SectionCard(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.28f))
            .border(1.dp, Palette.Brass.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (title != null) {
            Text(title.uppercase(), color = Palette.Brass, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        }
        content()
    }
}

@Composable
fun LabeledSwitch(label: String, checked: Boolean, enabled: Boolean = true, hint: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Color.White, fontSize = 15.sp)
            if (hint != null) Text(hint, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
        }
        Switch(checked, onChange, enabled = enabled)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FormatPicker(formats: List<GameFormat>, selected: GameFormat, enabled: Boolean, onSelect: (GameFormat) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (f in formats) {
            FilterChip(
                selected = f.id == selected.id,
                onClick = { onSelect(f) },
                enabled = enabled,
                label = { Text(f.displayName, fontWeight = FontWeight.SemiBold) },
            )
        }
    }
}

/** Renders any game's options generically from its [OptionSpec]s. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OptionsEditor(specs: List<OptionSpec>, options: GameOptions, enabled: Boolean, onChange: (key: String, value: String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (spec in specs) {
            when (spec) {
                is OptionSpec.Toggle -> LabeledSwitch(
                    S.optionName(spec.key, spec.displayName), options.bool(spec), enabled,
                ) { onChange(spec.key, it.toString()) }
                is OptionSpec.Choice -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(S.optionName(spec.key, spec.displayName), color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (v in spec.values) {
                            FilterChip(
                                selected = options.int(spec) == v,
                                onClick = { onChange(spec.key, v.toString()) },
                                enabled = enabled,
                                label = { Text("$v") },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Short-lived notice pill. */
@Composable
fun NoticePill(text: String, color: Color = Color(0xE6000000), modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color)
            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        color = Color.White,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

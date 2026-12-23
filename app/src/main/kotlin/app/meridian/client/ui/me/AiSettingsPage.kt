package app.meridian.client.ui.me

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.meridian.client.R
import app.meridian.client.ui.common.Field
import app.meridian.client.ui.common.Icon
import app.meridian.client.ui.player.AiSettings
import app.meridian.client.ui.player.Card
import app.meridian.client.ui.player.Toggle
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

/** The model service and how its translations show. */
internal fun LazyListScope.aiSettings(vm: SettingsViewModel) {
    item { Card { Service(vm) } }
    item {
        val ai = vm.ai
        MochiListSection(header = "翻译") {
            Choice("翻译成", AiSettings.LANGUAGES.map { it.first to it.first }, ai.language) { vm.changeAi(ai.copy(language = it)) }
            Choice("显示", listOf(true to "双语", false to "仅译文"), ai.bilingual) { vm.changeAi(ai.copy(bilingual = it)) }
            Choice("提前翻译", AiSettings.AHEAD.map { it to "$it 分钟" }, ai.aheadMinutes) { vm.changeAi(ai.copy(aheadMinutes = it)) }
            Toggle("自动翻译外语字幕", ai.auto) { vm.changeAi(ai.copy(auto = it)) }
        }
    }
}

@Composable
private fun Service(vm: SettingsViewModel) {
    val ai = vm.ai
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Field(
            "接口地址",
            ai.baseUrl,
            { vm.changeAi(ai.copy(baseUrl = it.trim())) },
            placeholder = "https://api.example.com/v1",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        )
        Field("API Key", vm.apiKey, vm::changeApiKey, secure = true, keyboard = KeyboardOptions(keyboardType = KeyboardType.Password))
        ModelField(vm)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MochiButton(onClick = vm::testAi, enabled = ai.ready && !vm.aiBusy, style = MochiButtonStyle.Tonal) { Text(if (vm.aiBusy) "…" else "测试") }
            vm.aiResult?.let {
                Text(it, style = MochiTheme.textStyles.bodyMedium, color = MochiTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Typed in, or picked from what the service lists. */
@Composable
private fun ModelField(vm: SettingsViewModel) {
    var open by remember { mutableStateOf(false) }
    // Asked for by the arrow; the menu opens when the list arrives.
    var wanted by remember { mutableStateOf(false) }
    LaunchedEffect(vm.models) {
        if (wanted && vm.models.isNotEmpty()) open = true
        wanted = false
    }
    Field(
        "模型",
        vm.ai.model,
        { vm.changeAi(vm.ai.copy(model = it.trim())) },
        keyboard = KeyboardOptions(autoCorrectEnabled = false),
        trailing = {
            MochiIconDropdown(
                expanded = open,
                onExpandedChange = { open = it },
                items = remember(vm.models) { vm.models.map { MochiItem(it) }.toImmutableList() },
                onItemClick = { vm.changeAi(vm.ai.copy(model = vm.models[it])) },
                selectedIndex = vm.models.indexOf(vm.ai.model),
                enabled = vm.ai.baseUrl.isNotBlank() && !vm.aiBusy,
                size = 40.dp,
                onClick = {
                    if (vm.models.isNotEmpty()) {
                        open = true
                    } else {
                        wanted = true
                        vm.loadModels()
                    }
                },
            ) { Icon(painterResource(R.drawable.ic_unfold), contentDescription = "选择模型") }
        },
    )
}

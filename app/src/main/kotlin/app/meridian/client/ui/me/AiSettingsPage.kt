package app.meridian.client.ui.me

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.meridian.client.R
import app.meridian.client.ui.player.AiSettings

/** The model service and how its translations show. */
internal fun LazyListScope.aiSettings(vm: SettingsViewModel) {
    item { Card { Service(vm) } }
    item { SectionTitle("翻译") }
    item {
        val ai = vm.ai
        Group(
            listOf(
                { Choice("翻译成", AiSettings.LANGUAGES.map { it.first to it.first }, ai.language) { vm.changeAi(ai.copy(language = it)) } },
                { Choice("显示", listOf(true to "双语", false to "仅译文"), ai.bilingual) { vm.changeAi(ai.copy(bilingual = it)) } },
                { Choice("提前翻译", AiSettings.AHEAD.map { it to "$it 分钟" }, ai.aheadMinutes) { vm.changeAi(ai.copy(aheadMinutes = it)) } },
                { Toggle("自动翻译外语字幕", ai.auto) { vm.changeAi(ai.copy(auto = it)) } },
            ),
        )
    }
}

@Composable
private fun Service(vm: SettingsViewModel) {
    val ai = vm.ai
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = ai.baseUrl,
            onValueChange = { vm.changeAi(ai.copy(baseUrl = it.trim())) },
            label = { Text("接口地址") },
            placeholder = { Text("https://api.example.com/v1") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = vm.apiKey,
            onValueChange = vm::changeApiKey,
            label = { Text("API Key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        ModelField(vm)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(onClick = vm::testAi, enabled = ai.ready && !vm.aiBusy) { Text(if (vm.aiBusy) "…" else "测试") }
            vm.aiResult?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    Box {
        OutlinedTextField(
            value = vm.ai.model,
            onValueChange = { vm.changeAi(vm.ai.copy(model = it.trim())) },
            label = { Text("模型") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            trailingIcon = {
                IconButton(
                    enabled = vm.ai.baseUrl.isNotBlank() && !vm.aiBusy,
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
            modifier = Modifier.fillMaxWidth(),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            vm.models.forEach {
                DropdownMenuItem(text = { Text(it) }, onClick = {
                    open = false
                    vm.changeAi(vm.ai.copy(model = it))
                })
            }
        }
    }
}

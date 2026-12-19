package app.meridian.client.ui.login

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.AppContainer
import app.meridian.client.api.MeridianException
import app.meridian.client.api.normalizeServerUrl
import app.meridian.client.data.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class LoginViewModel(private val container: AppContainer) : ViewModel() {
    var server by mutableStateOf("")
    var username by mutableStateOf("")
    val password = TextFieldState()
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            container.sessions.lastServer.first()?.let { if (server.isEmpty()) server = it }
        }
    }

    val canSubmit: Boolean
        get() = !busy && server.isNotBlank() && username.isNotBlank() && password.text.isNotEmpty()

    fun submit() {
        if (!canSubmit) return
        val base = normalizeServerUrl(server) ?: run {
            error = "服务器地址无效"
            return
        }
        busy = true
        error = null
        viewModelScope.launch {
            try {
                container.anonymousClient(base).use { client ->
                    val signed = client.login(username.trim(), password.text.toString(), Build.MODEL)
                    container.sessions.save(Session(base, signed.token, signed.user.username))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: MeridianException) {
                error = e.message
            } catch (e: Exception) {
                error = "连不上服务器：${e.message ?: e::class.simpleName}"
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun LoginScreen(container: AppContainer) {
    val vm = viewModel { LoginViewModel(container) }
    Box(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Meridian", style = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = vm.server,
                onValueChange = { vm.server = it },
                label = { Text("服务器地址") },
                placeholder = { Text("192.168.1.2:8080") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.username,
                onValueChange = { vm.username = it },
                label = { Text("用户名") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedSecureTextField(
                state = vm.password,
                label = { Text("密码") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                onKeyboardAction = { vm.submit() },
                modifier = Modifier.fillMaxWidth(),
            )
            vm.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Button(
                onClick = vm::submit,
                enabled = vm.canSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                if (vm.busy) LoadingIndicator(Modifier.height(32.dp)) else Text("登录")
            }
        }
    }
}

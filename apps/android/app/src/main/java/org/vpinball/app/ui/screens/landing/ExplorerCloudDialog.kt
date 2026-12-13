package org.vpinball.app.ui.screens.landing

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.vpinball.app.ExplorerCloudClient
import org.vpinball.app.ExplorerCloudConfig
import org.vpinball.app.ExplorerCloudEntry
import org.vpinball.app.ExplorerCloudLogin
import org.vpinball.app.connectExplorerCloud
import org.vpinball.app.ExplorerCloudStore
import org.vpinball.app.Table
import org.vpinball.app.TableManager

@Composable
fun ExplorerCloudDialog(store: ExplorerCloudStore, onDismiss: () -> Unit, onSourceChanged: (Boolean) -> Unit, onOpen: (Table) -> Unit) {
    val initial = remember { store.load() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var server by remember { mutableStateOf(initial?.server ?: "") }
    var user by remember { mutableStateOf(initial?.username ?: "") }
    var password by remember { mutableStateOf(initial?.password ?: "") }
    var folder by remember { mutableStateOf(initial?.folder ?: "") }
    var configuring by remember { mutableStateOf(initial == null || !store.isEnabled()) }
    var client by remember { mutableStateOf<ExplorerCloudClient?>(null) }
    var directories by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    var entries by remember { mutableStateOf(listOf<ExplorerCloudEntry>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var loginJob by remember { mutableStateOf<Job?>(null) }

    suspend fun completeConnection(config: ExplorerCloudConfig) {
        status = "Checking Nextcloud account and WebDAV..."
        val connected = withContext(Dispatchers.IO) {
            connectExplorerCloud(config).also { store.save(it.config) }
        }
        client = connected.client
        entries = connected.entries
        directories = listOf((config.folder.ifBlank { "Nextcloud Files" }) to connected.client.rootUrl())
        configuring = false
        onSourceChanged(true)
    }

    fun browserLogin() {
        focusManager.clearFocus()
        busy = true; error = ""; status = "Starting browser sign-in..."
        loginJob = scope.launch {
            try {
                val login = ExplorerCloudLogin(server)
                val session = withContext(Dispatchers.IO) { login.start() }
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(session.login)))
                status = "Grant access in your browser, then return to VPX Explorer."
                var authorized: ExplorerCloudConfig? = null
                for (attempt in 0 until 240) {
                    delay(2500)
                    authorized = withContext(Dispatchers.IO) { login.poll(session, folder.trim()) }
                    if (authorized != null) break
                }
                val config = authorized ?: throw IllegalStateException("Browser sign-in timed out. Try again.")
                server = config.server
                user = config.username
                password = config.password
                status = "Checking selected folder..."
                completeConnection(config)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Browser sign-in failed"; configuring = true }
            finally { busy = false; loginJob = null }
        }
    }

    fun browse(next: List<Pair<String, String>>) {
        val current = client ?: return
        busy = true; error = ""; status = "Listing tables..."
        scope.launch {
            try {
                entries = withContext(Dispatchers.IO) { current.list(next.last().second) }
                directories = next
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Unable to list folder" }
            finally { busy = false }
        }
    }
    fun connect() {
        focusManager.clearFocus()
        busy = true; error = ""; status = "Connecting..."
        scope.launch {
            try {
                val config = ExplorerCloudConfig(server.trim(), user.trim(), password.trim(), folder.trim())
                completeConnection(config)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Unable to connect"; configuring = true }
            finally { busy = false }
        }
    }
    LaunchedEffect(Unit) { if (!configuring) connect() }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (configuring) "Nextcloud library" else directories.lastOrNull()?.first ?: "Nextcloud") },
        text = {
            Column(modifier = if (configuring) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
                if (configuring) {
                    Text("Enter the HTTPS server. Sign in with your browser, or use an app password. Leave Folder empty to browse all your files.")
                    OutlinedTextField(server, { server = it }, label = { Text("Server URL") }, singleLine = true)
                    OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true)
                    OutlinedTextField(password, { password = it }, label = { Text("App password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(folder, { folder = it }, label = { Text("Folder (optional)") }, singleLine = true)
                    TextButton(onClick = { browserLogin() }, enabled = !busy && server.isNotBlank()) { Text("Sign in with browser") }
                    TextButton(onClick = { folder = "" }, enabled = !busy && folder.isNotEmpty()) { Text("Browse from Files root") }
                } else {
                    Row {
                        TextButton(onClick = { if (directories.size > 1) browse(directories.dropLast(1)) }, enabled = !busy && directories.size > 1) { Text("Up") }
                        TextButton(onClick = { if (directories.isNotEmpty()) browse(directories) }, enabled = !busy) { Text("Refresh") }
                        TextButton(onClick = { configuring = true }, enabled = !busy) { Text("Settings") }
                    }
                    if (entries.isEmpty() && !busy) Text("No tables or folders found.")
                    LazyColumn(modifier = Modifier.heightIn(max = 330.dp)) {
                        items(entries, key = { it.url }) { entry ->
                            Text(
                                text = (if (entry.directory) "Folder: " else "") + entry.name,
                                modifier = Modifier.fillMaxWidth().clickable(enabled = !busy) {
                                    if (entry.directory) {
                                        browse(directories + (entry.name to entry.url))
                                    } else {
                                        busy = true; error = ""; status = "Downloading ${entry.name}..."
                                        scope.launch {
                                            try {
                                                val config = store.load() ?: throw IllegalStateException("Connect to Nextcloud first")
                                                val table = TableManager.getInstance().openCloudTable(config, entry)
                                                onOpen(table)
                                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                            catch (e: Exception) { error = e.message ?: "Unable to open table" }
                                            finally { busy = false }
                                        }
                                    }
                                }.padding(vertical = 14.dp),
                            )
                        }
                    }
                }
                if (busy) { CircularProgressIndicator(); Text(status) }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                if (loginJob != null) TextButton(onClick = { loginJob?.cancel() }) { Text("Cancel sign-in") }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (configuring) connect() else onDismiss() }, enabled = !busy) {
                Text(if (configuring) "Connect" else "Close")
            }
        },
        dismissButton = {
            TextButton(onClick = { store.disable(); onSourceChanged(false); onDismiss() }, enabled = !busy) { Text("Use Downloads") }
        },
    )
}

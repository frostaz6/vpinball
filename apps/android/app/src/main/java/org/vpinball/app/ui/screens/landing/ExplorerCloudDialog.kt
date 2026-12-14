package org.vpinball.app.ui.screens.landing

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.lazy.rememberLazyListState
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.vpinball.app.R
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
    var query by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(directories) { query = ""; listState.scrollToItem(0) }

    fun breadcrumbs(root: String, target: String, name: String): List<Pair<String, String>> {
        val base = root.toHttpUrl()
        val end = target.toHttpUrl()
        val prefix = base.pathSegments.dropLastWhile { it.isEmpty() }
        val all = end.pathSegments.dropLastWhile { it.isEmpty() }
        require(end.scheme == base.scheme && end.host == base.host && end.port == base.port &&
            all.take(prefix.size) == prefix) { "Saved folder is outside library" }
        val result = mutableListOf(name to root)
        var current = base
        for (segment in all.drop(prefix.size)) {
            current = current.newBuilder().addPathSegment(segment).addPathSegment("").build()
            result.add(segment to current.toString())
        }
        return result
    }

    suspend fun completeConnection(config: ExplorerCloudConfig) {
        status = "Checking Nextcloud account and WebDAV..."
        val connected = withContext(Dispatchers.IO) {
            connectExplorerCloud(config).also { store.save(it.config) }
        }
        client = connected.client
        val rootUrl = connected.client.rootUrl()
        val rootName = config.folder.ifBlank { "Files" }
        entries = connected.entries
        directories = listOf(rootName to rootUrl)
        val last = store.lastFolder(rootUrl)
        if (last != null && last != rootUrl) {
            try {
                val previous = breadcrumbs(rootUrl, last, rootName)
                entries = withContext(Dispatchers.IO) { connected.client.list(previous.last().second) }
                directories = previous
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { store.rememberFolder(rootUrl, rootUrl) }
        }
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
                store.rememberFolder(current.rootUrl(), next.last().second)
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

    fun openEntry(entry: ExplorerCloudEntry) {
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
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = !busy),
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().imePadding().padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            val panelHeight = minOf(maxHeight, 720.dp)
            Surface(
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().height(panelHeight),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 0.dp,
                shadowElevation = 12.dp,
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)) {
                            Icon(painterResource(R.drawable.ic_explorer_cloud), null,
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(10.dp).size(24.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (configuring) "Connect Nextcloud" else "Nextcloud library",
                                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Text(if (configuring) "Private cloud connection" else "Browse and open tables on demand",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = onDismiss, enabled = !busy) {
                            Icon(painterResource(R.drawable.img_sf_xmark), "Close library", modifier = Modifier.size(18.dp))
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (configuring) {
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("Connect securely through your browser or enter a Nextcloud app password.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedTextField(server, { server = it }, label = { Text("Server URL") }, singleLine = true,
                                enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
                            OutlinedTextField(folder, { folder = it }, label = { Text("Table folder (optional)") }, singleLine = true,
                                enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
                            Button(onClick = { browserLogin() }, enabled = !busy && server.isNotBlank(),
                                modifier = Modifier.fillMaxWidth()) { Text("Sign in with browser") }
                            HorizontalDivider()
                            Text("Manual sign-in", style = MaterialTheme.typography.titleSmall)
                            OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true,
                                enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
                            OutlinedTextField(password, { password = it }, label = { Text("App password") }, singleLine = true,
                                visualTransformation = PasswordVisualTransformation(), enabled = !busy,
                                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
                            Text("Leave the folder blank to browse Files.", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = { if (directories.size > 1) browse(directories.dropLast(1)) },
                                enabled = !busy && directories.size > 1) {
                                Icon(painterResource(R.drawable.ic_explorer_up), "Parent folder", modifier = Modifier.size(22.dp))
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                                Text(directories.lastOrNull()?.first ?: "Files", style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(directories.joinToString(" / ") { it.first }, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { if (directories.isNotEmpty()) browse(directories) }, enabled = !busy) {
                                Icon(painterResource(R.drawable.ic_explorer_refresh), "Refresh folder", modifier = Modifier.size(21.dp))
                            }
                            IconButton(onClick = { configuring = true }, enabled = !busy) {
                                Icon(painterResource(R.drawable.img_sf_gearshape), "Connection settings", modifier = Modifier.size(21.dp))
                            }
                        }
                        OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                            placeholder = { Text("Find in this folder") }, singleLine = true, enabled = !busy,
                            leadingIcon = { Icon(painterResource(R.drawable.img_sf_magnifyingglass), null, modifier = Modifier.size(18.dp)) },
                            shape = RoundedCornerShape(16.dp))
                        val shown = entries.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
                        Text("${shown.count { it.directory }} folders  ·  ${shown.count { !it.directory }} tables",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        if (shown.isEmpty() && !busy) {
                            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                Text(if (query.isBlank()) "No supported tables in this folder" else "No matching files",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), state = listState) {
                                items(shown, key = { it.url }) { entry ->
                                    Row(
                                        Modifier.fillMaxWidth().clickable(enabled = !busy) { openEntry(entry) }
                                            .padding(horizontal = 20.dp, vertical = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                            Icon(painterResource(if (entry.directory) R.drawable.ic_explorer_folder else R.drawable.img_sf_doc),
                                                null, tint = if (entry.directory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(10.dp).size(21.dp))
                                        }
                                        Spacer(Modifier.width(13.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(entry.name, style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            val detail = if (entry.directory) "Folder" else {
                                                val ext = entry.name.substringAfterLast('.', "VPX").uppercase()
                                                if (entry.size > 0) "$ext · " + android.text.format.Formatter.formatShortFileSize(context, entry.size) else ext
                                            }
                                            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Icon(painterResource(R.drawable.img_sf_chevron_right), null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                                    }
                                    HorizontalDivider(modifier = Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                                }
                            }
                        }
                    }

                    if (busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                    }
                    if (error.isNotEmpty()) {
                        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Text(error, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.heightIn(max = 116.dp).verticalScroll(rememberScrollState()).padding(12.dp))
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { store.disable(); onSourceChanged(false); onDismiss() }, enabled = !busy) {
                            Text("Downloads")
                        }
                        Spacer(Modifier.weight(1f))
                        if (loginJob != null) {
                            TextButton(onClick = { loginJob?.cancel() }) { Text("Cancel sign-in") }
                        } else if (configuring) {
                            Button(onClick = { connect() }, enabled = !busy && server.isNotBlank() && user.isNotBlank() && password.isNotBlank()) {
                                Text("Connect")
                            }
                        } else {
                            OutlinedButton(onClick = onDismiss, enabled = !busy) { Text("Done") }
                        }
                    }
                }
            }
        }
    }
}

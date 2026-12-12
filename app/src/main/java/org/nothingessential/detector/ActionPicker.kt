// SPDX-License-Identifier: GPL-3.0-only
package org.nothingessential.detector

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionPicker(gesture: GestureType, selected: ButtonAction, close: () -> Unit, choose: (ButtonAction) -> Unit) {
    var apps by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )) {
        if (apps) AppList({ apps = false }, choose)
        else Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(gesture.label, Modifier.padding(start = 12.dp, bottom = 16.dp), style = MaterialTheme.typography.headlineSmall)
            for ((action, label) in listOf(ButtonAction.None to "Do nothing",
                ButtonAction.Torch to "Flashlight", ButtonAction.Camera to "Camera")) {
                Row(Modifier.fillMaxWidth().selectable(selected == action, role = Role.RadioButton) { choose(action) }
                    .padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    RadioButton(selected == action, onClick = null)
                }
            }
            Row(Modifier.fillMaxWidth().clickable { apps = true }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Open app", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            }
        }
    }
}

@Composable
private fun AppList(back: () -> Unit, choose: (ButtonAction) -> Unit) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val apps by produceState<List<LauncherEntry>?>(null, context) {
        value = withContext(Dispatchers.IO) { context.launchers() }
    }
    Column(Modifier.fillMaxHeight(0.86f).padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to actions") }
            Text("Open app", style = MaterialTheme.typography.headlineSmall)
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp),
            label = { Text("Search apps") }, singleLine = true, shape = MaterialTheme.shapes.extraLarge)
        val matches = apps?.filter {
            it.label.contains(query.trim(), true) || it.component.packageName.contains(query.trim(), true)
        }
        when {
            matches == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            matches.isEmpty() -> Text("No apps found")
            else -> LazyColumn {
                items(matches, key = { it.component.flattenToString() }) { app ->
                    val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, app.component) {
                        value = withContext(Dispatchers.IO) {
                            runCatching { context.packageManager.getActivityIcon(app.component).toBitmap(112, 112).asImageBitmap() }.getOrNull()
                        }
                    }
                    Row(Modifier.fillMaxWidth().clickable { choose(ButtonAction.App(app.component)) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Box(Modifier.size(36.dp)) { icon?.let { Image(it, null, Modifier.fillMaxSize()) } }
                        Text(app.label, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

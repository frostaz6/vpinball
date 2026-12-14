package org.vpinball.app.ui.screens.landing

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import org.vpinball.app.R
import org.vpinball.app.ui.screens.common.CircleButtonSize
import org.vpinball.app.ui.screens.common.CircleIconButton
import org.vpinball.app.ui.screens.common.glassPill

val BottomBarHeight = CircleButtonSize
val TopBarHeight = 56.dp
val BottomBarPadding = 16.dp

@Composable
fun LandingTopBar(
    hazeState: HazeState,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    sourceLabel: String = "Downloads",
    onSource: () -> Unit = {},
    viewOptions: @Composable () -> Unit,
) {
    // The center is a weighted slot, so no controls can overlap at compact widths.
    Row(
        modifier = modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = BottomBarPadding).height(TopBarHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleIconButton(hazeState = hazeState, iconRes = R.drawable.img_sf_gearshape, contentDescription = "Settings", onClick = onSettings)
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "VPX Explorer",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.clickable(onClick = onSource).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(if (sourceLabel == "Nextcloud") R.drawable.ic_explorer_cloud else R.drawable.ic_explorer_folder),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(sourceLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                Spacer(Modifier.width(4.dp))
                Icon(painterResource(R.drawable.img_sf_chevron_right), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(10.dp))
            }
        }
        Box { viewOptions() }
    }
}

@Composable
fun LandingBottomBar(
    hazeState: HazeState,
    showSearch: Boolean,
    searchActive: Boolean,
    onSearchActiveChange: (Boolean) -> Unit,
    searchTextFieldState: TextFieldState,
    searchText: String,
    focusManager: FocusManager,
    onFiles: () -> Unit,
    onBlankTable: () -> Unit,
    onExampleTable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showImportMenu by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val expanded = showSearch && searchActive

    LaunchedEffect(expanded) {
        if (expanded) {
            focusRequester.requestFocus()
        }
    }

    val container = Color.Transparent
    val content = MaterialTheme.colorScheme.onSurface
    val hint = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = BottomBarPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (expanded) {
            TextField(
                state = searchTextFieldState,
                leadingIcon = {
                    Icon(
                        painter = painterResource(id = R.drawable.img_sf_magnifyingglass),
                        contentDescription = "Search",
                        tint = hint,
                        modifier = Modifier.size(18.dp),
                    )
                },
                placeholder = { Text(text = "Search Tables", color = hint) },
                trailingIcon = {
                    if (searchText.isNotEmpty()) {
                        IconButton(onClick = { searchTextFieldState.clearText() }) {
                            Icon(
                                painter = painterResource(id = R.drawable.img_sf_xmark_circle_fill),
                                contentDescription = "Clear Search",
                                tint = hint,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                contentPadding = PaddingValues(start = 0.dp, top = 7.dp, end = 0.dp, bottom = 5.dp),
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = CircleShape,
                colors =
                    TextFieldDefaults.colors(
                        cursorColor = MaterialTheme.colorScheme.primary,
                        selectionColors =
                            TextSelectionColors(
                                handleColor = MaterialTheme.colorScheme.primary,
                                backgroundColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                            ),
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                        focusedContainerColor = container,
                        unfocusedContainerColor = container,
                        disabledContainerColor = container,
                        focusedTextColor = content,
                        unfocusedTextColor = content,
                        disabledTextColor = content,
                    ),
                onKeyboardAction = { focusManager.clearFocus() },
                keyboardOptions = KeyboardOptions.Default.copy(imeAction = ImeAction.Search),
                modifier = Modifier.weight(1f).height(BottomBarHeight).glassPill(hazeState).focusRequester(focusRequester),
            )

            Spacer(modifier = Modifier.width(12.dp))

            CircleIconButton(hazeState = hazeState, iconRes = R.drawable.img_sf_xmark, contentDescription = "Cancel Search") {
                searchTextFieldState.clearText()
                focusManager.clearFocus()
                onSearchActiveChange(false)
            }
        } else {
            if (showSearch) {
                CircleIconButton(hazeState = hazeState, iconRes = R.drawable.img_sf_magnifyingglass, contentDescription = "Search") {
                    onSearchActiveChange(true)
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Box {
                CircleIconButton(hazeState = hazeState, iconRes = R.drawable.img_sf_plus, contentDescription = "Import Table") {
                    showImportMenu = true
                }

                ImportTableDropdownMenu(
                    expanded = showImportMenu,
                    onDismissRequest = { showImportMenu = false },
                    onFiles = {
                        showImportMenu = false
                        onFiles()
                    },
                    onBlankTable = {
                        showImportMenu = false
                        onBlankTable()
                    },
                    onExampleTable = {
                        showImportMenu = false
                        onExampleTable()
                    },
                )
            }
        }
    }
}

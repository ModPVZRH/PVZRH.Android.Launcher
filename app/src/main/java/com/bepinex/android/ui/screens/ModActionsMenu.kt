package com.bepinex.android.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.bepinex.android.R

@Composable
internal fun ModActionsMenu(
    name: String,
    editLabel: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean = true,
    onSetCategory: (() -> Unit)? = null
) {
    var expanded by remember(name, enabled) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, enabled = enabled) {
            Icon(Icons.Filled.MoreHoriz, stringResource(R.string.more_actions_for, name),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!expanded) return@Box
        DropdownMenu(expanded = true, onDismissRequest = { expanded = false }) {
            if (onSetCategory != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.modpack_mod_category_set)) },
                    leadingIcon = { Icon(Icons.Outlined.Category, null) },
                    onClick = { expanded = false; onSetCategory() }
                )
            }
            DropdownMenuItem(
                text = { Text(editLabel) },
                leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                onClick = { expanded = false; onEdit() }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { expanded = false; onDelete() }
            )
        }
    }
}

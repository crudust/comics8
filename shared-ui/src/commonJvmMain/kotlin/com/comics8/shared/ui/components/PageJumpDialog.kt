package com.comics8.shared.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.comics8.shared.ui.theme.LocalStrings

@Composable
fun PageJumpDialog(
    current: Int,
    last: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val strings = LocalStrings.current
    var text by remember { mutableStateOf(current.toString()) }
    val maxPage = last.coerceAtLeast(1)
    val focus = LocalFocusManager.current

    fun submit() {
        val target = text.toIntOrNull()?.coerceIn(1, maxPage) ?: return
        focus.clearFocus()
        onConfirm(target)
        onDismiss()
    }

    AppDialog(
        onDismissRequest = onDismiss,
        title = strings.titlePageJumpRange(maxPage),
        confirmButton = {
            AppPrimaryButton(
                onClick = { submit() },
                enabled = text.toIntOrNull() != null,
            ) {
                Text(strings.actionJump)
            }
        },
        dismissButton = {
            AppSecondaryButton(onClick = onDismiss) {
                Text(strings.actionCancel)
            }
        },
    ) {
        Column {
            AppOutlinedTextField(
                value = text,
                onValueChange = { input ->
                    if (input.isEmpty() || input.all { it.isDigit() }) {
                        text = input.take(5)
                    }
                },
                label = { Text(strings.labelJumpTargetPage) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

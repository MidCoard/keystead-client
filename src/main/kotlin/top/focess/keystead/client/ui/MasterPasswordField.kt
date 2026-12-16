package top.focess.keystead.client.ui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.awaitCancellation

private val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun MasterPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
    keyboardActions: KeyboardActions? = null,
) {
    val field: @Composable () -> Unit = {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = if (keyboardActions == null) ImeAction.Default else ImeAction.Done,
            ),
            keyboardActions = keyboardActions ?: KeyboardActions.Default,
            isError = isError,
            supportingText = supportingText,
            modifier = modifier,
        )
    }
    if (windows) {
        // Keep the native IME session closed for this field only. Hardware keys and
        // paste still go through Compose, including Unicode in existing vault passwords.
        InterceptPlatformTextInput(interceptor = { _, _ -> awaitCancellation() }, content = field)
    } else {
        field()
    }
}

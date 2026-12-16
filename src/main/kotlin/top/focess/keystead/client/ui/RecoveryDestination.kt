package top.focess.keystead.client.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import top.focess.keystead.client.i18n.LocalStrings

internal enum class RecoveryMethod {
    PORTABLE_BACKUP,
    SERVER,
}

internal object RecoveryHubPresentation {
    val methods: List<RecoveryMethod> =
        listOf(RecoveryMethod.PORTABLE_BACKUP, RecoveryMethod.SERVER)
    val defaultMethod: RecoveryMethod = RecoveryMethod.PORTABLE_BACKUP
}

@Composable
internal fun RecoveryHub(
    method: RecoveryMethod,
    onMethodChange: (RecoveryMethod) -> Unit,
    portableBackupContent: @Composable () -> Unit,
    serverRestoreContent: @Composable () -> Unit,
) {
    val strings = LocalStrings.current
    DestinationCard {
        DestinationHeading(KeysteadDestination.RECOVERY)
        Text(
            strings.recoveryHubIntro,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        ChoiceBar(RecoveryHubPresentation.methods, method, onMethodChange) {
            when (it) {
                RecoveryMethod.PORTABLE_BACKUP -> strings.recoverFromBackup
                RecoveryMethod.SERVER -> strings.recoverFromServer
            }
        }
    }
    when (method) {
        RecoveryMethod.PORTABLE_BACKUP -> portableBackupContent()
        RecoveryMethod.SERVER -> serverRestoreContent()
    }
}

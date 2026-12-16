package top.focess.keystead.client.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import top.focess.keystead.client.BackupFormModel
import top.focess.keystead.client.BackupRestoreSelection
import top.focess.keystead.client.i18n.LocalStrings

@Composable
internal fun BackupPanel(
    busy: Boolean = false,
    vaultOpen: Boolean,
    backupPassword: String,
    onBackupPasswordChange: (String) -> Unit,
    backupPasswordConfirmation: String,
    onBackupPasswordConfirmationChange: (String) -> Unit,
    onExportBackup: () -> Unit,
) {
    val strings = LocalStrings.current
    val passwordsMatch =
        backupPasswordConfirmation.isEmpty() || backupPassword == backupPasswordConfirmation
    val exportReady =
        BackupFormModel.canExport(vaultOpen, backupPassword, backupPasswordConfirmation)
    DestinationCard {
        DestinationHeading(KeysteadDestination.BACKUP)
        ActionProgress(busy)
        Text(
            strings.fullBackupIntro,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
            Text(
                strings.createPortableBackupHelp,
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!vaultOpen) {
            Text(
                strings.openVaultToCreateBackup,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
                fontWeight = FontWeight.SemiBold,
            )
        }
        OutlinedTextField(
            value = backupPassword,
            onValueChange = onBackupPasswordChange,
            label = { Text(strings.backupPassword) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = backupPasswordConfirmation,
            onValueChange = onBackupPasswordConfirmationChange,
            label = { Text(strings.confirmBackupPassword) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            isError = !passwordsMatch,
            supportingText =
                if (!passwordsMatch) {
                    { Text(strings.backupPasswordsDoNotMatch) }
                } else {
                    null
                },
            keyboardOptions = SubmitKeyboardOptions,
            keyboardActions = submitKeyboardActions(exportReady && !busy, onExportBackup),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = onExportBackup,
            enabled = exportReady && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(strings.exportBackup)
        }
    }
}

@Composable
internal fun PortableBackupRestorePanel(
    busy: Boolean = false,
    backupPassword: String,
    onBackupPasswordChange: (String) -> Unit,
    backupPasswordConfirmation: String,
    onBackupPasswordConfirmationChange: (String) -> Unit,
    newMasterPassphrase: String,
    onNewMasterPassphraseChange: (String) -> Unit,
    newMasterPassphraseConfirmation: String,
    onNewMasterPassphraseConfirmationChange: (String) -> Unit,
    restoreSelection: BackupRestoreSelection,
    onChooseBackupSource: () -> Unit,
    onChooseRestoreTarget: () -> Unit,
    onReviewRestore: () -> Unit,
) {
    val strings = LocalStrings.current
    val backupPasswordsMatch =
        backupPasswordConfirmation.isEmpty() || backupPassword == backupPasswordConfirmation
    val masterPassphrasesMatch =
        newMasterPassphraseConfirmation.isEmpty() ||
            newMasterPassphrase == newMasterPassphraseConfirmation
    val reviewReady =
        BackupFormModel.canReviewRestore(
            restoreSelection,
            backupPassword,
            backupPasswordConfirmation,
            newMasterPassphrase,
            newMasterPassphraseConfirmation,
        )

    DestinationCard {
        SectionHeader(strings.restorePortableBackup)
        ActionProgress(busy)
        Text(
            strings.restorePortableBackupHelp,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = restoreSelection.source?.toString().orEmpty(),
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                label = { Text(strings.backupSourceFile) },
                isError = restoreSelection.source != null && !restoreSelection.sourceReady,
                supportingText =
                    if (restoreSelection.source != null && !restoreSelection.sourceReady) {
                        { Text(strings.backupSourceInvalid) }
                    } else {
                        null
                    },
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = onChooseBackupSource) {
                Text(strings.chooseBackupSource)
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = restoreSelection.target?.toString().orEmpty(),
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                label = { Text(strings.restoreTargetVault) },
                isError = restoreSelection.target != null && !restoreSelection.targetReady,
                supportingText =
                    if (restoreSelection.target != null && !restoreSelection.targetReady) {
                        { Text(strings.restoreTargetMustBeNew) }
                    } else {
                        null
                    },
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = onChooseRestoreTarget) {
                Text(strings.chooseRestoreTarget)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            FlowRow(
                maxItemsInEachRow = if (maxWidth >= 600.dp) 2 else 1,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = backupPassword,
                    onValueChange = onBackupPasswordChange,
                    label = { Text(strings.backupPassword) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = backupPasswordConfirmation,
                    onValueChange = onBackupPasswordConfirmationChange,
                    label = { Text(strings.confirmBackupPassword) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    isError = !backupPasswordsMatch,
                    supportingText =
                        if (!backupPasswordsMatch) {
                            { Text(strings.backupPasswordsDoNotMatch) }
                        } else {
                            null
                        },
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = newMasterPassphrase,
                    onValueChange = onNewMasterPassphraseChange,
                    label = { Text(strings.newVaultMasterPassphrase) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = newMasterPassphraseConfirmation,
                    onValueChange = onNewMasterPassphraseConfirmationChange,
                    label = { Text(strings.confirmNewVaultMasterPassphrase) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    isError = !masterPassphrasesMatch,
                    supportingText =
                        if (!masterPassphrasesMatch) {
                            { Text(strings.masterPassphrasesDoNotMatch) }
                        } else {
                            null
                        },
                    keyboardOptions = SubmitKeyboardOptions,
                    keyboardActions = submitKeyboardActions(reviewReady && !busy, onReviewRestore),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Button(
            onClick = onReviewRestore,
            enabled = reviewReady && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(strings.reviewBackupRestore)
        }
    }
}

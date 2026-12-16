package top.focess.keystead.client

internal data class SettingsPresentation(
    val vaultOpen: Boolean,
    val canDeleteVaultFile: Boolean,
) {
    companion object {
        fun derive(
            vaultOpen: Boolean,
            vaultFileExists: Boolean,
        ): SettingsPresentation =
            SettingsPresentation(
                vaultOpen = vaultOpen,
                canDeleteVaultFile = vaultOpen && vaultFileExists,
            )
    }
}

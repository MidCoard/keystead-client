package top.focess.keystead.client

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.MessageDigest
import java.time.LocalDate
import top.focess.keystead.memory.Wipe
import top.focess.keystead.model.SecretType

internal enum class HealthFilter { ALL, EXPOSED, WEAK, REUSED, EXPIRING }

internal data class LocalPasswordHealth(
    val weak: Set<String>,
    val reused: Set<String>,
    val incomplete: Boolean,
) {
    companion object {
        fun scan(session: LocalVaultSession, ids: Set<String>): LocalPasswordHealth {
            val weak = mutableSetOf<String>()
            val reused = mutableSetOf<String>()
            val seen = mutableMapOf<ByteBuffer, String>()
            val digest = MessageDigest.getInstance("SHA-256")
            var incomplete = false
            try {
                for (id in ids) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    try {
                        session.withPassword(id) { value ->
                            val chars = CharBuffer.wrap(value)
                            if (PasswordStrengthEvaluator.evaluate(chars) == PasswordStrength.WEAK) weak += id
                            // Compare within this scan only. Neither passwords nor digests enter UI state.
                            for (c in value) {
                                digest.update((c.code ushr 8).toByte())
                                digest.update(c.code.toByte())
                            }
                            val key = ByteBuffer.wrap(digest.digest())
                            val other = seen.putIfAbsent(key, id)
                            if (other != null) {
                                Wipe.wipe(key.array())
                                reused += other
                                reused += id
                            }
                        }
                    } catch (error: InterruptedException) {
                        throw error
                    } catch (_: Exception) {
                        incomplete = true
                    }
                }
            } finally {
                seen.keys.forEach { Wipe.wipe(it.array()) }
            }
            return LocalPasswordHealth(weak, reused, incomplete)
        }
    }
}

internal data class PasswordHealth(
    val exposed: Set<String>,
    val weak: Set<String>,
    val reused: Set<String>,
    val expiring: Set<String>,
    val checking: Boolean,
    val incomplete: Boolean,
) {
    val affected = exposed + weak + reused + expiring

    fun ids(filter: HealthFilter): Set<String> = when (filter) {
        HealthFilter.ALL -> affected
        HealthFilter.EXPOSED -> exposed
        HealthFilter.WEAK -> weak
        HealthFilter.REUSED -> reused
        HealthFilter.EXPIRING -> expiring
    }

    companion object {
        fun summarize(
            secrets: List<SecretListItem>,
            exposed: Set<String>,
            local: LocalPasswordHealth?,
            auditFailures: Int?,
            today: LocalDate,
        ): PasswordHealth {
            val expiring = secrets.filter {
                it.type == SecretType.LOGIN_PASSWORD.name &&
                    SecretExpiry.state(it.expiry, today)?.status?.let { status -> status != SecretExpiryStatus.ACTIVE } == true
            }.mapTo(mutableSetOf()) { it.id }
            return PasswordHealth(
                exposed, local?.weak.orEmpty(), local?.reused.orEmpty(), expiring,
                checking = auditFailures == null,
                incomplete = local?.incomplete == true || (auditFailures ?: 0) > 0,
            )
        }
    }
}

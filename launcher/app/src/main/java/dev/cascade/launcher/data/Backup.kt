package dev.cascade.launcher.data

import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The settings as a file the user can keep, locked with their password. The normal settings file
 * can't be used for this: its key never leaves this phone.
 *
 * Layout: [magic:8][salt:16][iv:12][AES-256-GCM ciphertext + tag]; the key comes from the password
 * through PBKDF2. Magic and salt are authenticated too, so any changed byte is noticed.
 */
internal object Backup {
    private val MAGIC = "CASCADE1".toByteArray()
    private const val SALT = 16
    private const val IV = 12
    private const val ITERATIONS = 310_000
    const val MIN_PASSWORD = 8
    const val MAX_BYTES = 4 * 1024 * 1024

    class WrongPassword : Exception()
    class NotABackup : Exception()

    fun lock(settings: LauncherSettings, password: CharArray): ByteArray {
        require(password.size >= MIN_PASSWORD)
        val random = SecureRandom()
        val salt = ByteArray(SALT).also(random::nextBytes)
        val iv = ByteArray(IV).also(random::nextBytes)
        val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, iv)
        return MAGIC + salt + iv + cipher.doFinal(encodeSettings(settings).toString().toByteArray())
    }

    /** @throws NotABackup for any other file, @throws WrongPassword also if the file was altered. */
    fun unlock(file: ByteArray, password: CharArray): LauncherSettings {
        val head = MAGIC.size + SALT + IV
        if (file.size <= head || !file.copyOf(MAGIC.size).contentEquals(MAGIC)) throw NotABackup()
        val salt = file.copyOfRange(MAGIC.size, MAGIC.size + SALT)
        val iv = file.copyOfRange(MAGIC.size + SALT, head)
        val plain = try {
            cipher(Cipher.DECRYPT_MODE, password, salt, iv).doFinal(file, head, file.size - head)
        } catch (_: GeneralSecurityException) {
            throw WrongPassword()
        }
        return decodeSettings(JSONObject(String(plain)))
    }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(MAGIC + salt)
        }
    }
}

/**
 * [backup] taken over on this phone. Widgets stay as they are here (their numbers mean nothing on
 * another phone), so does a running focus round. Hidden apps are only ever added: otherwise a
 * prepared file would reveal them without fingerprint.
 */
internal fun LauncherSettings.restoredFrom(backup: LauncherSettings): LauncherSettings = backup.copy(
    widgets = widgets,
    widgetHeights = widgetHeights,
    quickWidget = quickWidget,
    todayWidget = todayWidget,
    focusUntil = focusUntil,
    focusSession = focusSession,
    setupHidden = setupHidden,
    hidden = hidden + backup.hidden,
)

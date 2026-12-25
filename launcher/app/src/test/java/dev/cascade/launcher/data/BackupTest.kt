package dev.cascade.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupTest {
    @get:Rule val dir = TemporaryFolder()

    private val settings = LauncherSettings(
        favorites = listOf("a", "folder:1"), folders = listOf(Folder("1", "Büro", listOf("b"))),
        hidden = setOf("secret.app"), font = FontStyle.SERIF, usageLimits = mapOf("a" to 30),
    )
    private fun pw(s: String = "waldspaziergang") = s.toCharArray()

    @Test fun comesBackTheSame() = assertEquals(settings, Backup.unlock(Backup.lock(settings, pw()), pw()))

    @Test fun nothingReadableInTheFile() = assertFalse(String(Backup.lock(settings, pw()), Charsets.ISO_8859_1).contains("secret"))

    @Test fun wrongPassword() {
        val file = Backup.lock(settings, pw())
        assertThrows(Backup.WrongPassword::class.java) { Backup.unlock(file, pw("waldspaziergang!")) }
    }

    @Test fun anyChangedByteIsNoticed() {
        val file = Backup.lock(settings, pw())
        for (at in listOf(8, 24, 40, file.size - 1)) { // salt, iv, content, tag
            val altered = file.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            assertThrows(Backup.WrongPassword::class.java) { Backup.unlock(altered, pw()) }
        }
    }

    @Test fun otherFilesAreRefused() {
        for (other in listOf(ByteArray(0), "CASCADE1".toByteArray(), ByteArray(5000) { it.toByte() })) {
            assertThrows(Backup.NotABackup::class.java) { Backup.unlock(other, pw()) }
        }
    }

    @Test fun thisPhonesWidgetsAndHiddenAppsStay() {
        val here = LauncherSettings(widgets = listOf(7), widgetHeights = mapOf(7 to 200), quickWidget = 8, todayWidget = 9, hidden = setOf("mine"), favorites = listOf("x"))
        val now = here.restoredFrom(settings.copy(widgets = listOf(99), quickWidget = 98))
        assertEquals(listOf(7), now.widgets)
        assertEquals(mapOf(7 to 200), now.widgetHeights)
        assertEquals(8 to 9, now.quickWidget to now.todayWidget)
        assertEquals(setOf("mine", "secret.app"), now.hidden)
        assertEquals(settings.favorites, now.favorites)
        assertEquals(FontStyle.SERIF, now.font)
    }

    @Test fun appListIsRememberedEncrypted() {
        val file = dir.newFile()
        val flip: (ByteArray) -> ByteArray = { b -> ByteArray(b.size) { (b[it].toInt() xor 0x5A).toByte() } }
        val apps = listOf(AppListCache.Saved("com.a/.Main", "Büro", 0), AppListCache.Saved("com.b/.Main", "Zoo", 10))
        AppListCache(file, flip, flip).write(apps)
        assertEquals(apps, AppListCache(file, flip, flip).read())
        assertFalse(file.readText().contains("com.a"))
    }

    @Test fun aBrokenAppListIsIgnored() {
        val file = dir.newFile().apply { writeText("nonsense") }
        assertNull(AppListCache(file, { it }, { it }).read())
        assertNull(AppListCache(file, { it }, { error("key is gone") }).read())
        assertNull(AppListCache(java.io.File(dir.root, "missing"), { it }, { it }).read())
    }
}

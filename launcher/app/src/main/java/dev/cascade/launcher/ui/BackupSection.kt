package dev.cascade.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.CrashLog
import dev.cascade.launcher.R
import dev.cascade.launcher.data.Backup

private enum class BackupStep { SAVE, LOAD }

/** Settings → Info: keep everything in a file, or take it over from one. */
internal fun LazyListScope.backupItems(actions: LauncherActions) {
    item(key = "backup") {
        var step by remember { mutableStateOf<BackupStep?>(null) }
        var password by remember { mutableStateOf("") }
        var again by remember { mutableStateOf("") }
        var visible by remember { mutableStateOf(false) }
        fun close() { step = null; password = ""; again = ""; visible = false }

        SheetGroup(stringResource(R.string.backup_title)) {
            BodyText(stringResource(R.string.backup_help))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(stringResource(R.string.backup_save), selected = step == BackupStep.SAVE) {
                    if (step == BackupStep.SAVE) close() else { close(); step = BackupStep.SAVE }
                }
                Pill(stringResource(R.string.backup_load), selected = step == BackupStep.LOAD) {
                    if (step == BackupStep.LOAD) close() else { close(); step = BackupStep.LOAD }
                }
            }
            step?.let { s ->
                PasswordField(password, stringResource(R.string.backup_password), visible) { password = it }
                if (s == BackupStep.SAVE) PasswordField(again, stringResource(R.string.backup_password_again), visible) { again = it }
                BodyText(
                    when {
                        s == BackupStep.LOAD -> stringResource(R.string.backup_load_note)
                        again.isNotEmpty() && again != password -> stringResource(R.string.backup_password_differs)
                        else -> stringResource(R.string.backup_save_note, Backup.MIN_PASSWORD)
                    },
                    Modifier.padding(top = 8.dp),
                )
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val ready = password.length >= Backup.MIN_PASSWORD && (s == BackupStep.LOAD || again == password)
                    Pill(stringResource(if (s == BackupStep.SAVE) R.string.backup_choose_place else R.string.backup_choose_file), selected = ready, enabled = ready) {
                        val chosen = password
                        close()
                        if (s == BackupStep.SAVE) actions.saveBackup(chosen) else actions.loadBackup(chosen)
                    }
                    Pill(stringResource(if (visible) R.string.password_hide else R.string.password_show)) { visible = !visible }
                }
            }
        }
    }
}

@Composable
private fun PasswordField(value: String, hint: String, visible: Boolean, onChange: (String) -> Unit) {
    Box(
        Modifier.padding(top = 12.dp).fillMaxWidth()
            .background(Ink.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 13.dp),
    ) {
        if (value.isEmpty()) Text(hint, style = TextStyle(color = Dim, fontSize = 16.sp))
        BasicTextField(
            value = value,
            onValueChange = { onChange(it.take(128)) },
            singleLine = true,
            textStyle = TextStyle(color = Ink, fontSize = 16.sp).themed(),
            cursorBrush = SolidColor(Accent),
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            // Tells the keyboard not to learn it.
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        )
    }
}

/** Settings → Info: what was written down when Cascade last crashed. */
internal fun LazyListScope.crashItems() {
    item(key = "crashes") {
        val context = LocalContext.current
        val log = remember { runCatching { CrashLog(context) }.getOrNull() }
        var entries by remember { mutableStateOf(log?.entries().orEmpty()) }
        SheetGroup(stringResource(R.string.crash_title)) {
            val last = if (entries.isEmpty()) null else log?.lastTime()
            BodyText(if (last == null) stringResource(R.string.crash_none) else stringResource(R.string.crash_last, last))
            if (last != null) {
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(stringResource(R.string.perf_share)) { shareText(context, entries.joinToString("\n\n")) }
                    Pill(stringResource(R.string.crash_clear)) { log?.clear(); entries = emptyList() }
                }
            }
        }
    }
}

internal fun shareText(context: android.content.Context, text: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
    context.startActivity(android.content.Intent.createChooser(send, null))
}

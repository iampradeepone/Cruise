package app.cruise.drivelog

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which of the backup sheets is open on the Settings page. */
sealed interface DataSheet {
    data object Backup : DataSheet
    /** [then] is where to go once the password is saved. */
    data class Password(val changing: Boolean, val then: DataSheet?) : DataSheet
    data object Restore : DataSheet
    data class Unlock(val uri: Uri) : DataSheet
}

@Composable
fun DataSheets(sheet: DataSheet?, db: DriveDb, onSheet: (DataSheet?) -> Unit) {
    when (sheet) {
        null -> Unit
        DataSheet.Backup -> BackupSheet(onSheet)
        is DataSheet.Password -> PasswordSheet(sheet.changing, { onSheet(null) }) { onSheet(sheet.then) }
        DataSheet.Restore -> RestoreSheet(onSheet)
        is DataSheet.Unlock -> UnlockSheet(sheet.uri, db, onSheet)
    }
}

/* ---------- Back up ---------- */

/**
 * How backing up is set up: nightly or not, the folder, the password, and the backups kept,
 * each checked when it was made. The button makes one now, or asks for what is missing first.
 */
@Composable
private fun BackupSheet(onSheet: (DataSheet?) -> Unit) {
    val context = LocalContext.current
    val setup by Backups.setup(context).collectAsState()
    val scope = rememberCoroutineScope()
    val say = rememberSay()
    val words = Words(context)
    var making by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var kept by remember { mutableStateOf<List<KeptBackup>?>(null) }
    LaunchedEffect(setup.folder, tick) { kept = withContext(Dispatchers.IO) { Backups.kept(context) } }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runCatching {
            Backups.setFolder(context, uri)
            Backups.schedule(context)
        }.onFailure { say(words.s(R.string.backup_folder_refused), null, null, null) }
    }
    Sheet(
        stringResource(R.string.backup), onDismiss = { onSheet(null) },
        button = stringResource(
            when {
                setup.folder == null -> R.string.backup_choose_folder
                !setup.hasPassword -> R.string.backup_set_password
                else -> R.string.backup_now
            }
        ),
        busy = making,
        onButton = {
            when {
                setup.folder == null -> pickFolder.launch(null)
                !setup.hasPassword -> onSheet(DataSheet.Password(changing = false, then = DataSheet.Backup))
                making -> Unit
                else -> scope.launch {
                    making = true
                    val said = try {
                        val n = withContext(Dispatchers.IO) { Backups.make(context) }
                        words.p(R.plurals.backup_done, n, n)
                    } catch (e: Exception) {
                        words.s(R.string.backup_failed, words.problem(e))
                    }
                    making = false
                    tick++
                    say(said, null, null, null)
                }
            }
        },
        head = { Tag(stringResource(if (setup.ready) R.string.backup_protected else R.string.backup_not_set_up), good = setup.ready) },
    ) {
        Group {
            ListRow(
                stringResource(R.string.backup_nightly),
                Modifier.toggleable(setup.nightly && setup.ready, enabled = setup.ready, role = Role.Switch) { Backups.setNightly(context, it) }
                    .alpha(if (setup.ready) 1f else 0.5f),
                detail = stringResource(if (setup.ready) R.string.backup_nightly_detail else R.string.backup_nightly_needs),
                maxLines = Int.MAX_VALUE,
            ) { Toggle(setup.nightly && setup.ready) }
            Rule(Space.Card)
            ListRow(
                stringResource(R.string.backup_saved_to), icon = R.drawable.ic_folder,
                detail = setup.folder?.let(Backups::folderName) ?: stringResource(R.string.backup_no_folder),
                maxLines = Int.MAX_VALUE, onClick = { pickFolder.launch(setup.folder) },
            ) { RowAction(stringResource(if (setup.folder == null) R.string.choose else R.string.change)) }
            Rule(Space.Card)
            ListRow(
                stringResource(R.string.backup_password), icon = R.drawable.ic_lock,
                detail = stringResource(if (setup.hasPassword) R.string.backup_password_set else R.string.backup_password_none),
                maxLines = Int.MAX_VALUE,
                onClick = { onSheet(DataSheet.Password(changing = setup.hasPassword, then = DataSheet.Backup)) },
            ) { RowAction(stringResource(if (setup.hasPassword) R.string.change else R.string.set)) }
        }
        setup.lastProblem?.let { Problem(stringResource(R.string.backup_last_failed, it)) }
        if (setup.folder != null) Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            Row(Modifier.padding(horizontal = Space.x1), verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(stringResource(R.string.backup_kept), Modifier.weight(1f))
                kept?.let { Muted(stringResource(R.string.backup_kept_count, it.size.coerceAtMost(Backups.KEEP), Backups.KEEP)) }
            }
            val list = kept
            when {
                list == null -> Working(C.muted, Modifier.padding(Space.x2))
                list.isEmpty() -> Muted(stringResource(R.string.backup_kept_none), Modifier.padding(horizontal = Space.x1))
                else -> list.take(Backups.KEEP).forEachIndexed { i, k -> KeptRow(k, newest = i == 0, checked = true) }
            }
        }
    }
}

/** One kept backup: the day in a tile, when, what it holds and how big, and that it passed its check. */
@Composable
private fun KeptRow(k: KeptBackup, newest: Boolean, checked: Boolean, onClick: (() -> Unit)? = null) {
    val at = k.header?.madeAt ?: k.madeAt
    val date = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).dayOfMonth
    Row(
        Modifier.fillMaxWidth().clip(Corner.M).then(
            if (onClick != null) Modifier.background(C.bg).clickable(role = Role.Button, onClick = onClick) else Modifier.border(1.5.dp, C.line, Corner.M)
        ).heightIn(min = 64.dp).padding(horizontal = Space.x3, vertical = Space.x2),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        Box(
            Modifier.size(40.dp).background(if (newest) Highway.copy(alpha = 0.3f) else C.raised, Corner.S), contentAlignment = Alignment.Center,
        ) { Text("$date", style = Type.Brand.copy(fontSize = Type.Body.fontSize), color = C.text) }
        // With large text the mark goes under the details, so they keep the width they need.
        val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > LARGE_TEXT
        val mark = @Composable {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Ico(R.drawable.ic_check, IconSize.Small, C.good)
                Text(stringResource(R.string.backup_checked), style = Type.LabelStrong, color = C.good)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${day(at)}, ${time(at).replace(' ', '\u00A0')}", style = Type.BodyStrong, color = C.text)
            Muted(holds(k))
            if (checked && large) mark()
        }
        if (!checked) Ico(R.drawable.ic_next, IconSize.Small, C.muted) else if (!large) mark()
    }
}

@Composable
private fun holds(k: KeptBackup): String = listOfNotNull(
    k.header?.let { androidx.compose.ui.res.pluralStringResource(R.plurals.drives, it.drives, it.drives) },
    k.header?.vehicles?.takeIf { it > 0 }?.let { androidx.compose.ui.res.pluralStringResource(R.plurals.vehicles, it, it) },
    size(k.bytes).takeIf { k.bytes > 0 },
).joinToString(SEP) { it.replace(' ', '\u00A0') }

/** A file's size, as "1.8 MB" or "640 KB". */
fun size(bytes: Long): String = when {
    bytes >= 1_000_000 -> String.format(Locale.getDefault(), "%.1f MB", bytes / 1_000_000.0)
    else -> "${(bytes / 1000).coerceAtLeast(1)} KB"
}

/* ---------- The password ---------- */

/**
 * Sets the password every backup is locked with. Typed twice, with how strong it looks and a
 * plain warning that it cannot be reset, which the driver confirms before it is saved.
 */
@Composable
private fun PasswordSheet(changing: Boolean, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    var first by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var noted by remember { mutableStateOf(false) }
    var tried by remember { mutableStateOf(false) }
    val strength = Vault.strength(first)
    val matches = first == again
    Sheet(
        stringResource(R.string.password_title), onDismiss = onDismiss, button = stringResource(R.string.password_save),
        onButton = { close ->
            tried = true
            if (strength > 0 && matches && noted) {
                Backups.setPassword(context, first)
                Backups.schedule(context)
                close()
                onSaved()
            }
        },
    ) {
        Muted(stringResource(R.string.password_text), style = Type.Body)
        Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            Field(
                stringResource(R.string.backup_password), first, secret = true, max = 64, focus = true,
                error = if (tried && strength == 0) androidx.compose.ui.res.pluralStringResource(R.plurals.password_short, Vault.MIN_LENGTH, Vault.MIN_LENGTH) else null,
            ) { first = it }
            if (first.isNotEmpty()) Strength(strength, common = Vault.guessable(first))
        }
        Field(
            stringResource(R.string.password_again), again, secret = true, max = 64,
            error = if ((tried || again.length >= first.length) && again.isNotEmpty() && !matches || tried && again.isEmpty()) stringResource(R.string.password_differs) else null,
            trailing = if (again.isNotEmpty() && matches) ({ Ico(R.drawable.ic_check, IconSize.Regular, C.good) }) else null,
        ) { again = it }
        Warning(stringResource(R.string.password_warning_title), stringResource(if (changing) R.string.password_warning_change else R.string.password_warning))
        Row(
            Modifier.fillMaxWidth().clip(Corner.M).toggleable(noted, role = Role.Checkbox) { noted = it }.heightIn(min = Height.Touch),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
        ) {
            Box(
                Modifier.size(24.dp).then(if (noted) Modifier.background(Ink, RoundedCornerShape(6.dp)) else Modifier.border(2.dp, if (tried) C.warn else C.muted, RoundedCornerShape(6.dp))),
                contentAlignment = Alignment.Center,
            ) { if (noted) Ico(R.drawable.ic_check, IconSize.Small, Highway) }
            Text(stringResource(R.string.password_noted), style = Type.Body, color = if (tried && !noted) C.warn else C.text)
        }
    }
}

/** Four bars, filled as far as the password is strong, and a word for it. */
@Composable
private fun Strength(level: Int, common: Boolean = false) {
    val color = when (level) {
        0, 1 -> C.warn
        2 -> Highway
        else -> C.good
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
        repeat(4) { i -> Box(Modifier.weight(1f).height(4.dp).background(if (i < level.coerceAtLeast(1)) color else C.line, CircleShape)) }
    }
    Text(
        stringResource(
            when (level) {
                0 -> R.string.password_too_short
                1 -> if (common) R.string.password_common else R.string.password_weak
                2 -> R.string.password_fair
                3 -> R.string.password_good
                else -> R.string.password_strong
            }
        ),
        style = Type.LabelStrong, color = color,
    )
}

/* ---------- Restore ---------- */

/**
 * What restoring does, the backups in the backup folder to pick from, another file to pick, and
 * plainly which files Restore opens.
 */
@Composable
private fun RestoreSheet(onSheet: (DataSheet?) -> Unit) {
    val context = LocalContext.current
    val setup by Backups.setup(context).collectAsState()
    var kept by remember { mutableStateOf<List<KeptBackup>?>(null) }
    LaunchedEffect(setup.folder) { kept = withContext(Dispatchers.IO) { Backups.kept(context) } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onSheet(DataSheet.Unlock(uri)) }
    Sheet(stringResource(R.string.restore), onDismiss = { onSheet(null) }) {
        Muted(stringResource(R.string.restore_text), style = Type.Body)
        val list = kept.orEmpty()
        if (setup.folder != null && list.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            Row(Modifier.padding(horizontal = Space.x1), verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(stringResource(R.string.restore_in_folder), Modifier.weight(1f))
                Muted(Backups.folderName(setup.folder!!), maxLines = 1)
            }
            list.forEachIndexed { i, k -> KeptRow(k, newest = i == 0, checked = false) { onSheet(DataSheet.Unlock(k.uri)) } }
        }
        Button(stringResource(R.string.restore_pick), kind = Kind.Second, icon = R.drawable.ic_folder) { pick.launch(arrayOf("*/*")) }
        Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            SectionLabel(stringResource(R.string.restore_opens))
            Column(Modifier.fillMaxWidth().clip(Corner.L).border(1.5.dp, C.line, Corner.L)) {
                FileKind(".${Vault.EXTENSION}", stringResource(R.string.restore_opens_cruise_title), stringResource(R.string.restore_opens_cruise), main = true)
                Rule()
                FileKind("GPX", null, stringResource(R.string.restore_opens_not), main = false)
            }
        }
    }
}

/** A kind of file Restore does or does not open, with its extension as a tag. */
@Composable
private fun FileKind(tag: String, title: String?, text: String, main: Boolean) = Row(
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = Space.x4, vertical = Space.x3),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
) {
    Text(
        tag,
        Modifier.widthIn(min = 64.dp).then(
            if (main) Modifier.background(Highway, RoundedCornerShape(8.dp)) else Modifier.border(1.5.dp, C.muted, RoundedCornerShape(8.dp))
        ).padding(horizontal = Space.x2, vertical = 2.dp),
        style = Type.Brand.copy(fontSize = Type.Body.fontSize, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
        color = if (main) Ink else C.muted,
    )
    Column(Modifier.weight(1f)) {
        if (title != null) Text(title, style = Type.LabelStrong, color = C.text)
        Text(text, style = Type.Label, color = if (main) C.text else C.muted)
    }
}

/**
 * Before anything is added: what the backup holds, read from its plain header, and its password,
 * filled in with this phone's when there is one. A wrong password says so under the field.
 */
@Composable
private fun UnlockSheet(uri: Uri, db: DriveDb, onSheet: (DataSheet?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val say = rememberSay()
    val words = Words(context)
    // Null while reading; a problem when it is not a backup this app can open.
    var header by remember { mutableStateOf<Vault.Header?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var bytes by remember { mutableLongStateOf(0L) }
    var password by remember { mutableStateOf(Backups.password(context)?.let { String(it) } ?: "") }
    var wrong by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(uri) {
        withContext(Dispatchers.IO) {
            try {
                bytes = sizeOf(context, uri)
                header = (context.contentResolver.openInputStream(uri) ?: throw IOException("open")).use { Vault.header(it) }
            } catch (e: Exception) {
                problem = words.problem(e)
            }
        }
    }
    val h = header
    Sheet(
        stringResource(if (problem != null) R.string.restore_cant_title else R.string.restore_confirm_title), onDismiss = { onSheet(null) },
        button = stringResource(if (problem != null) R.string.restore_pick else R.string.restore_unlock),
        busy = busy || (h == null && problem == null),
        onButton = { close ->
            if (problem != null) onSheet(DataSheet.Restore)
            else if (h != null && !busy) scope.launch {
                busy = true
                wrong = false
                try {
                    val said = restoreLocked(context, db, uri, password.toCharArray(), words)
                    close()
                    onSheet(null)
                    say(said, null, null, null)
                } catch (e: WrongPassword) {
                    wrong = true
                } catch (e: Exception) {
                    problem = words.problem(e)
                }
                busy = false
            }
        },
    ) {
        problem?.let { Problem(it) }
        if (h != null && problem == null) {
            Column(
                Modifier.fillMaxWidth().clip(Corner.L).background(Ink).semantics(mergeDescendants = true) {}.padding(Space.x4),
                verticalArrangement = Arrangement.spacedBy(Space.x3),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    Ico(R.drawable.ic_lock, IconSize.Small, Highway)
                    Text(stringResource(R.string.restore_locked), Modifier.weight(1f), style = Type.Label, color = Color(0xFFC3CBD0))
                    if (bytes > 0) Text(size(bytes), style = Type.Label, color = Color(0xFFC3CBD0))
                }
                Text("${day(h.madeAt)}, ${time(h.madeAt)}", style = Type.Heading, color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x4)) {
                    Count(h.drives, R.string.count_drives, Modifier.weight(1f))
                    Count(h.vehicles, R.string.count_vehicles, Modifier.weight(1f))
                    Count(h.places, R.string.count_places, Modifier.weight(1f))
                }
            }
            Field(
                stringResource(R.string.backup_password), password, secret = true, max = 64,
                note = stringResource(R.string.restore_password_note),
                error = if (wrong) stringResource(R.string.restore_wrong_password) else null,
            ) {
                password = it
                wrong = false
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                Ico(R.drawable.ic_check, IconSize.Small, C.good)
                Muted(stringResource(R.string.restore_skips))
            }
        }
    }
}

@Composable
private fun Count(n: Int, label: Int, modifier: Modifier) = Column(modifier) {
    Text("$n", style = Type.Brand.copy(fontSize = Type.Title.fontSize, lineHeight = Type.Title.fontSize), color = Color.White)
    Text(stringResource(label), style = Type.Label, color = Color(0xFFC3CBD0))
}

private fun sizeOf(context: Context, uri: Uri): Long = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L
}.getOrDefault(0L)

/** Unlocks a `.cruise` backup and adds what is new in it. Throws [WrongPassword]. */
private suspend fun restoreLocked(context: Context, db: DriveDb, uri: Uri, password: CharArray, words: Words): String {
    val added = withContext(Dispatchers.IO) {
        try {
            (context.contentResolver.openInputStream(uri) ?: throw IOException("open")).use { input ->
                db.restore(Vault.open(input, password)) { id, bytes -> Photos.file(context, id).writeBytes(bytes) }
            }
        } finally {
            password.fill(' ')
        }
    }
    val parts = listOfNotNull(
        words.p(R.plurals.drives, added.drives, added.drives).takeIf { added.drives > 0 },
        words.p(R.plurals.vehicles, added.vehicles, added.vehicles).takeIf { added.vehicles > 0 },
        words.p(R.plurals.places, added.places, added.places).takeIf { added.places > 0 },
    )
    return if (parts.isEmpty()) words.s(R.string.restore_nothing_new) else words.s(R.string.restore_added, parts.joinToString(", "))
}

/* ---------- Small parts ---------- */

/** Rows grouped on the sheet, on the page's own ground so they stand out from the sheet. */
@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(Corner.L).background(C.bg), content = content)

@Composable
private fun RowAction(text: String) = Text(text, style = Type.LabelStrong, color = C.link)

@Composable
private fun Tag(text: String, good: Boolean) = Text(
    text,
    Modifier.background(if (good) C.good.copy(alpha = 0.14f) else C.raised, CircleShape).padding(horizontal = Space.x3, vertical = Space.x1),
    style = Type.LabelStrong, color = if (good) C.good else C.muted,
)

/** Something that went wrong, in the warning colour. */
@Composable
private fun Problem(text: String) = Row(
    Modifier.fillMaxWidth().clip(Corner.M).background(C.warn.copy(alpha = 0.1f)).semantics(mergeDescendants = true) {}.padding(Space.x3),
    horizontalArrangement = Arrangement.spacedBy(Space.x3), verticalAlignment = Alignment.CenterVertically,
) {
    Ico(R.drawable.ic_alert, IconSize.Regular, C.warn)
    Text(text, Modifier.weight(1f), style = Type.Label, color = C.text)
}

/** A plain warning on the highway yellow wash. */
@Composable
private fun Warning(title: String, text: String) {
    val dark = LocalDark.current
    Row(
        Modifier.fillMaxWidth().clip(Corner.M).background(if (dark) Highway.copy(alpha = 0.12f) else Color(0xFFFFF3C4))
            .semantics(mergeDescendants = true) {}.padding(Space.x3),
        horizontalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        Ico(R.drawable.ic_shield, IconSize.Regular, if (dark) Highway else Color(0xFF7A5800))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Type.LabelStrong, color = C.text)
            Text(text, style = Type.Label, color = if (dark) C.muted else Color(0xFF3D3418))
        }
    }
}

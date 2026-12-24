package app.cruise.drivelog

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** About Cruise: the version, what it keeps where, the map's credit and the open-source notices. */
@Composable
fun AboutScreen() {
    val nav = LocalNav.current
    val context = LocalContext.current
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.about), onBack = { nav.back() })
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = Space.Edge, end = Space.Edge, bottom = Space.Section).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Space.Gap),
        ) {
            // The mark, the name in the brand's face, the version as a small tag and the promise.
            Column(
                Modifier.fillMaxWidth().padding(top = Space.x4, bottom = Space.x6), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Logo(80)
                Spacer(Modifier.height(Space.x4))
                Text(stringResource(R.string.app_name), style = Type.Brand.copy(fontSize = 34.sp, lineHeight = 36.sp), modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(Space.x2))
                Text(
                    stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    Modifier.background(C.raised, CircleShape).padding(horizontal = Space.x3, vertical = Space.x1),
                    style = Type.LabelStrong, color = C.text,
                )
                Spacer(Modifier.height(Space.x3))
                Muted(stringResource(R.string.about_tagline), style = Type.Body, align = TextAlign.Center)
            }
            Card(padding = 0.dp) {
                ListRow(
                    stringResource(R.string.about_private), icon = R.drawable.ic_shield, detail = stringResource(R.string.about_private_text),
                    maxLines = Int.MAX_VALUE,
                )
                Rule(Space.Card)
                ListRow(
                    stringResource(R.string.about_map), icon = R.drawable.ic_map, detail = stringResource(R.string.about_map_text),
                    maxLines = Int.MAX_VALUE, onClick = { open(OSM_COPYRIGHT) }, onClickLabel = stringResource(R.string.map_credit_licence),
                ) { RowValue() }
            }
            Spacer(Modifier.height(Space.x2))
            Column(verticalArrangement = Arrangement.spacedBy(Space.x1)) {
                SectionLabel(stringResource(R.string.notices))
                Muted(stringResource(R.string.notices_text), Modifier.padding(horizontal = Space.x1))
            }
            Card(padding = 0.dp) {
                Notice.entries.forEachIndexed { i, n ->
                    if (i > 0) Rule(Space.Card)
                    ListRow(
                        n.title, detail = n.licence, maxLines = Int.MAX_VALUE,
                        onClick = { if (n.files.isEmpty() && n.link != null) open(n.link) else nav.go(Screen.Notice(n.name)) },
                        onClickLabel = stringResource(if (n.files.isEmpty()) R.string.notice_open_site else R.string.notice_open),
                    ) { RowValue() }
                }
            }
        }
    }
}

/**
 * One licence, in full, as a document on a card: the name and licence at the head, then the text
 * with its headings, numbered clauses and bullets set apart, and its web addresses as links.
 */
@Composable
fun NoticeScreen(name: String) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val notice = Notice.of(name)
    val parts by produceState<List<LicencePart>?>(null, notice) {
        value = withContext(Dispatchers.IO) {
            notice?.files.orEmpty().flatMap { f ->
                runCatching { context.assets.open("licenses/$f").bufferedReader().use { licenceParts(it.readText()) } }
                    .getOrDefault(emptyList())
            }
        }
    }
    val list = parts.orEmpty()
    Column(Modifier.fillMaxSize()) {
        // The name can be long, so it heads the text, where it can wrap, rather than sitting in the bar.
        TopBar(null, onBack = { nav.back() })
        SelectionContainer {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = Space.Edge, end = Space.Edge,
                    bottom = Space.Section + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
            ) {
                item(key = "head") {
                    Column(Modifier.padding(start = Space.x1, end = Space.x1, bottom = Space.x6), verticalArrangement = Arrangement.spacedBy(Space.x3)) {
                        Title(notice?.title ?: stringResource(R.string.notices), maxLines = 4)
                        if (notice != null) Text(
                            notice.licence,
                            Modifier.background(if (LocalDark.current) Highway.copy(alpha = 0.16f) else Color(0xFFFFF3C4), CircleShape)
                                .padding(horizontal = Space.x3, vertical = Space.x1),
                            style = Type.LabelStrong, color = C.text,
                        )
                        notice?.covers?.let { Muted(it) }
                    }
                }
                itemsIndexed(list, key = { i, _ -> i }) { i, p ->
                    // Each part is a slice of one card: the first rounds its top, the last its bottom.
                    val r = 24.dp
                    val shape = RoundedCornerShape(
                        topStart = if (i == 0) r else 0.dp, topEnd = if (i == 0) r else 0.dp,
                        bottomStart = if (i == list.lastIndex) r else 0.dp, bottomEnd = if (i == list.lastIndex) r else 0.dp,
                    )
                    Box(
                        Modifier.fillMaxWidth().background(C.card, shape).padding(
                            start = Space.Card, end = Space.Card,
                            top = if (i == 0) Space.Card else 0.dp, bottom = if (i == list.lastIndex) Space.Card else Space.x3,
                        ),
                    ) { LicenceBlock(p, first = i == 0) }
                }
            }
        }
    }
}

/** One part of a licence text. */
@Composable
private fun LicenceBlock(p: LicencePart, first: Boolean) {
    val link = C.link
    when (p.kind) {
        LicencePart.Kind.Heading -> Text(
            headingText(p.text), Modifier.padding(top = if (first) 0.dp else Space.x3).semantics { heading() },
            style = Type.BodyStrong, color = C.text,
        )
        LicencePart.Kind.Rule -> Box(Modifier.padding(vertical = Space.x2).fillMaxWidth().height(1.dp).background(C.line))
        LicencePart.Kind.Item -> Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
            Text(p.mark, Modifier.widthIn(min = 22.dp), style = Type.LabelStrong, color = C.muted)
            Text(linked(p.text, link), Modifier.weight(1f), style = Type.Label.copy(lineHeight = 21.sp), color = C.text)
        }
        LicencePart.Kind.Text -> Text(linked(p.text, link), style = Type.Label.copy(lineHeight = 21.sp), color = C.text)
    }
}

/** The text with each web address as a link that opens in the browser. */
private fun linked(text: String, color: Color) = buildAnnotatedString {
    var at = 0
    URL.findAll(text).forEach { m ->
        val url = m.value.trimEnd('.', ',', ';', ':')
        append(text.substring(at, m.range.first))
        withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline)))) { append(url) }
        at = m.range.first + url.length
    }
    append(text.substring(at))
}

private val URL = Regex("""https?://[^\s)>\]]+""")

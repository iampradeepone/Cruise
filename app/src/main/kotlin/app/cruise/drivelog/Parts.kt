package app.cruise.drivelog

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.sp

import androidx.compose.foundation.text.TextAutoSize

import androidx.compose.foundation.text.BasicText

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/* ---------- Text ---------- */

@Composable
fun Title(text: String, modifier: Modifier = Modifier, maxLines: Int = 2) = Text(
    text, modifier.semantics { heading() }, style = Type.Title, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)

@Composable
fun Heading(text: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current, maxLines: Int = 2) = Text(
    text, modifier.semantics { heading() }, style = Type.Heading, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, style: TextStyle = Type.Label, maxLines: Int = Int.MAX_VALUE, align: TextAlign? = null) = Text(
    text, modifier, color = C.muted, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = align,
)

/**
 * A figure in the condensed face. Its size is in dp, so big numbers keep their place on
 * screen when the phone's text size is turned up.
 */
@Composable
fun Num(text: String, size: Dp, modifier: Modifier = Modifier, color: Color = LocalContentColor.current, bold: Boolean = false) {
    val sp = with(LocalDensity.current) { size.toSp() }
    Text(
        text, modifier, color = color, maxLines = 1, softWrap = false,
        style = TextStyle(
            fontFamily = Barlow, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
            fontSize = sp, lineHeight = sp, fontFeatureSettings = "tnum",
        ),
    )
}

/**
 * A list figure's size grown with the text size, up to half as big again: beside words that grow
 * to 200 %, a figure that stays put reads as the smallest thing in the row.
 */
@Composable
fun grown(size: Dp): Dp = size * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)

/** A number and its unit on one baseline: 18.4 km. */
@Composable
fun Figure(
    value: String, unit: String, size: Dp, modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current, unitColor: Color = C.muted, spoken: String? = null,
    unitSize: Dp = maxOf(14.dp, size * 0.45f),
) = Row(
    modifier.then(if (spoken != null) Modifier.semantics(mergeDescendants = true) { contentDescription = spoken } else Modifier),
    horizontalArrangement = Arrangement.spacedBy(size * 0.1f),
) {
    Num(value, size, Modifier.alignByBaseline(), color)
    if (unit.isNotEmpty()) Num(unit, unitSize, Modifier.alignByBaseline(), unitColor)
}

/** A small label above a figure, as on a dashboard. */
@Composable
fun Stat(label: String, value: String, unit: String = "", modifier: Modifier = Modifier, size: Dp = NumSize.Stat) = Column(
    modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(Space.x1),
) {
    // Three of these share a row, so a long label shrinks to fit rather than run into the next.
    // A fixed line height, so a shrunk label does not lift its figure above its neighbours'.
    FitText(label, C.muted, Type.Label, Modifier.height(with(LocalDensity.current) { Type.Label.lineHeight.toDp() }))
    Figure(value, unit, size)
}

/** A quiet heading for a group of cards. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(start = Space.x1).semantics { heading() }, color = C.muted, style = Type.LabelStrong,
)

/* ---------- Icons ---------- */

@Composable
fun Ico(id: Int, size: Dp = IconSize.Regular, tint: Color = LocalContentColor.current, label: String? = null) =
    Icon(painterResource(id), label, Modifier.size(size), tint)

/** An icon on a small tile, at the start of a row. */
@Composable
fun IconTile(icon: Int, tint: Color = LocalContentColor.current, back: Color = C.raised) = Box(
    Modifier.size(40.dp).background(back, Corner.S), contentAlignment = Alignment.Center,
) { Ico(icon, IconSize.Regular, tint) }

/* ---------- Touch ---------- */

/** Pressed things shrink a little, quickly, and spring back. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val reduce = LocalReduceMotion.current
    val k by animateFloatAsState(if (pressed && !reduce) 0.97f else 1f, Motion.press(reduce), label = "press")
    return graphicsLayer { scaleX = k; scaleY = k }
}

/** A tap without the grey flash. */
fun Modifier.tap(onTap: () -> Unit): Modifier =
    clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onTap)

@Composable
fun rememberHaptics(): (HapticFeedbackType) -> Unit {
    val h = LocalHapticFeedback.current
    return remember(h) { { type -> h.performHapticFeedback(type) } }
}

/* ---------- Surfaces ---------- */

@Composable
fun Card(
    modifier: Modifier = Modifier,
    padding: Dp = Space.Card,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    /** A wash of colour over the card, as for something overdue. */
    tint: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Column(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.pressScale(source) else Modifier)
            .raised()
            .then(if (tint != null) Modifier.background(tint, Corner.L) else Modifier)
            .then(if (onClick != null) Modifier.clickable(source, null, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** A thin rule between rows in a card, starting where the text does. */
@Composable
fun Rule(inset: Dp = 68.dp) = Box(Modifier.padding(start = inset).fillMaxWidth().height(1.dp).background(C.line))

/**
 * The one list row: icon, title, a line of detail, and something at the end.
 * Rows in a card sit at the card's edges, so the card is given no padding.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    detail: String? = null,
    detailColor: Color = C.muted,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    /** Lines for the title and the detail each; a row of prose can take [Int.MAX_VALUE]. */
    maxLines: Int = 2,
    end: (@Composable () -> Unit)? = null,
) = Row(
    modifier.fillMaxWidth()
        .then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, onClick = onClick) else Modifier)
        .heightIn(min = 64.dp).padding(horizontal = Space.Card, vertical = Space.x3),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
) {
    // Two lines each normally. With large text the words matter more than the row's height, and
    // the icon steps aside so a long word is not broken in two.
    val big = LocalDensity.current.fontScale > LARGE_TEXT
    val lines = if (big) Int.MAX_VALUE else maxLines
    if (icon != null && !big) IconTile(icon)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = Type.BodyStrong, maxLines = lines, overflow = TextOverflow.Ellipsis)
        // The detail may take a line more than the title: on a narrow phone it is the part that wraps.
        if (detail != null) Text(detail, style = Type.Label, color = detailColor, maxLines = if (lines == Int.MAX_VALUE) lines else lines + 1, overflow = TextOverflow.Ellipsis)
    }
    end?.invoke()
}

/** The value and arrow at the end of a row that opens something. */
@Composable
fun RowValue(value: String = "") = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
    if (value.isNotEmpty()) Muted(value, maxLines = 1)
    Ico(R.drawable.ic_next, IconSize.Small, C.muted)
}

/* ---------- Bars ---------- */

/**
 * The one top bar. Tabs show a large title; other screens add a back button. Over a map the bar
 * shows only its buttons, on round tiles.
 */
@Composable
fun TopBar(
    title: String?,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) = Row(
    modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(horizontal = Space.Edge),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
) {
    if (onBack != null) RoundButton(R.drawable.ic_back, stringResource(R.string.back), onClick = onBack)
    if (title != null) Title(title, Modifier.weight(1f), maxLines = 1) else Spacer(Modifier.weight(1f))
    actions()
}

@Composable
fun RoundButton(icon: Int, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier.size(Height.Touch).graphicsLayer { alpha = if (enabled) 1f else 0.35f }.pressScale(source).raised(CircleShape)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Ico(icon) }
}

/* ---------- Buttons ---------- */

enum class Kind { Main, Second, Quiet, Danger }

/**
 * The one button. [busy] shows that work is under way and ignores further presses, so nothing
 * is done twice.
 */
@Composable
fun Button(
    text: String,
    modifier: Modifier = Modifier,
    kind: Kind = Kind.Main,
    height: Dp = Height.Button,
    icon: Int? = null,
    busy: Boolean = false,
    fill: Boolean = true,
    onClick: () -> Unit,
) {
    val back = when (kind) {
        Kind.Main -> Highway
        Kind.Second -> C.raised
        Kind.Quiet -> Color.Transparent
        Kind.Danger -> C.warn.copy(alpha = 0.14f)
    }
    val ink = when (kind) {
        Kind.Main -> Ink
        Kind.Second -> C.text
        Kind.Quiet -> C.link
        Kind.Danger -> C.warn
    }
    val source = remember { MutableInteractionSource() }
    Box(
        modifier.then(if (fill) Modifier.fillMaxWidth() else Modifier.widthIn(min = 120.dp)).height(height)
            .pressScale(source).clip(Corner.M).background(back)
            .clickable(source, null, enabled = !busy, role = Role.Button, onClick = onClick)
            .semantics { if (busy) disabled() }
            .padding(horizontal = Space.x4),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
            if (busy) Working(ink) else if (icon != null) Ico(icon, IconSize.Regular, ink)
            FitText(text, ink, Type.Button)
        }
    }
}

/**
 * One line that shrinks to fit rather than being cut off, for labels that sit in a fixed space,
 * such as buttons and tabs at a large font size. It never gets smaller than it is at the normal
 * font size, so a large-font setting can only make it bigger.
 */
@Composable
fun FitText(text: String, color: Color, style: TextStyle, modifier: Modifier = Modifier) {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BasicText(
        text, modifier, style = style.copy(color = color), maxLines = 1, overflow = TextOverflow.Ellipsis,
        // Down to the usual size, and a little under it on a narrow phone at the usual size.
        autoSize = TextAutoSize.StepBased(minFontSize = (style.fontSize.value * 0.8f / scale).sp, maxFontSize = style.fontSize, stepSize = 0.25.sp),
    )
}

/** Three dots that breathe, for work under way. */
@Composable
fun Working(color: Color, modifier: Modifier = Modifier) {
    val reduce = LocalReduceMotion.current
    val t = rememberInfiniteTransition(label = "working")
    val phase by t.animateFloat(0f, 3f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "dots")
    Row(modifier.size(IconSize.Regular), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val on = !reduce && phase.toInt() == i
            Box(Modifier.size(5.dp).background(color.copy(alpha = if (on) 1f else 0.35f), CircleShape))
        }
    }
}

/* ---------- Choices ---------- */

@Composable
fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, icon: Int? = null, onClick: () -> Unit) {
    val reduce = LocalReduceMotion.current
    val back by animateColorAsState(if (on) Highway else C.raised, Motion.change(reduce), label = "chip")
    val ink = if (on) Ink else C.text
    val source = remember { MutableInteractionSource() }
    Box(
        modifier.heightIn(min = Height.Touch).pressScale(source)
            .selectable(on, source, null, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.height(40.dp).background(back, Corner.Full).padding(horizontal = Space.x4),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) Ico(icon, IconSize.Small, ink)
            Text(text, color = ink, style = Type.LabelStrong, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
        }
    }
}

/** A row of choices, one of them picked. The marker slides to the new one. */
@Composable
fun <T> Choices(all: List<T>, picked: T, label: @Composable (T) -> String, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    val reduce = LocalReduceMotion.current
    val index = all.indexOf(picked).coerceAtLeast(0)
    val at by animateFloatAsState(index.toFloat(), Motion.spring(reduce), label = "choice")
    val marker = C.card
    val dark = C.dark
    Row(
        // Each option keeps the full 48 dp a finger needs, inside the 4 dp edge.
        modifier.fillMaxWidth().height(Height.Touch + Space.x1 * 2).background(C.raised, Corner.M).padding(Space.x1)
            .drawBehind {
                val w = size.width / all.size
                val r = CornerRadius(12.dp.toPx())
                drawRoundRect(marker, topLeft = androidx.compose.ui.geometry.Offset(w * at, 0f), size = androidx.compose.ui.geometry.Size(w, size.height), cornerRadius = r)
                if (!dark) drawRoundRect(Color(0x14000000), topLeft = androidx.compose.ui.geometry.Offset(w * at, 0f), size = androidx.compose.ui.geometry.Size(w, size.height), cornerRadius = r, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            },
    ) {
        all.forEach { item ->
            Box(
                Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(12.dp))
                    .selectable(item == picked, role = Role.RadioButton) { onPick(item) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(item), color = if (item == picked) C.text else C.muted, style = Type.LabelStrong, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = Space.x1),
                )
            }
        }
    }
}

@Composable
fun Toggle(on: Boolean) {
    val reduce = LocalReduceMotion.current
    val x by animateDpAsState(if (on) 24.dp else 4.dp, Motion.spring(reduce), label = "toggle")
    val back by animateColorAsState(if (on) Highway else C.raised, Motion.change(reduce), label = "toggle back")
    Box(Modifier.size(52.dp, 32.dp).background(back, CircleShape).border(1.5.dp, if (on) Color.Transparent else C.bar, CircleShape)) {
        Box(Modifier.offset { IntOffset(x.roundToPx(), 4.dp.roundToPx()) }.size(24.dp).background(if (on) Ink else C.muted, CircleShape))
    }
}

/** A row that switches something on or off. */
@Composable
fun SwitchRow(title: String, on: Boolean, icon: Int? = null, detail: String? = null, onChange: (Boolean) -> Unit) =
    ListRow(title, Modifier.toggleable(on, role = Role.Switch, onValueChange = onChange), icon, detail) { Toggle(on) }

/* ---------- Fields ---------- */

/** The one text field: label above, unit inside, and any problem shown right under it. */
@Composable
fun Field(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    note: String? = null,
    error: String? = null,
    type: KeyboardType = KeyboardType.Decimal,
    max: Int = 40,
    /** Takes the keyboard as soon as it shows, as in a sheet with one field. */
    focus: Boolean = false,
    /** A reading such as the odometer, set in the figure face. */
    big: Boolean = false,
    /** Something small at the end of the box, such as a button to clear it. */
    trailing: (@Composable () -> Unit)? = null,
    /** A password: shown as dots, with a button to show it, and no suggestions from the keyboard. */
    secret: Boolean = false,
    onChange: (String) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    val figure = with(LocalDensity.current) { 26.dp.toSp() }
    val asked = remember { androidx.compose.ui.focus.FocusRequester() }
    if (focus) androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { asked.requestFocus() } }
    val reduce = LocalReduceMotion.current
    val edge by animateColorAsState(
        when {
            error != null -> C.warn
            focused -> C.link
            else -> Color.Transparent
        }, Motion.change(reduce), label = "field",
    )
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = Type.LabelStrong, color = C.muted)
        BasicTextField(
            value, { onChange(it.take(max)) },
            Modifier.fillMaxWidth().focusRequester(asked).onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label; if (error != null) error(error) },
            singleLine = true,
            textStyle = if (big) TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Bold, fontSize = figure, lineHeight = figure, color = C.text, fontFeatureSettings = "tnum")
            else Type.Body.copy(color = C.text),
            cursorBrush = SolidColor(C.link),
            keyboardOptions = if (secret) KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password)
            else KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, keyboardType = type),
            visualTransformation = if (secret && !shown) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            decorationBox = { inner ->
                Row(
                    Modifier.fillMaxWidth().height(Height.Button).background(C.raised, Corner.M).border(2.dp, edge, Corner.M)
                        .padding(horizontal = Space.x4),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x2),
                ) {
                    Box(Modifier.weight(1f)) { inner() }
                    if (unit != null) Text(unit, style = Type.BodyStrong, color = C.muted)
                    trailing?.invoke()
                    val eye = stringResource(if (shown) R.string.password_hide else R.string.password_show)
                    if (secret) Box(
                        Modifier.size(Height.Touch).clip(CircleShape).clickable(role = Role.Button) { shown = !shown }
                            .semantics { contentDescription = eye },
                        contentAlignment = Alignment.Center,
                    ) { Ico(if (shown) R.drawable.ic_eye_off else R.drawable.ic_eye, IconSize.Regular, C.muted) }
                }
            },
        )
        when {
            error != null -> Text(error, style = Type.LabelStrong, color = C.warn, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            note != null -> Muted(note)
        }
    }
}

/* ---------- Sheets and dialogs ---------- */

/**
 * The one bottom sheet, for quick choices and short forms: grab handle, title, content and one
 * main button. Sheets and dialogs rise with the same movement.
 */
@Composable
fun Sheet(
    title: String,
    onDismiss: () -> Unit,
    button: String? = null,
    busy: Boolean = false,
    onButton: ((close: () -> Unit) -> Unit)? = null,
    /** Something small beside the title, such as which vehicle this is for. */
    head: (@Composable () -> Unit)? = null,
    /** A smaller button before the main one, such as Delete. It gets close too. */
    second: (@Composable (close: () -> Unit) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = Popup(onDismiss, bottom = true) { close ->
    var drag by remember { mutableStateOf(0f) }
    val dragState = rememberDraggableState { drag = (drag + it).coerceAtLeast(0f) }
    val density = LocalDensity.current
    Column(
        Modifier.fillMaxWidth().graphicsLayer { translationY = drag }
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(C.card)
            .tap {} // touches on the sheet do not fall through to the scrim
            .navigationBarsPadding().imePadding(),
    ) {
        Box(
            Modifier.fillMaxWidth().height(28.dp).draggable(dragState, Orientation.Vertical, onDragStopped = {
                if (drag > with(density) { 96.dp.toPx() }) close() else drag = 0f
            }),
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(36.dp, 4.dp).background(C.bar, CircleShape)) }
        // At a large text size the tag goes under the title, so the title keeps its width.
        if (head == null || density.fontScale > LARGE_TEXT) {
            Title(title, Modifier.padding(horizontal = Space.Edge).padding(bottom = if (head == null) Space.x4 else Space.x2))
            if (head != null) Box(Modifier.padding(horizontal = Space.Edge).padding(bottom = Space.x4)) { head() }
        } else Row(
            Modifier.padding(horizontal = Space.Edge).padding(bottom = Space.x4), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.x3),
        ) {
            Title(title, Modifier.weight(1f))
            head()
        }
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = Space.Edge),
            verticalArrangement = Arrangement.spacedBy(Space.x4), content = content,
        )
        if (button != null && onButton != null && second != null) {
            // Side by side, or stacked when the words are large or the phone narrow ("Del…" otherwise).
            if (density.fontScale > LARGE_TEXT || with(density) { LocalWindowInfo.current.containerSize.width.toDp() } < 360.dp) Column(Modifier.padding(Space.Edge), verticalArrangement = Arrangement.spacedBy(Space.x3)) {
                Button(button, busy = busy, height = Height.Button, onClick = { onButton(close) })
                second(close)
            } else Row(Modifier.padding(Space.Edge), horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
                Box(Modifier.weight(0.42f)) { second(close) }
                Button(button, Modifier.weight(0.58f), busy = busy, height = Height.Button, onClick = { onButton(close) })
            }
        } else if (button != null && onButton != null) Button(
            button, Modifier.padding(Space.Edge), busy = busy, height = Height.Button, onClick = { onButton(close) },
        ) else Spacer(Modifier.height(Space.Edge))
    }
}

/** For destructive and important choices. One dialog for the whole app. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onDismiss: () -> Unit,
    danger: Boolean = true,
    onConfirm: () -> Unit,
) = Popup(onDismiss, bottom = false) { close ->
    Column(
        Modifier.padding(Space.x6).widthIn(max = 400.dp).fillMaxWidth().raised(Corner.L).tap {}.padding(Space.x6),
        verticalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        Heading(title)
        Muted(text, style = Type.Body)
        Row(Modifier.padding(top = Space.x3), horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
            Button(stringResource(R.string.cancel), Modifier.weight(1f), Kind.Second, Height.Control) { close() }
            Button(confirm, Modifier.weight(1f), if (danger) Kind.Danger else Kind.Main, Height.Control) {
                onConfirm()
                close()
            }
        }
    }
}

/**
 * The window under sheets and dialogs: a scrim that fades, and content that rises. [content] is
 * given a way to close with the same movement in reverse.
 */
@Composable
private fun Popup(onDismiss: () -> Unit, bottom: Boolean, content: @Composable BoxScope.(close: () -> Unit) -> Unit) {
    val reduce = LocalReduceMotion.current
    val shown = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    var closing by remember { mutableStateOf(false) }
    val close: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch {
                shown.animateTo(0f, Motion.change(reduce))
                dismiss()
            }
        }
    }
    LaunchedEffect(Unit) { shown.animateTo(1f, Motion.screen(reduce)) }
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // The back gesture lowers the sheet with the finger (a dialog fades a little); letting go
        // closes it, and changing one's mind brings it back up.
        PredictiveBackHandler { progress ->
            try {
                progress.collect { e -> if (!closing) shown.snapTo(1f - e.progress * if (bottom) 0.3f else 0.4f) }
                close()
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                if (!closing) scope.launch { shown.animateTo(1f, Motion.change(reduce)) }
                throw e
            }
        }
        val scrim = C.scrim
        Box(
            Modifier.fillMaxSize().drawBehind { drawRect(scrim, alpha = shown.value) }.tap(close),
            contentAlignment = if (bottom) Alignment.BottomCenter else Alignment.Center,
        ) {
            // A tall sheet stops short of the status bar, so the clock and the handle never meet.
            Box(Modifier.statusBarsPadding().padding(top = if (bottom) Space.x4 else 0.dp).graphicsLayer {
                val k = shown.value
                alpha = if (bottom) 1f else k
                translationY = if (bottom) (1 - k) * size.height else (1 - k) * 32.dp.toPx()
            }) { content(close) }
        }
    }
}

/* ---------- Messages ---------- */

/** A short message at the bottom of the screen, perhaps with one action such as Undo. */
class Message(val text: String, val action: String? = null, val onAction: (() -> Unit)? = null, val onGone: (() -> Unit)? = null)

/**
 * Shows one message at a time. A new one replaces the old, whose [Message.onGone] runs first.
 * Its timer runs in [scope], the app's, not in whatever screen said it: a sheet that closes as it
 * speaks would otherwise take the timer with it and leave the message up for good.
 */
@Stable
class Messages(private val scope: kotlinx.coroutines.CoroutineScope) {
    var current by mutableStateOf<Message?>(null)
        private set
    private var timer: Job? = null

    fun show(m: Message) {
        current?.onGone?.invoke()
        current = m
        timer?.cancel()
        timer = scope.launch {
            delay(if (m.action != null) 6000 else 3500)
            if (current === m) {
                current = null
                m.onGone?.invoke()
            }
        }
    }

    fun act(m: Message) {
        if (current !== m) return
        timer?.cancel()
        current = null
        m.onAction?.invoke()
    }

    /** Runs what was waiting, as when the app is left. */
    fun settle() {
        val m = current ?: return
        timer?.cancel()
        current = null
        m.onGone?.invoke()
    }
}

val LocalMessages = staticCompositionLocalOf<Messages> { error("no Messages") }

/** Shows a message from anywhere: `say("Saved")`. */
@Composable
fun rememberSay(): (String, String?, (() -> Unit)?, (() -> Unit)?) -> Unit {
    val messages = LocalMessages.current
    return remember(messages) { { text, action, onAction, onGone -> messages.show(Message(text, action, onAction, onGone)) } }
}

@Composable
fun MessageBar(messages: Messages, modifier: Modifier = Modifier) {
    val reduce = LocalReduceMotion.current
    val haptics = rememberHaptics()
    var last by remember { mutableStateOf<Message?>(null) }
    messages.current?.let { last = it }
    AnimatedVisibility(
        messages.current != null, modifier,
        enter = if (reduce) fadeIn(tween(0)) else slideInVertically(Motion.change(false)) { it / 2 } + fadeIn(Motion.change(false)),
        exit = if (reduce) fadeOut(tween(0)) else slideOutVertically(Motion.change(false)) { it / 2 } + fadeOut(Motion.change(false)),
    ) {
        val m = last ?: return@AnimatedVisibility
        Row(
            Modifier.padding(horizontal = Space.Edge, vertical = Space.x3).fillMaxWidth().heightIn(min = Height.Button)
                .background(if (C.dark) Color(0xFFF4F5F2) else Ink, Corner.M)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                .padding(start = Space.x4, end = Space.x1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Two lines normally; with large text the whole message, so its advice is never cut off.
            Text(
                m.text, Modifier.weight(1f).padding(vertical = Space.x3), color = if (C.dark) Ink else Color.White, style = Type.BodyStrong,
                maxLines = if (LocalDensity.current.fontScale > LARGE_TEXT) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
            )
            if (m.action != null) Box(
                Modifier.heightIn(min = Height.Touch).clip(Corner.S).clickable(role = Role.Button) {
                    haptics(HapticFeedbackType.Confirm)
                    messages.act(m)
                }.padding(horizontal = Space.x4),
                contentAlignment = Alignment.Center,
            ) { Text(m.action, color = if (C.dark) Color(0xFF7A5800) else Highway, style = Type.Button) }
        }
    }
}

/* ---------- States ---------- */

/**
 * Every empty, problem and waiting state has the same layout: a small mark, a short title,
 * one line, and one action.
 */
@Composable
fun StateView(
    icon: Int,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    tone: Color = C.link,
    art: (@Composable () -> Unit)? = null,
    onAction: (() -> Unit)? = null,
) = Column(
    modifier.fillMaxWidth().padding(horizontal = Space.Edge, vertical = Space.x6),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.x3),
) {
    if (art != null) art() else Box(
        Modifier.size(72.dp).background(tone.copy(alpha = 0.12f), CircleShape).border(1.dp, tone.copy(alpha = 0.35f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Ico(icon, IconSize.Hero * 0.7f, tone) }
    Spacer(Modifier.height(Space.x1))
    Heading(title, Modifier.semantics { }, maxLines = 2)
    Muted(text, style = Type.Body, align = TextAlign.Center)
    if (action != null && onAction != null) Button(action, Modifier.padding(top = Space.x2), Kind.Second, Height.Control, fill = false, onClick = onAction)
}

/** A problem shown inside a screen, such as "Location is off", with its fix. */
@Composable
fun Notice(icon: Int, title: String, text: String, action: String?, modifier: Modifier = Modifier, tone: Color = C.warn, onAction: (() -> Unit)? = null) = Card(modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
        IconTile(icon, tone, tone.copy(alpha = 0.14f))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Type.BodyStrong)
            Muted(text)
        }
    }
    if (action != null && onAction != null) Button(action, Modifier.padding(top = Space.x3), Kind.Second, Height.Control, onClick = onAction)
}

/** True once [ms] have passed, so quick loads never flash a placeholder. */
@Composable
fun waited(ms: Long = 200): Boolean = produceState(false) {
    delay(ms)
    value = true
}.value

/** A grey shape where content is about to be, breathing gently. */
@Composable
fun Placeholder(modifier: Modifier, shape: androidx.compose.ui.graphics.Shape = Corner.S) {
    val reduce = LocalReduceMotion.current
    val t = rememberInfiniteTransition(label = "placeholder")
    val a by t.animateFloat(0.5f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a")
    Box(modifier.graphicsLayer { alpha = if (reduce) 0.75f else a }.background(C.raised, shape))
}

/* ---------- The status pill ---------- */

@Composable
fun StatusPill(dot: Color, text: String, detail: String = "", modifier: Modifier = Modifier, pulse: Boolean = false) {
    val reduce = LocalReduceMotion.current
    val t = rememberInfiniteTransition(label = "pill")
    val beat by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "beat")
    Row(
        modifier.heightIn(min = 40.dp).raised(Corner.Full).padding(horizontal = Space.x4).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.x2),
    ) {
        Canvas(Modifier.size(10.dp)) { drawCircle(dot, alpha = if (pulse && !reduce) beat else 1f) }
        // The state is what matters at a glance, so the explanation is what shortens.
        Text(text, style = Type.LabelStrong, maxLines = 1)
        if (detail.isNotEmpty()) Muted(detail, Modifier.weight(1f, fill = false), maxLines = 1)
    }
}

/* ---------- The kilometre stone ---------- */

/** The kilometre stone, Cruise's mark. */
@Composable
fun KmStone(metres: Double, width: Dp, modifier: Modifier = Modifier, shown: String? = null) {
    val units = LocalUnits.current
    val value = shown ?: distance(metres, units, short = true)
    val top = RoundedCornerShape(topStart = width / 2, topEnd = width / 2, bottomStart = 4.dp, bottomEnd = 4.dp)
    Column(
        modifier.semantics(mergeDescendants = true) { contentDescription = "${distance(metres, units, short = true)} ${units.spoken}" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.width(width).height(width * 1.24f).clip(top)
                .background(Brush.horizontalGradient(listOf(StoneWhite, StoneShade))),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.fillMaxWidth().height(width * 0.46f)
                    .background(Brush.horizontalGradient(listOf(StoneTop, StoneTopShade))),
                contentAlignment = Alignment.BottomCenter,
            ) {
                val sp = with(LocalDensity.current) { (width * 0.16f).toSp() }
                Text(units.label, Modifier.padding(bottom = width * 0.04f), color = Ink, fontSize = sp, lineHeight = sp, fontWeight = FontWeight.Bold, fontFamily = Overpass)
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Num(value, width * when {
                    value.length < 5 -> 0.5f
                    value.length < 6 -> 0.4f
                    value.length < 7 -> 0.33f
                    else -> 0.27f // 124,800
                }, color = Ink, bold = true)
            }
        }
        Box(Modifier.width(width * 1.1f).height(width * 0.05f).background(StoneBase, RoundedCornerShape(2.dp)))
    }
}

/** A number that rolls up to its value once, when first shown. */
@Composable
fun rolling(target: Double, ms: Int = 700, key: Any? = Unit): Double {
    val reduce = LocalReduceMotion.current
    val a = remember(key) { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(key) { if (!reduce) a.animateTo(1f, tween(ms, easing = Motion.Ease)) }
    return target * a.value
}

/**
 * Lets a row that scrolls sideways run to the screen's edges while its first and last items
 * line up with the page. Used with the page's own edge padding.
 */
fun Modifier.bleed(x: Dp): Modifier = layout { m, c ->
    val extra = x.roundToPx() * 2
    val p = m.measure(c.copy(minWidth = c.minWidth + extra, maxWidth = if (c.hasBoundedWidth) c.maxWidth + extra else c.maxWidth))
    layout(p.width - extra, p.height) { p.place(-extra / 2, 0) }
}

/** A row of chips that scrolls sideways, edge to edge. */
@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) = Row(
    modifier.fillMaxWidth().bleed(Space.Edge).horizontalScroll(rememberScrollState()).padding(horizontal = Space.Edge),
    horizontalArrangement = Arrangement.spacedBy(Space.x2), verticalAlignment = Alignment.CenterVertically, content = content,
)

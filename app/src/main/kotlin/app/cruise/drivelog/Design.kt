package app.cruise.drivelog

import android.provider.Settings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Cruise's design rules, in one place. Screens use these names and never their own numbers.
 */

/** A 4 dp grid. */
object Space {
    val x1 = 4.dp
    val x2 = 8.dp
    val x3 = 12.dp
    val x4 = 16.dp
    val x6 = 24.dp
    val x8 = 32.dp
    val x12 = 48.dp

    /** From the screen's edge to its content. Tighter on a narrow phone, see [Sizing]. */
    val Edge: Dp @Composable @ReadOnlyComposable get() = LocalSizing.current.edge
    /** Inside a card. */
    val Card: Dp @Composable @ReadOnlyComposable get() = LocalSizing.current.card
    /** Between cards. */
    val Gap: Dp @Composable @ReadOnlyComposable get() = LocalSizing.current.gap
    /** Between sections. */
    val Section: Dp @Composable @ReadOnlyComposable get() = LocalSizing.current.section
}

/**
 * How Cruise fits the phone it is on. Cruise runs in portrait on phones only, so the width is what
 * varies: from about 320 dp (small phones, or a large display size) to about 430 dp.
 *
 * The spacing tightens in steps: roomy from [ROOMY] up, tighter on most phones (360 to 400 dp),
 * tightest under [NARROW]. The showpiece figures, the kilometre stone and the Garage stage follow
 * [scale]. Text, icons and touch sizes never scale: they follow the phone's own font and display
 * size settings, which belong to the person holding it.
 */
@Immutable
data class Sizing(val widthDp: Float) {
    val narrow: Boolean get() = widthDp < NARROW
    /** Less than roomy: most phones, and every narrow one. */
    val compact: Boolean get() = widthDp < ROOMY
    val scale: Float get() = showScale(widthDp)
    val edge: Dp get() = if (compact) 16.dp else 20.dp
    val card: Dp get() = if (narrow) 12.dp else 16.dp
    val gap: Dp get() = if (compact) 8.dp else 12.dp
    val section: Dp get() = if (compact) 20.dp else 24.dp

    companion object {
        /** The width the design is drawn at. */
        const val BASE = 360f
        const val NARROW = 360f
        const val ROOMY = 400f
    }
}

/** In proportion to the width, from 85 % on the smallest phones to 120 % on the largest. */
fun showScale(widthDp: Float): Float = (widthDp / Sizing.BASE).coerceIn(0.85f, 1.2f)

val LocalSizing = staticCompositionLocalOf { Sizing(Sizing.BASE) }
/** A showpiece size for this phone: [NumSize] figures, the stone, the stage. */
val Dp.shown: Dp @Composable @ReadOnlyComposable get() = this * LocalSizing.current.scale

object Corner {
    /** Icon tiles, thumbnails, small marks. */
    val S = RoundedCornerShape(12.dp)
    /** Buttons, fields, choices. */
    val M = RoundedCornerShape(16.dp)
    /** Cards, sheets, dialogs. */
    val L = RoundedCornerShape(24.dp)
    val Full = RoundedCornerShape(percent = 50)
}

/** One size per role. All icons are drawn on a 24 grid with a 2 unit stroke. */
object IconSize {
    val Small = 18.dp
    val Regular = 22.dp
    val Nav = 24.dp
    val Hero = 44.dp
}

/** Heights shared by every button and control, so rows line up across screens. */
object Height {
    /** The least a finger needs. */
    val Touch = 48.dp
    val Control = 52.dp
    val Button = 56.dp
    /** The main action of a screen. */
    val Main = 64.dp
    /** What is pressed while driving. */
    val Drive = 72.dp
}

@Immutable
data class Palette(
    val bg: Color,
    /** Cards and sheets. */
    val card: Color,
    /** Controls and tiles on a card. */
    val raised: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    /** Links and accents in text. Highway yellow on dark, a deeper amber on light. */
    val link: Color,
    val warn: Color,
    val good: Color,
    val slow: Color,
    val mid: Color,
    val fast: Color,
    val bar: Color,
    val scrim: Color,
    val dark: Boolean,
)

/** Between items on one line. Thin spaces keep the dot evenly placed in Overpass. */
const val SEP = " \u2009·\u2009 "

val Highway = Color(0xFFFFC629)
val Ink = Color(0xFF14171A)
/** The kilometre stone's paint, the same in both looks. */
val StoneWhite = Color(0xFFFFFFFF)
val StoneShade = Color(0xFFDCE1E1)
val StoneTop = Color(0xFFFFD65C)
val StoneTopShade = Color(0xFFF6B500)
val StoneBase = Color(0xFFB9C1C3)

internal val Dark = Palette(
    bg = Color(0xFF0F1215), card = Color(0xFF181D21), raised = Color(0xFF242B30), line = Color(0xFF2B3339),
    text = Color(0xFFF4F5F2), muted = Color(0xFFA3AEB6), link = Highway, warn = Color(0xFFFF9A70), good = Color(0xFF7FD6A4),
    slow = Color(0xFF4D8BF0), mid = Color(0xFF9FD0F2), fast = Highway, bar = Color(0xFF6B7984), scrim = Color(0xB3000000),
    dark = true,
)
internal val Light = Palette(
    bg = Color(0xFFF1F3F2), card = Color(0xFFFFFFFF), raised = Color(0xFFE5E9EA), line = Color(0xFFDCE2E4),
    text = Ink, muted = Color(0xFF515D65), link = Color(0xFF7A5800), warn = Color(0xFFAD3A10), good = Color(0xFF1E7A4A),
    slow = Color(0xFF1F5FD0), mid = Color(0xFF58AEE6), fast = Color(0xFFF2A900), bar = Color(0xFF7E8A92), scrim = Color(0x80101316),
    dark = false,
)

val LocalDark = staticCompositionLocalOf { true }
val LocalUnits = staticCompositionLocalOf { Units.Km }
val LocalPalette = staticCompositionLocalOf { Dark }
/** True when the phone's "Remove animations" is on. Movement then snaps. */
val LocalReduceMotion = staticCompositionLocalOf { false }
val C: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current

val Overpass = FontFamily(
    Font(R.font.overpass_regular, FontWeight.Normal),
    Font(R.font.overpass_semibold, FontWeight.SemiBold),
    Font(R.font.overpass_bold, FontWeight.Bold),
)
val Barlow = FontFamily(
    Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
)

/**
 * The type scale. Figures use the condensed face, sized in dp by [Num] so that the big numbers
 * keep their place when the phone's text size is turned up. Everything else scales with it.
 */
object Type {
    /** Tabular figures, so changing numbers do not shuffle sideways. */
    private const val TNUM = "tnum"
    val Title = TextStyle(fontFamily = Overpass, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.4).sp)
    val Heading = TextStyle(fontFamily = Overpass, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 24.sp, fontFeatureSettings = TNUM)
    val Body = TextStyle(fontFamily = Overpass, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp, fontFeatureSettings = TNUM)
    val BodyStrong = Body.copy(fontWeight = FontWeight.SemiBold)
    val Label = TextStyle(fontFamily = Overpass, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 19.sp, fontFeatureSettings = TNUM)
    val LabelStrong = Label.copy(fontWeight = FontWeight.SemiBold)
    val Button = TextStyle(fontFamily = Overpass, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp)
    /** The app's name beside its mark, in the condensed face of the figures. */
    val Brand = TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 30.sp)
}

/** Figure sizes, in dp. */
object NumSize {
    /** Speed while driving. */
    val Hero = 148.dp
    /** The one big figure of a screen. */
    val Big = 72.dp
    val Stat = 32.dp
    val Row = 24.dp
    val Small = 18.dp
}

/** One set of movement values. */
object Motion {
    const val PRESS = 120
    const val CHANGE = 250
    const val SCREEN = 380
    /** Quick to start, gentle to land. */
    val Ease = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    fun <T> press(reduce: Boolean): FiniteAnimationSpec<T> = if (reduce) snap() else tween(PRESS, easing = Ease)
    fun <T> change(reduce: Boolean): FiniteAnimationSpec<T> = if (reduce) snap() else tween(CHANGE, easing = Ease)
    fun <T> screen(reduce: Boolean): FiniteAnimationSpec<T> = if (reduce) snap() else tween(SCREEN, easing = Ease)
    fun <T> spring(reduce: Boolean): AnimationSpec<T> = if (reduce) snap() else spring(dampingRatio = 0.82f, stiffness = 380f)
}

/** The one treatment for raised surfaces: a card colour, and in the light look a soft shadow. */
@Composable
fun Modifier.raised(shape: Shape = Corner.L, color: Color = C.card): Modifier {
    val p = C
    return if (p.dark) this.clip(shape).background(color, shape).border(1.dp, p.line.copy(alpha = 0.55f), shape)
    else this.shadow(3.dp, shape, ambientColor = Color(0x33203038), spotColor = Color(0x22203038)).background(color, shape)
}

@Composable
fun CruiseTheme(options: Options, content: @Composable () -> Unit) {
    val dark = when (options.look) {
        Look.Phone -> isSystemInDarkTheme()
        Look.Light -> false
        Look.Dark -> true
    }
    val p = if (dark) Dark else Light
    val context = LocalContext.current
    val reduce = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    // The window, not the screen, so split screen and the phone's display size are both followed.
    val window = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current.density
    val sizing = remember(window.width, density) { Sizing(if (window.width > 0) window.width / density else Sizing.BASE) }
    val scheme = if (dark) darkColorScheme(
        primary = Highway, onPrimary = Ink, background = p.bg, surface = p.card, onSurface = p.text,
        surfaceContainerHigh = p.card, surfaceContainerLow = p.card, onSurfaceVariant = p.muted, outline = p.line,
    ) else lightColorScheme(
        primary = p.link, onPrimary = Color.White, background = p.bg, surface = p.card, onSurface = p.text,
        surfaceContainerHigh = p.card, surfaceContainerLow = p.card, onSurfaceVariant = p.muted, outline = p.line,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalPalette provides p,
            LocalDark provides dark,
            LocalUnits provides options.units,
            LocalReduceMotion provides reduce,
            LocalSizing provides sizing,
            LocalContentColor provides p.text,
            LocalTextStyle provides Type.Body,
            content = content,
        )
    }
}

/** A dp size as it would be for text, for figures that must not grow with the font setting. */

package app.cruise.drivelog

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Text 4.5 : 1 and icons and controls 3 : 1 against what they sit on, in both looks. */
class ContrastTest {
    private fun lum(c: Color): Double {
        fun ch(v: Float) = if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
    }

    private fun ratio(a: Color, b: Color): Double {
        val (hi, lo) = listOf(lum(a), lum(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun check(what: String, fg: Color, bg: Color, need: Double, out: MutableList<String>) {
        val r = ratio(fg, bg)
        if (r < need) out += "$what: ${"%.2f".format(r)} < $need"
    }

    @Test fun everyTextColourIsReadable() {
        val problems = mutableListOf<String>()
        for ((name, p) in listOf("dark" to Dark, "light" to Light)) {
            for ((surface, s) in listOf("bg" to p.bg, "card" to p.card, "raised" to p.raised)) {
                check("$name text on $surface", p.text, s, 4.5, problems)
                check("$name muted on $surface", p.muted, s, 4.5, problems)
                check("$name link on $surface", p.link, s, 4.5, problems)
                check("$name warn on $surface", p.warn, s, 4.5, problems)
                check("$name good on $surface", p.good, s, 3.0, problems) // only on dots and icons
            }
            check("$name ink on highway (main button)", Ink, Highway, 4.5, problems)
            check("$name switch track off on card", p.bar, p.card, 3.0, problems)
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }
}

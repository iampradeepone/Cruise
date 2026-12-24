package app.cruise.drivelog

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticesTest {
    // Unit tests run from the module's folder.
    private val dir = File("src/main/assets/licenses")

    @Test
    fun everyNoticeHasItsText() {
        Notice.entries.forEach { n ->
            assertTrue("${n.name} needs a text or a link", n.files.isNotEmpty() || n.link != null)
            n.files.forEach { f -> assertTrue("missing $f", File(dir, f).length() > 500) }
        }
    }

    @Test
    fun everyLicenceFileIsListed() {
        val listed = Notice.entries.flatMap { it.files }.toSet()
        assertEquals(listed, dir.list()!!.toSet())
    }

    @Test
    fun wrappedLinesJoinIntoParagraphs() {
        val text = "Copyright (c) 2021 Someone\n\nRedistribution and use in source\nand binary forms are permitted:\n\n" +
            "* Redistributions of source code must\n  retain the notice.\n* Redistributions in binary form\n  must too.\n" +
            "=====\n1. Definitions.\n\"License\" shall mean\nthe terms.\n"
        assertEquals(
            listOf(
                text("Copyright (c) 2021 Someone"),
                text("Redistribution and use in source and binary forms are permitted:"),
                item("•", "Redistributions of source code must retain the notice."),
                item("•", "Redistributions in binary form must too."),
                LicencePart(LicencePart.Kind.Rule),
                item("1.", "Definitions. \"License\" shall mean the terms."),
            ),
            licenceParts(text),
        )
    }

    @Test
    fun aCapitalLineOnItsOwnIsAHeadingButCapitalProseIsNot() {
        val text = "PREAMBLE\nThe goals of the\nlicence.\n\nDISCLAIMER\nTHE FONT SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY\nOF ANY KIND.\n"
        assertEquals(
            listOf(
                heading("PREAMBLE"), text("The goals of the licence."),
                heading("DISCLAIMER"), text("THE FONT SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND."),
            ),
            licenceParts(text),
        )
        assertEquals("Preamble", headingText("PREAMBLE"))
        assertEquals("SIL Open Font License", headingText("SIL Open Font License"))
    }

    @Test
    fun aLineBetweenRulesIsATitleAndAddressesKeepTheirLines() {
        val text = "----\nSIL OPEN FONT LICENSE Version 1.1 - 26 February 2007\n----\n\n" +
            "MapLibre uses portions of Activity.\nURL: https://example.org/a\nLicense: Apache 2.0\n====\n====\n"
        assertEquals(
            listOf(
                heading("SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007"),
                text("MapLibre uses portions of Activity.\nURL: https://example.org/a\nLicense: Apache 2.0"),
            ),
            licenceParts(text),
        )
    }

    @Test
    fun everyLicenceReadsWithoutEmptyParts() {
        dir.listFiles()!!.forEach { f ->
            val parts = licenceParts(f.readText())
            assertTrue(f.name, parts.size > 3)
            assertTrue(f.name, parts.none { it.kind != LicencePart.Kind.Rule && it.text.isBlank() })
        }
    }

    private fun text(s: String) = LicencePart(LicencePart.Kind.Text, s)
    private fun heading(s: String) = LicencePart(LicencePart.Kind.Heading, s)
    private fun item(mark: String, s: String) = LicencePart(LicencePart.Kind.Item, s, mark)
}

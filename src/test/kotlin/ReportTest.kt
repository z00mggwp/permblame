package io.github.z00mggwp.permblame

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportTest {
    private val internet = Request("permission", "android.permission.INTERNET")
    private val phone = Request("permission", "android.permission.READ_PHONE_STATE")
    private val ads = Library("com.x:ads:1", listOf("com.y:sdk:2", "com.x:ads:1"), setOf(internet, phone))
    private val lines = whoAsked(setOf(phone, internet), setOf(internet), listOf(ads))

    private fun read(text: String): Set<Request> {
        val file = File.createTempFile("manifest", ".xml")
        file.deleteOnExit()
        file.writeText(text)
        return readManifest(file)
    }

    @Test
    fun `reads a manifest`() {
        val found = read(
            """<manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools">
            <uses-permission android:name="a.B"/><uses-permission android:name="a.A" android:maxSdkVersion="28"/>
            <uses-permission-sdk-23 android:name="a.C"/><uses-permission android:name="a.D" tools:node="remove"/>
            <uses-feature android:name="f.need"/><uses-feature android:name="f.maybe" android:required="false"/>
            <application><meta-data android:name="x"/></application></manifest>""",
        )
        assertEquals("[permission a.A up to API 28, permission a.B, permission a.C, feature f.need]", found.toString())
    }

    @Test
    fun `loads nothing from outside of a manifest`() {
        assertThrows(Exception::class.java) { read("""<!DOCTYPE m [<!ENTITY x SYSTEM "file:///etc/passwd">]><manifest>&x;</manifest>""") }
    }

    @Test
    fun `says who asked`() {
        assertEquals(listOf(true, false), lines.map { it.ownApp })
        val text = report(lines, "release")
        assertTrue(text, "  READ_PHONE_STATE   (!)\n      com.x:ads:1   through com.y:sdk:2\n" in text)
        assertTrue(text, "  INTERNET\n      your own manifest\n      com.x:ads:1" in text)
        assertTrue(text, """android:name="android.permission.READ_PHONE_STATE" tools:node="remove"""" in text)
    }

    @Test
    fun `a limit does not hide who asked`() {
        val limited = Request(phone.kind, phone.name, "up to API 28")
        assertEquals(listOf(ads), whoAsked(setOf(limited), emptySet(), listOf(ads)).single().libraries)
    }

    @Test
    fun `finds changes`() {
        assertNull(difference(fromFile(toFile(setOf(internet, phone))), lines))
        val text = difference(setOf("$internet", "permission a.OLD"), lines)
        assertEquals("  new   $phone   (!)\n        from com.x:ads:1 (through com.y:sdk:2)\n  gone  permission a.OLD\n", text)
    }

    @Test
    fun `writes the report as json`() {
        val json = toJson(lines, "release")
        assertTrue(json, json.startsWith("""{"variant":"release","entries":["""))
        assertTrue(json, """"name":"android.permission.INTERNET"""" in json)
        assertTrue(json, """"sensitive":true,"ownApp":false,"libraries":[{"name":"com.x:ads:1","through":"com.y:sdk:2"}]""" in json)
        val escaped = toJson(whoAsked(setOf(Request("permission", "a.\"B\\c")), emptySet(), emptyList()), "rel\"v")
        assertTrue(escaped, """"variant":"rel\"v"""" in escaped)
        assertTrue(escaped, """"name":"a.\"B\\c"""" in escaped)
    }
}

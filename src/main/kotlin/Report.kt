package io.github.z00mggwp.permblame

/** A library with a manifest, and how it came into the app: the first entry is what the app itself depends on */
data class Library(val name: String, val path: List<String>, val requests: Set<Request>)

data class Line(val request: Request, val ownApp: Boolean, val libraries: List<Library>)

/** For everything in the finished app: who asked for it */
fun whoAsked(merged: Set<Request>, own: Set<Request>, libraries: List<Library>): List<Line> = merged.sorted().map { r ->
    fun Set<Request>.asks() = any { it.kind == r.kind && it.name == r.name }
    Line(r, own.asks(), libraries.filter { it.requests.asks() }.sortedBy { it.name })
}

/** Permissions that Android shows to the user, or that Google Play asks a declaration for */
private val SENSITIVE = setOf(
    "ACCESS_BACKGROUND_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION", "ACCESS_MEDIA_LOCATION", "ACTIVITY_RECOGNITION",
    "ANSWER_PHONE_CALLS", "BLUETOOTH_ADVERTISE", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BODY_SENSORS", "CALL_PHONE", "CAMERA",
    "GET_ACCOUNTS", "MANAGE_EXTERNAL_STORAGE", "NEARBY_WIFI_DEVICES", "POST_NOTIFICATIONS", "PROCESS_OUTGOING_CALLS",
    "QUERY_ALL_PACKAGES", "READ_CALENDAR", "READ_CALL_LOG", "READ_CONTACTS", "READ_EXTERNAL_STORAGE", "READ_MEDIA_AUDIO",
    "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_PHONE_NUMBERS", "READ_PHONE_STATE", "READ_SMS", "RECEIVE_MMS", "RECEIVE_SMS",
    "RECORD_AUDIO", "REQUEST_INSTALL_PACKAGES", "SCHEDULE_EXACT_ALARM", "SEND_SMS", "SYSTEM_ALERT_WINDOW", "USE_EXACT_ALARM",
    "USE_FULL_SCREEN_INTENT", "WRITE_CALENDAR", "WRITE_CALL_LOG", "WRITE_CONTACTS", "WRITE_EXTERNAL_STORAGE",
).map { "android.permission.$it" }.toSet() + "com.google.android.gms.permission.AD_ID"

fun Request.isSensitive() = kind == "permission" && name in SENSITIVE

fun report(lines: List<Line>, variant: String): String = buildString {
    if (lines.isEmpty()) {
        appendLine("The $variant app asks for no permission and needs no hardware.")
        return@buildString
    }
    for (kind in listOf("permission", "feature")) {
        val some = lines.filter { it.request.kind == kind }
        if (some.isEmpty()) continue
        appendLine(if (kind == "permission") "Permissions in the $variant app" else "Hardware that the $variant app needs")
        appendLine()
        for (line in some) {
            appendLine("  " + line.request.name.removePrefix("android.permission.") + detail(line.request) + if (line.request.isSensitive()) "   (!)" else "")
            if (line.ownApp) appendLine("      your own manifest")
            for (library in line.libraries) {
                appendLine("      " + library.name + if (library.path.size > 1) "   through ${library.path.first()}" else "")
            }
            if (!line.ownApp && line.libraries.isEmpty()) appendLine("      added by the build itself")
        }
        appendLine()
    }
    if (lines.any { it.request.isSensitive() }) appendLine("(!) Android asks the user, or Google Play wants a declaration.")
    val example = lines.firstOrNull { !it.ownApp && it.libraries.isNotEmpty() && it.request.isSensitive() }
        ?: lines.firstOrNull { !it.ownApp && it.libraries.isNotEmpty() }
    if (example != null) {
        val tag = if (example.request.kind == "permission") "uses-permission" else "uses-feature"
        appendLine("To leave one out, write this into your manifest and test what the library does without it:")
        appendLine("""  <$tag android:name="${example.request.name}" tools:node="remove" />""")
    }
}

private fun detail(r: Request) = if (r.detail.isEmpty()) "" else ", ${r.detail}"

private fun jsonString(value: String): String = buildString(value.length + 2) {
    append('"')
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
        }
    }
    append('"')
}

/** JSON view of the same report printed by [report], without extra dependencies */
fun toJson(lines: List<Line>, variant: String): String = buildString {
    append("{\"variant\":${jsonString(variant)},\"entries\":[")
    lines.forEachIndexed { index, line ->
        if (index > 0) append(',')
        val libs = line.libraries.joinToString(",") { lib ->
            val via = if (lib.path.size > 1) ",\"through\":${jsonString(lib.path.first())}" else ""
            "{\"name\":${jsonString(lib.name)}$via}"
        }
        append("{\"kind\":${jsonString(line.request.kind)},\"name\":${jsonString(line.request.name)}")
        if (line.request.detail.isNotEmpty()) append(",\"detail\":${jsonString(line.request.detail)}")
        append(",\"sensitive\":${line.request.isSensitive()},\"ownApp\":${line.ownApp},\"libraries\":[$libs]}")
    }
    append("]}\n")
}

/** The file that is kept in git */
fun toFile(requests: Set<Request>) = "# What the app asks for. Made by permblame: ./gradlew savePermissions\n" + requests.sorted().joinToString("") { "$it\n" }

fun fromFile(text: String): Set<String> = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()

/** null when nothing has changed */
fun difference(saved: Set<String>, lines: List<Line>): String? {
    val now = lines.associateBy { it.request.toString() }
    val new = now.keys - saved
    val gone = saved - now.keys
    if (new.isEmpty() && gone.isEmpty()) return null
    return buildString {
        for (key in new) {
            val line = now.getValue(key)
            val who = listOfNotNull("your own manifest".takeIf { line.ownApp }) +
                line.libraries.map { it.name + if (it.path.size > 1) " (through ${it.path.first()})" else "" }
            appendLine("  new   $key" + if (line.request.isSensitive()) "   (!)" else "")
            appendLine("        from ${who.ifEmpty { listOf("the build itself") }.joinToString(", ")}")
        }
        for (key in gone) appendLine("  gone  $key")
    }
}

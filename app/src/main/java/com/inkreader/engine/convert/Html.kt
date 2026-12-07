package com.inkreader.engine.convert

internal fun StringBuilder.appendEscaped(s: CharSequence): StringBuilder {
    for (c in s) when (c) {
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '&' -> append("&amp;")
        '"' -> append("&quot;")
        else -> append(c)
    }
    return this
}

internal fun htmlDocument(title: String?, body: String) = buildString {
    append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"/>")
    if (title != null) append("<title>").appendEscaped(title).append("</title>")
    append("</head><body>").append(body).append("</body></html>")
}

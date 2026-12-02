package com.kilomote.tv.net

import org.json.JSONObject

fun frameErrorText(frame: JSONObject): String? =
    frame.optJSONObject("payload")?.optString("errorText")?.takeIf { it.isNotEmpty() }
        ?: frame.optString("error").takeIf { it.isNotEmpty() }

fun isPermissionError(message: String) =
    message.trimStart().startsWith("401") || message.contains("insufficient permission", ignoreCase = true)

fun responseFailed(frame: JSONObject): Boolean {
    val payload = frame.optJSONObject("payload")
    if (payload?.has("returnValue") == true) return !payload.optBoolean("returnValue", true)
    return frame.optString("error").isNotEmpty()
}

enum class KeyboardFocus { UNKNOWN, FIELD, NO_FIELD }

fun keyboardFocusOf(frame: JSONObject): KeyboardFocus {
    if (frame.optString("type") == "error") return KeyboardFocus.UNKNOWN
    val payload = frame.optJSONObject("payload") ?: return KeyboardFocus.UNKNOWN
    if (!payload.optBoolean("returnValue", true)) return KeyboardFocus.UNKNOWN
    val widget = payload.optJSONObject("currentWidget") ?: return KeyboardFocus.UNKNOWN
    if (!widget.has("focus")) return KeyboardFocus.UNKNOWN
    return if (widget.optBoolean("focus")) KeyboardFocus.FIELD else KeyboardFocus.NO_FIELD
}

fun keyboardTextLengthOf(frame: JSONObject): Int? {
    if (frame.optString("type") == "error") return null
    val widget = frame.optJSONObject("payload")?.optJSONObject("currentWidget") ?: return null
    return if (widget.has("surroundingTextLength")) widget.optInt("surroundingTextLength") else null
}

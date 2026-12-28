package com.vk.interiornotes.util

/** Input validation helpers for names, phone numbers, emails and websites. Returns null when valid, or an error message. */
object Validators {

    private val EMAIL_RE = Regex("""^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$""")
    private val URL_RE = Regex("""^(https?://)?([A-Za-z0-9-]+\.)+[A-Za-z]{2,}(/.*)?$""")
    private val HANDLE_RE = Regex("""^@[A-Za-z0-9._]{2,30}$""")
    private val HAS_ALNUM = Regex("""[A-Za-z0-9\p{L}]""")

    fun requiredName(raw: String, label: String = "Name"): String? {
        val s = raw.trim()
        return when {
            s.isEmpty() -> "$label is required"
            !HAS_ALNUM.containsMatchIn(s) -> "Enter a valid $label"
            else -> null
        }
    }

    fun optionalName(raw: String, label: String = "Name"): String? {
        if (raw.isEmpty()) return null
        val s = raw.trim()
        return when {
            s.isEmpty() -> "$label cannot be only spaces"
            !HAS_ALNUM.containsMatchIn(s) -> "Enter a valid $label"
            else -> null
        }
    }

    fun phone(raw: String): String? {
        if (raw.isEmpty()) return null
        val s = raw.trim()
        if (s.isEmpty()) return "Phone cannot be only spaces"
        if (s.any { it.isLetter() }) return "Phone number cannot contain letters"
        val digits = s.count { it.isDigit() }
        return if (digits in 7..15) null else "Enter a valid phone number (7–15 digits)"
    }

    fun email(raw: String): String? {
        if (raw.isEmpty()) return null
        val s = raw.trim()
        if (s.isEmpty()) return "Email cannot be only spaces"
        return if (EMAIL_RE.matches(s)) null else "Enter a valid email (e.g. name@gmail.com)"
    }

    fun website(raw: String): String? {
        if (raw.isEmpty()) return null
        val s = raw.trim()
        if (s.isEmpty()) return "Website cannot be only spaces"
        if (s.any { it.isWhitespace() }) return "Website cannot contain spaces"
        return if (URL_RE.matches(s) || HANDLE_RE.matches(s)) null else "Enter a valid website or @instagram"
    }
}

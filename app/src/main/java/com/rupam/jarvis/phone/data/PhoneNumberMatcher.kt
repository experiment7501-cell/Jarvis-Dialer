package com.rupam.jarvis.phone.data

/**
 * Single source of truth for strict, carrier-safe phone number normalization and equivalence.
 *
 * Prevents false Caller ID matches where shortcodes (e.g., `198`, `121`, `199`, `100`),
 * USSD/MMI codes (`*121#`, `*#06#`), toll-free numbers (`1800...`), or 7-digit landlines
 * accidentally match unrelated 10/12-digit contacts (such as `+91 98...` containing `"198"`).
 */
object PhoneNumberMatcher {

    /**
     * Returns true for USSD/MMI network service codes containing `*` or `#`.
     * These must never match personal contacts.
     */
    fun isUssdOrMmiCode(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.contains('*') || trimmed.contains('#')
    }

    /**
     * Returns true for short service/helpline numbers (2..6 digits, e.g. 198, 199, 121, 112, 1909).
     */
    fun isShortServiceCode(raw: String): Boolean {
        if (isUssdOrMmiCode(raw)) return false
        val digits = normalizeDigits(raw)
        return digits.length in 2..6
    }

    /**
     * Returns true for standard toll-free prefixes (e.g. 1800..., 1860..., 0800...).
     */
    fun isTollFreeDigits(digits: String): Boolean {
        return digits.length >= 10 &&
            (digits.startsWith("1800") || digits.startsWith("1860") || digits.startsWith("0800"))
    }

    /**
     * Extracts pure ASCII digits `0..9`. Returns empty string for USSD/MMI codes so `*121#`
     * can never be normalized into `"121"` and falsely matched against contacts.
     */
    fun normalizeDigits(raw: String): String {
        if (raw.isBlank() || isUssdOrMmiCode(raw)) return ""
        return raw.filter { it in '0'..'9' }
    }

    /**
     * Strips international exit prefix (`00`) or single domestic trunk `0` (on 11-digit numbers)
     * for clean comparison without corrupting toll-free numbers or shortcodes.
     */
    private fun stripLeadingExitOrTrunkZero(digits: String): String {
        if (digits.isEmpty() || isTollFreeDigits(digits)) return digits
        if (digits.startsWith("00") && digits.length >= 12) {
            return digits.substring(2)
        }
        if (digits.startsWith("0") && digits.length == 11) {
            return digits.substring(1)
        }
        return digits
    }

    /**
     * Produces a collision-safe canonical grouping key for Recents collapsing, Favorites/Frequents
     * aggregation, and fast Set/Map lookups:
     * - Private/blank -> `""`
     * - USSD (`*121#`) -> `"ussd:*121#"`
     * - Shortcodes & landlines (< 10 digits) -> `"short:<exact_digits>"`
     * - Toll-free (`1800...`) -> `"toll:<exact_digits>"`
     * - Standard mobile/national numbers (>= 10 digits) -> `"nat:<last_10_digits>"`
     */
    fun canonicalKey(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (isUssdOrMmiCode(trimmed)) {
            return "ussd:${trimmed.filterNot { it.isWhitespace() }}"
        }
        val digits = normalizeDigits(trimmed)
        if (digits.isEmpty()) return ""
        if (isTollFreeDigits(digits)) return "toll:$digits"
        val cleaned = stripLeadingExitOrTrunkZero(digits)
        if (cleaned.length < 10) return "short:$cleaned"
        return "nat:${cleaned.takeLast(10)}"
    }

    /**
     * Strict equivalence check between two raw or normalized phone numbers.
     *
     * Rules:
     * 1. Blank or USSD/MMI codes never match contacts (`false`).
     * 2. Exact digit equality always matches (`true`), including explicit saved shortcodes (`"198" == "198"`).
     * 3. Toll-free numbers (`1800...`, `1860...`, `0800...`) require exact digit equality.
     * 4. Numbers shorter than 10 digits (shortcodes like `198` or 7-digit landlines like `2345678`)
     *    require exact digit equality — they NEVER match a 10+ digit number via substring or suffix.
     * 5. For 10+ digit numbers:
     *    - If BOTH carry explicit international country codes (> 10 digits after stripping `00`/trunk `0`),
     *      their full international digit strings must match (prevents `+1 9830162045` matching `+91 9830162045`).
     *    - If at least one is a 10-digit national number (e.g. `9830162045` or `09830162045`),
     *      they match iff their 10-digit national suffixes are identical.
     */
    fun areSameNumber(first: String, second: String): Boolean {
        if (first.isBlank() || second.isBlank()) return false
        if (isUssdOrMmiCode(first) || isUssdOrMmiCode(second)) return false

        val d1 = normalizeDigits(first)
        val d2 = normalizeDigits(second)
        if (d1.isEmpty() || d2.isEmpty()) return false
        if (d1 == d2) return true

        if (isTollFreeDigits(d1) || isTollFreeDigits(d2)) return false

        val c1 = stripLeadingExitOrTrunkZero(d1)
        val c2 = stripLeadingExitOrTrunkZero(d2)
        if (c1 == c2) return true

        // Shortcodes (< 10 digits) and local 7-9 digit numbers never suffix-match longer numbers
        if (c1.length < 10 || c2.length < 10) return false

        // Both have explicit country codes -> require full international match
        if (c1.length > 10 && c2.length > 10) return false

        // One is 10-digit national, the other has country code (11..15 digits) -> compare national 10 digits
        return c1.takeLast(10) == c2.takeLast(10)
    }

    /**
     * Finds the best matching contact from a list using strict exact-first, then canonical national match.
     */
    fun findBestMatchingContact(phoneNumber: String, contacts: List<ContactEntity>): ContactEntity? {
        if (phoneNumber.isBlank() || isUssdOrMmiCode(phoneNumber)) return null
        val norm = normalizeDigits(phoneNumber)
        if (norm.isEmpty()) return null

        // Pass 1: exact normalized match
        contacts.firstOrNull { it.normalizedNumber == norm }?.let { return it }

        // Pass 2: strict canonical match (handles +91 / 0 / formatting safely)
        return contacts.firstOrNull { areSameNumber(phoneNumber, it.phoneNumber) || areSameNumber(norm, it.normalizedNumber) }
    }

    /**
     * Clean subtitle for unsaved numbers shown on the In-Call screen.
     */
    fun unsavedNumberSubtitle(phoneNumber: String): String {
        return when {
            phoneNumber.isBlank() -> "Private Number"
            isUssdOrMmiCode(phoneNumber) -> "Network Service Code"
            isShortServiceCode(phoneNumber) -> "Service / Helpline"
            isTollFreeDigits(normalizeDigits(phoneNumber)) -> "Toll-Free Number"
            else -> "Unknown Number"
        }
    }
}

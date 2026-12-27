package oms.urp3

/** Search only: keep original document references intact for display and export. */
fun financialReferenceKey(value: String): String = buildString(value.length) {
    for (char in value) {
        when {
            char.isWhitespace() || char == '\u00A0' || char == '\u202F' -> continue
            char == '№' && isEmpty() -> continue
            char in '‐'..'—' || char == '−' -> append('-')
            else -> append(char)
        }
    }
}

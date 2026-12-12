package com.example.nvdapocket

/** Pure lookup tables for turning characters into Windows virtual-key codes. No Android classes, so it is unit-testable. */
object KeyCodes {
    const val VK_SHIFT = 0x10
    const val VK_CONTROL = 0x11
    const val VK_INSERT = 0x2D
    const val VK_LWIN = 0x5B

    /** The Windows key and Insert (the NVDA key) are "extended" keys. */
    fun isExtendedModifier(vk: Int) = vk == VK_LWIN || vk == VK_INSERT

    /** Returns (virtual key, needs Shift) for a character on a US keyboard, or null when it cannot be typed as keys. */
    fun charToKey(c: Char): Pair<Int, Boolean>? {
        if (c in 'a'..'z') return Pair(c.uppercaseChar().code, false)
        if (c in 'A'..'Z') return Pair(c.code, true)
        if (c in '0'..'9') return Pair(c.code, false)
        val shiftedDigits = ")!@#$%^&*("
        val i = shiftedDigits.indexOf(c); if (i >= 0) return Pair('0'.code + i, true)
        return when (c) {
            ' ' -> Pair(0x20, false); '\n' -> Pair(0x0D, false); '\t' -> Pair(0x09, false)
            '-' -> Pair(0xBD, false); '_' -> Pair(0xBD, true)
            '=' -> Pair(0xBB, false); '+' -> Pair(0xBB, true)
            '[' -> Pair(0xDB, false); '{' -> Pair(0xDB, true)
            ']' -> Pair(0xDD, false); '}' -> Pair(0xDD, true)
            '\\' -> Pair(0xDC, false); '|' -> Pair(0xDC, true)
            ';' -> Pair(0xBA, false); ':' -> Pair(0xBA, true)
            '\'' -> Pair(0xDE, false); '"' -> Pair(0xDE, true)
            ',' -> Pair(0xBC, false); '<' -> Pair(0xBC, true)
            '.' -> Pair(0xBE, false); '>' -> Pair(0xBE, true)
            '/' -> Pair(0xBF, false); '?' -> Pair(0xBF, true)
            '`' -> Pair(0xC0, false); '~' -> Pair(0xC0, true)
            else -> null
        }
    }

    fun canType(c: Char): Boolean = charToKey(c) != null
}

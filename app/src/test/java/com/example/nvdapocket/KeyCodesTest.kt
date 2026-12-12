package com.example.nvdapocket

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyCodesTest {
    @Test fun lowercaseLettersNeedNoShift() = assertEquals(Pair(0x41, false), KeyCodes.charToKey('a'))
    @Test fun uppercaseLettersNeedShift() = assertEquals(Pair(0x41, true), KeyCodes.charToKey('A'))
    @Test fun digitsNeedNoShift() = assertEquals(Pair(0x31, false), KeyCodes.charToKey('1'))
    @Test fun shiftedDigitRowUsesTheDigitKey() {
        assertEquals(Pair(0x31, true), KeyCodes.charToKey('!'))
        assertEquals(Pair(0x30, true), KeyCodes.charToKey(')'))
    }
    @Test fun punctuationKeys() {
        assertEquals(Pair(0xBC, false), KeyCodes.charToKey(','))
        assertEquals(Pair(0xBF, true), KeyCodes.charToKey('?'))
        assertEquals(Pair(0xDE, true), KeyCodes.charToKey('"'))
    }
    @Test fun whitespaceKeys() {
        assertEquals(Pair(0x20, false), KeyCodes.charToKey(' '))
        assertEquals(Pair(0x0D, false), KeyCodes.charToKey('\n'))
        assertEquals(Pair(0x09, false), KeyCodes.charToKey('\t'))
    }
    @Test fun accentedAndArabicLettersCannotBeTyped() {
        assertNull(KeyCodes.charToKey('é'))
        assertNull(KeyCodes.charToKey('ع'))
        assertFalse(KeyCodes.canType('ع'))
        assertTrue(KeyCodes.canType('z'))
    }
    @Test fun windowsKeyAndInsertAreExtended() {
        assertTrue(KeyCodes.isExtendedModifier(KeyCodes.VK_LWIN))
        assertTrue(KeyCodes.isExtendedModifier(KeyCodes.VK_INSERT))
        assertFalse(KeyCodes.isExtendedModifier(KeyCodes.VK_CONTROL))
    }
}

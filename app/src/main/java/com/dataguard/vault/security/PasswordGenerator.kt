package com.dataguard.vault.security

import java.security.SecureRandom

object PasswordGenerator {
    // Look-alikes (l, I, 1, O, 0) are left out so a password can be typed by hand.
    private const val LOWER = "abcdefghijkmnopqrstuvwxyz"
    private const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val DIGITS = "23456789"
    private const val SYMBOLS = "!@#$%&*+-=?_"

    /** Random password with at least one character of every chosen kind. */
    fun generate(length: Int, symbols: Boolean = true): String {
        val sets = listOfNotNull(LOWER, UPPER, DIGITS, SYMBOLS.takeIf { symbols })
        require(length >= sets.size)
        val random = SecureRandom()
        val all = sets.joinToString("")
        val chars = sets.map { it[random.nextInt(it.length)] } +
            List(length - sets.size) { all[random.nextInt(all.length)] }
        return chars.toMutableList().apply { shuffle(random) }.joinToString("")
    }
}

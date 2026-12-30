package com.vevolei.shared.domain

import kotlin.random.Random

object PinValidator {
    const val PIN_LENGTH = 4

    fun isValidFormat(pin: String): Boolean =
        pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }

    fun matches(expectedPin: String, providedPin: String): Boolean {
        if (!isValidFormat(expectedPin) || !isValidFormat(providedPin)) return false
        var diff = 0
        for (i in 0 until PIN_LENGTH) {
            diff = diff or (expectedPin[i].code xor providedPin[i].code)
        }
        return diff == 0
    }

    fun generatePin(random: Random = Random.Default): String {
        val number = random.nextInt(0, 10_000)
        return number.toString().padStart(PIN_LENGTH, '0')
    }
}

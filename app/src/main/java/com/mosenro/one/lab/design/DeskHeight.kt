package com.mosenro.one.lab.design

internal fun parseDeskHeight(text: String): Int? =
    text.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toIntOrNull()?.takeIf { it > 0 }

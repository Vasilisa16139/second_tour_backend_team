package ru.nto.team

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

object RequestValidation {
    private val codePattern = Regex("^[A-Za-z0-9]{4}$")
    private val dateShape = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}$")
    private val dateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)

    fun isValidCode(code: String): Boolean = codePattern.matches(code)

    fun parseDateTime(value: String): LocalDateTime? {
        if (!dateShape.matches(value)) return null
        return try {
            LocalDateTime.parse(value, dateFormatter)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun trim(value: String?): String? = value?.trim()
}

package ru.nto.team

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

@Service
class RequestService(
    private val staffs: StaffRepository,
    private val requests: PassRequestRepository,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun list(code: String, status: String?): List<RequestListDto> {
        requireStaff(code)
        val filter = status?.let { value ->
            RequestStatus.entries.firstOrNull { it.name == value } ?: throw ApiException(400, "Invalid status")
        }
        val rows = if (filter == null) {
            requests.findAllByHostCode(code)
        } else {
            requests.findAllByHostCodeAndStatus(code, filter)
        }
        return rows.map { it.toListDto() }
    }

    @Transactional(readOnly = true)
    fun details(code: String, id: Long): RequestDetailsDto {
        requireStaff(code)
        val request = requests.findOwned(id, code) ?: throw ApiException(404, "Request not found")
        return request.toDetailsDto()
    }

    @Transactional
    fun create(code: String, body: CreateRequestBody): RequestDetailsDto {
        val staff = requireStaff(code)
        val now = LocalDateTime.now(clock)
        val input = validateCreate(body, now)

        val duplicate = requests.countOverlapping(
            hostId = staff.id!!,
            phone = input.phone,
            statuses = listOf(RequestStatus.PENDING, RequestStatus.APPROVED),
            newFrom = input.validFrom,
            newTo = input.validTo,
        )
        if (duplicate > 0) throw ApiException(409, "Duplicate request")

        val request = PassRequest(
            host = staff,
            fullName = input.fullName,
            phone = input.phone,
            organization = input.organization,
            purpose = input.purpose,
            validFrom = input.validFrom,
            validTo = input.validTo,
            status = RequestStatus.PENDING,
            comment = null,
            createdAt = now.truncatedTo(ChronoUnit.SECONDS),
            updatedAt = now.truncatedTo(ChronoUnit.SECONDS),
        )
        requests.save(request)
        return request.toDetailsDto()
    }

    @Transactional
    fun cancel(code: String, id: Long): RequestDetailsDto {
        requireStaff(code)
        val request = requests.findOwned(id, code) ?: throw ApiException(404, "Request not found")
        if (request.status != RequestStatus.PENDING) throw ApiException(409, "Invalid status transition")

        request.status = RequestStatus.CANCELLED
        request.updatedAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS)
        requests.save(request)
        return request.toDetailsDto()
    }

    @Transactional
    fun decide(id: Long, body: DecisionBody): RequestDetailsDto {
        val request = requests.findById(id).orElse(null) ?: throw ApiException(404, "Request not found")

        val rawStatus = body.status?.trim()
        val target = when (rawStatus) {
            "APPROVED" -> RequestStatus.APPROVED
            "REJECTED" -> RequestStatus.REJECTED
            else -> null
        }
        val comment = body.comment?.trim()

        val errors = linkedMapOf<String, String>()
        if (target == null) {
            errors["status"] = "Недопустимый статус"
        }
        if (target == RequestStatus.REJECTED && (comment.isNullOrEmpty() || comment.length > 500)) {
            errors["comment"] = "Комментарий обязателен и должен содержать от 1 до 500 символов"
        }
        if (errors.isNotEmpty()) throw ValidationException(errors)

        if (request.status != RequestStatus.PENDING) throw ApiException(409, "Invalid status transition")

        request.status = target!!
        request.comment = if (target == RequestStatus.REJECTED) comment else null
        request.updatedAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS)
        requests.save(request)
        return request.toDetailsDto()
    }

    private fun requireStaff(code: String): Staff {
        if (!RequestValidation.isValidCode(code)) throw ApiException(400, "Invalid code format")
        return staffs.findByCode(code) ?: throw ApiException(401, "Unauthorized")
    }

    private fun validateCreate(body: CreateRequestBody, now: LocalDateTime): ValidatedCreate {
        val errors = linkedMapOf<String, String>()

        val fullName = RequestValidation.trim(body.fullName)
        if (fullName == null || fullName.length !in 5..150) {
            errors["fullName"] = "ФИО должно содержать от 5 до 150 символов"
        }

        val phone = RequestValidation.trim(body.phone)
        if (phone == null || !Regex("^\\+7[0-9]{10}$").matches(phone)) {
            errors["phone"] = "Телефон должен иметь формат +7 и 10 цифр"
        }

        val organization = RequestValidation.trim(body.organization)?.takeIf { it.isNotEmpty() }
        if (organization != null && organization.length > 150) {
            errors["organization"] = "Организация не должна превышать 150 символов"
        }

        val purpose = RequestValidation.trim(body.purpose)
        if (purpose == null || purpose.length !in 5..200) {
            errors["purpose"] = "Цель должна содержать от 5 до 200 символов"
        }

        val validFromRaw = RequestValidation.trim(body.validFrom)
        val validFrom = validFromRaw?.let { RequestValidation.parseDateTime(it) }
        when {
            validFromRaw == null -> errors["validFrom"] = "Обязательное поле"
            validFrom == null -> errors["validFrom"] = "Некорректная дата"
            validFrom.isBefore(now) -> errors["validFrom"] = "Начало не может быть в прошлом"
        }

        val validToRaw = RequestValidation.trim(body.validTo)
        val validTo = validToRaw?.let { RequestValidation.parseDateTime(it) }
        when {
            validToRaw == null -> errors["validTo"] = "Обязательное поле"
            validTo == null -> errors["validTo"] = "Некорректная дата"
        }
        if (validFrom != null && validTo != null) {
            if (!validTo.isAfter(validFrom)) {
                errors["validTo"] = "Окончание должно быть позже начала"
            } else if (validTo.toLocalDate() != validFrom.toLocalDate()) {
                errors["validTo"] = "Окончание должно быть в тот же день"
            }
        }

        if (errors.isNotEmpty()) throw ValidationException(errors)

        return ValidatedCreate(
            fullName = fullName!!,
            phone = phone!!,
            organization = organization,
            purpose = purpose!!,
            validFrom = validFrom!!,
            validTo = validTo!!,
        )
    }

    private data class ValidatedCreate(
        val fullName: String,
        val phone: String,
        val organization: String?,
        val purpose: String,
        val validFrom: LocalDateTime,
        val validTo: LocalDateTime,
    )

    private fun PassRequest.toListDto() = RequestListDto(
        id = id!!,
        fullName = fullName,
        validFrom = validFrom,
        validTo = validTo,
        status = status,
    )

    private fun PassRequest.toDetailsDto() = RequestDetailsDto(
        id = id!!,
        fullName = fullName,
        phone = phone,
        organization = organization,
        purpose = purpose,
        validFrom = validFrom,
        validTo = validTo,
        status = status,
        comment = comment,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

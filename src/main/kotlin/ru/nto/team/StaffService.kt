package ru.nto.team

import org.springframework.stereotype.Service

@Service
class StaffService(private val staffs: StaffRepository) {
    fun profile(code: String): ProfileDto {
        if (!RequestValidation.isValidCode(code)) throw ApiException(400, "Invalid code format")
        val staff = staffs.findByCode(code) ?: throw ApiException(401, "Unauthorized")
        return ProfileDto(name = staff.fullName)
    }
}

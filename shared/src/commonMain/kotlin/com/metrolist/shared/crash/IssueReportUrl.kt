package com.metrolist.shared.crash

import com.metrolist.shared.constants.PROJECT_URL

private const val HEX_DIGITS = "0123456789ABCDEF"

fun buildIssueReportUrl(
    version: String,
    deviceDetails: String,
): String =
    "$PROJECT_URL/issues/new?template=issue.yml&version=${percentEncodeQueryValue(version)}" +
        "&device-details=${percentEncodeQueryValue(deviceDetails)}"

fun percentEncodeQueryValue(value: String): String {
    val bytes = value.encodeToByteArray()
    val encoded = StringBuilder(bytes.size)
    for (byte in bytes) {
        val code = byte.toInt() and 0xFF
        val unreserved =
            code in 0x41..0x5A ||
                code in 0x61..0x7A ||
                code in 0x30..0x39 ||
                code == 0x2D ||
                code == 0x2E ||
                code == 0x5F ||
                code == 0x7E
        if (unreserved) {
            encoded.append(code.toChar())
        } else {
            encoded.append('%')
            encoded.append(HEX_DIGITS[code ushr 4])
            encoded.append(HEX_DIGITS[code and 0x0F])
        }
    }
    return encoded.toString()
}

fun formatDeviceDetails(
    manufacturer: String,
    model: String,
    androidRelease: String,
): String {
    val cleanManufacturer = manufacturer.trim()
    val cleanModel = model.trim()
    val cleanRelease = androidRelease.trim()
    val deviceName =
        when {
            cleanManufacturer.isEmpty() -> cleanModel
            cleanModel.isEmpty() -> cleanManufacturer
            cleanModel.startsWith(cleanManufacturer, ignoreCase = true) -> cleanModel
            else -> "$cleanManufacturer $cleanModel"
        }
    return when {
        cleanRelease.isEmpty() -> deviceName
        deviceName.isEmpty() -> "Android $cleanRelease"
        else -> "$deviceName, Android $cleanRelease"
    }
}

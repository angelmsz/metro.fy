package com.metrolist.shared.crash

import com.metrolist.shared.constants.PROJECT_URL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IssueReportUrlTest {
    @Test
    fun issueReportUrlEncodesVersionAndDeviceDetails() {
        val url =
            buildIssueReportUrl(
                version = "14.2.0+1 & beta=2",
                deviceDetails = "Google Pixel 7, Android 14 Añadido",
            )

        assertEquals(
            "$PROJECT_URL/issues/new?template=issue.yml" +
                "&version=14.2.0%2B1%20%26%20beta%3D2" +
                "&device-details=Google%20Pixel%207%2C%20Android%2014%20A%C3%B1adido",
            url,
        )
        assertTrue(url.startsWith("$PROJECT_URL/issues/new?"))
        assertTrue(url.contains("template=issue.yml&version="))
        assertTrue(url.contains("&device-details="))
        assertFalse(url.contains("logs="))
    }

    @Test
    fun deviceDetailsDoNotRepeatManufacturer() {
        assertEquals(
            "Google Pixel 7, Android 14",
            formatDeviceDetails(manufacturer = "Google", model = "Pixel 7", androidRelease = "14"),
        )
        assertEquals(
            "Google Pixel 7, Android 14",
            formatDeviceDetails(manufacturer = "google", model = "Google Pixel 7", androidRelease = "14"),
        )
        assertEquals(
            "Pixel 7",
            formatDeviceDetails(manufacturer = " ", model = "  Pixel 7 ", androidRelease = " "),
        )
        assertEquals(
            "Samsung Galaxy S24",
            formatDeviceDetails(manufacturer = "Samsung", model = "Galaxy S24", androidRelease = ""),
        )
    }
}

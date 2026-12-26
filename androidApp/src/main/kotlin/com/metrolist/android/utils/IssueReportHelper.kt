package com.metrolist.android.utils

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.net.toUri
import com.metrolist.android.BuildConfig
import com.metrolist.shared.crash.buildIssueReportUrl
import com.metrolist.shared.crash.formatDeviceDetails

internal fun buildAndroidIssueReportUrl(): String =
    buildIssueReportUrl(
        version = BuildConfig.VERSION_NAME,
        deviceDetails =
            formatDeviceDetails(
                manufacturer = Build.MANUFACTURER.orEmpty(),
                model = Build.MODEL.orEmpty(),
                androidRelease = Build.VERSION.RELEASE.orEmpty(),
            ),
    )

internal fun openIssueReport(context: Context): Boolean =
    context.startActivitySafely(Intent(Intent.ACTION_VIEW, buildAndroidIssueReportUrl().toUri()))

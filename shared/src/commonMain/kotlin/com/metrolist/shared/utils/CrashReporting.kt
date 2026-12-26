package com.metrolist.shared.utils

import com.metrolist.shared.BuildConfig
import com.metrolist.shared.constants.SENTRY_DSN

fun isCrashReportingAvailable(appVersion: String = BuildConfig.APP_VERSION): Boolean = SENTRY_DSN.isNotEmpty() && '+' !in appVersion

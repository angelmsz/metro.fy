package com.metrolist.shared.api.lastfm

val isLastFmSupported: Boolean get() = platformIsLastFmSupported

internal expect val platformIsLastFmSupported: Boolean

internal expect val platformLastFmApiKey: String

internal expect val platformLastFmSecret: String

package com.mosenro.one.lab.office

import android.content.Context

// No native dependency or model is required on a clean, offline system-only build.
internal val offlineDecoderFactory: ((Context) -> OfflineDecoder)? = null

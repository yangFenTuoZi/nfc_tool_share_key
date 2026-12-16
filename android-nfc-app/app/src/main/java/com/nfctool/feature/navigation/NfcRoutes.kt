package com.nfctool.feature.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object ScanRoute : NavKey

@Serializable
data object RecordsRoute : NavKey

@Serializable
data class RecordDetailRoute(val uid: String) : NavKey

package com.curbspot.app.domain

import com.curbspot.app.domain.model.SearchTarget
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow

/** Hands a saved address from another screen to the Search screen. */
@Singleton
class SearchRequests @Inject constructor() {
    val pending = MutableStateFlow<SearchTarget?>(null)
}

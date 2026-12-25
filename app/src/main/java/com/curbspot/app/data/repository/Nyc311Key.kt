package com.curbspot.app.data.repository

import android.content.Context
import com.curbspot.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The key for the NYC 311 calendar. A key the person entered in Settings is used first; otherwise
 * the one built in from local.properties, which public releases leave empty. It is kept in the
 * app's private storage on this phone only.
 */
@Singleton
class Nyc311Key @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("keys", Context.MODE_PRIVATE)
    private val _entered = MutableStateFlow(prefs.getString(NAME, null).orEmpty())

    /** What the person entered, or empty. */
    val entered: StateFlow<String> = _entered.asStateFlow()

    /** The key in use, or empty if there is none. */
    fun current(): String = _entered.value.ifBlank { BuildConfig.NYC_311_API_KEY }

    fun set(key: String) {
        prefs.edit().putString(NAME, key).apply()
        _entered.value = key
    }

    fun clear() {
        prefs.edit().remove(NAME).apply()
        _entered.value = ""
    }

    /** Whether any key is available, entered or built in. */
    fun available(): Boolean = current().isNotBlank()

    private companion object {
        const val NAME = "nyc311"
    }
}

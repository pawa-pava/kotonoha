package com.pawapava.kotonoha.core

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.core.content.edit

/**
 * App settings in SharedPreferences, the counterpart of UserDefaults in the iOS app. Every key has its
 * default registered in [StudyPrefs.defaults], so readers never need to repeat them.
 */
object Prefs {
    lateinit var sp: SharedPreferences
        private set

    private val defaults = mutableMapOf<String, Any>()

    fun init(context: Context, registered: Map<String, Any>) {
        sp = context.getSharedPreferences("kotonoha", Context.MODE_PRIVATE)
        defaults.putAll(registered)
    }

    fun bool(key: String): Boolean = sp.getBoolean(key, defaults[key] as? Boolean ?: false)
    fun double(key: String): Double {
        val d = defaults[key] as? Number
        return if (sp.contains(key)) Double.fromBits(sp.getLong(key, 0)) else d?.toDouble() ?: 0.0
    }
    fun string(key: String): String? = sp.getString(key, defaults[key] as? String)
    fun int(key: String): Int = sp.getInt(key, (defaults[key] as? Number)?.toInt() ?: 0)
    fun has(key: String) = sp.contains(key)

    fun set(key: String, value: Any?) {
        sp.edit {
            when (value) {
                null -> remove(key)
                is Boolean -> putBoolean(key, value)
                is Double -> putLong(key, value.toRawBits())
                is Float -> putLong(key, value.toDouble().toRawBits())
                is Int -> putInt(key, value)
                is String -> putString(key, value)
                else -> error("Unsupported pref type for $key")
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> get(key: String, sample: T): T = when (sample) {
        is Boolean -> bool(key) as T
        is Double -> double(key) as T
        is Int -> int(key) as T
        is String -> (string(key) ?: sample) as T
        else -> sample
    }
}

/** A setting as Compose state: reads the stored value, writes through, and follows changes made elsewhere. */
@Composable
fun <T> rememberPref(key: String, sample: T): MutableState<T> {
    val state = remember(key) { PrefState(key, mutableStateOf(Prefs.get(key, sample)), sample) }
    DisposableEffect(key) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == key) state.inner.value = Prefs.get(key, sample)
        }
        Prefs.sp.registerOnSharedPreferenceChangeListener(listener)
        onDispose { Prefs.sp.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return state
}

private class PrefState<T>(val key: String, val inner: MutableState<T>, val sample: T) : MutableState<T> {
    override var value: T
        get() = inner.value
        set(v) {
            inner.value = v
            Prefs.set(key, v)
        }
    override fun component1(): T = value
    override fun component2(): (T) -> Unit = { value = it }
}

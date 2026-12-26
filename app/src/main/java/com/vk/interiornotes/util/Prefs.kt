package com.vk.interiornotes.util

import android.content.Context
import com.vk.interiornotes.sketch.LengthUnit

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    var lastUnit: LengthUnit
        get() = runCatching { LengthUnit.valueOf(sp.getString("last_unit", null) ?: "") }.getOrDefault(LengthUnit.MM)
        set(value) = sp.edit().putString("last_unit", value.name).apply()
}

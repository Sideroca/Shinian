package com.sideroca.shinian.core.ui

import org.json.JSONObject

/** JSON 导出前清理 NaN/Infinity（org.json 写非有限浮点会抛 JSONException）；正常有限值零变化。 */
internal object UiJsonNumbers {
    fun finite(v: Float, fallback: Float): Float = if (v.isFinite()) v else fallback

    fun finiteOrNull(v: Float?): Float? = v?.takeIf { it.isFinite() }

    fun put(o: JSONObject, key: String, v: Float, fallback: Float = 0f) {
        o.put(key, finite(v, fallback).toDouble())
    }

    fun putOpt(o: JSONObject, key: String, v: Float?) {
        finiteOrNull(v)?.let { o.put(key, it.toDouble()) }
    }
}

package com.ronincodex.app

import android.content.Context
import android.content.SharedPreferences

/**
 * Persists the screen coordinates the user calibrated for each body part,
 * the rectangle where the in-game damage number is read from, the weapon
 * name currently in use and the last body part that was fired at (so a
 * damage reading can be attributed to the right part/weapon pair).
 */
object CalibrationStore {

    private const val PREFS_NAME = "ronincodex_calibration"

    enum class BodyPart(val label: String) {
        LEG("Нога"), BODY("Тело"), HEAD("Голова")
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun savePoint(context: Context, part: BodyPart, x: Int, y: Int) {
        prefs(context).edit()
            .putInt("${part.name}_x", x)
            .putInt("${part.name}_y", y)
            .apply()
    }

    /** Returns null if that body part has never been calibrated. */
    fun getPoint(context: Context, part: BodyPart): Pair<Int, Int>? {
        val p = prefs(context)
        if (!p.contains("${part.name}_x")) return null
        return p.getInt("${part.name}_x", 0) to p.getInt("${part.name}_y", 0)
    }

    fun saveOcrCorner(context: Context, topLeft: Boolean, x: Int, y: Int) {
        val key = if (topLeft) "ocr_tl" else "ocr_br"
        prefs(context).edit().putInt("${key}_x", x).putInt("${key}_y", y).apply()
    }

    /** Returns the normalized (left, top, right, bottom) rect, or null if not calibrated yet. */
    fun getOcrRect(context: Context): IntArray? {
        val p = prefs(context)
        if (!p.contains("ocr_tl_x") || !p.contains("ocr_br_x")) return null
        val x1 = p.getInt("ocr_tl_x", 0)
        val y1 = p.getInt("ocr_tl_y", 0)
        val x2 = p.getInt("ocr_br_x", 0)
        val y2 = p.getInt("ocr_br_y", 0)
        return intArrayOf(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2))
    }

    fun setWeapon(context: Context, weapon: String) {
        prefs(context).edit().putString("current_weapon", weapon).apply()
    }

    fun getWeapon(context: Context): String =
        prefs(context).getString("current_weapon", "")?.takeIf { it.isNotBlank() } ?: "Неизвестно"

    fun setLastBodyPart(context: Context, part: BodyPart) {
        prefs(context).edit().putString("last_part", part.name).apply()
    }

    fun getLastBodyPart(context: Context): BodyPart {
        val name = prefs(context).getString("last_part", BodyPart.BODY.name)
        return BodyPart.valueOf(name ?: BodyPart.BODY.name)
    }
}

package com.han.launcher.util

import android.icu.util.ChineseCalendar
import android.icu.util.TimeZone
import java.util.Date
import java.util.Locale

/**
 * 农历日期：11月28日 -> 农历十月二十。
 * 用系统自带的 ICU ChineseCalendar，不需要第三方库。
 */
object LunarDate {

    private val MONTHS = arrayOf(
        "正月", "二月", "三月", "四月", "五月", "六月",
        "七月", "八月", "九月", "十月", "冬月", "腊月"
    )

    private val DAYS = arrayOf(
        "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"
    )

    /** 返回如 "十月二十"，闰月返回 "闰四月十五"；失败返回 "" */
    fun format(date: Date): String = runCatching {
        val cal = ChineseCalendar(TimeZone.getTimeZone("Asia/Shanghai"), Locale.CHINA)
        cal.setTime(date)
        val month = cal.get(ChineseCalendar.MONTH)
        val day = cal.get(ChineseCalendar.DAY_OF_MONTH)
        val leap = cal.get(ChineseCalendar.IS_LEAP_MONTH) == 1
        val m = MONTHS.getOrElse(month) { "" }
        val d = DAYS.getOrElse(day - 1) { "" }
        (if (leap) "闰" else "") + m + d
    }.getOrDefault("")
}

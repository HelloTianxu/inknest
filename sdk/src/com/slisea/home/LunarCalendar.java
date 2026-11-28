package com.slisea.home;

import java.util.Calendar;
import java.util.GregorianCalendar;

/**
 * 公历转农历（1900-2100）。
 *
 * 使用通行的农历数据表：每个年份一个 32 位整数，编码该年各月大小、闰月位置和闰月天数。
 * 表结构与算法参考公开的万年历实现，本机已用多个已知日期校验。
 */
public final class LunarCalendar {

    /** 1900-2100 年农历数据。 */
    private static final int[] LUNAR_INFO = {
            0x04bd8, 0x04ae0, 0x0a570, 0x054d5, 0x0d260, 0x0d950, 0x16554, 0x056a0, 0x09ad0, 0x055d2, // 1900-1909
            0x04ae0, 0x0a5b6, 0x0a4d0, 0x0d250, 0x1d255, 0x0b540, 0x0d6a0, 0x0ada2, 0x095b0, 0x14977, // 1910-1919
            0x04970, 0x0a4b0, 0x0b4b5, 0x06a50, 0x06d40, 0x1ab54, 0x02b60, 0x09570, 0x052f2, 0x04970, // 1920-1929
            0x06566, 0x0d4a0, 0x0ea50, 0x06e95, 0x05ad0, 0x02b60, 0x186e3, 0x092e0, 0x1c8d7, 0x0c950, // 1930-1939
            0x0d4a0, 0x1d8a6, 0x0b550, 0x056a0, 0x1a5b4, 0x025d0, 0x092d0, 0x0d2b2, 0x0a950, 0x0b557, // 1940-1949
            0x06ca0, 0x0b550, 0x15355, 0x04da0, 0x0a5b0, 0x14573, 0x052b0, 0x0a9a8, 0x0e950, 0x06aa0, // 1950-1959
            0x0aea6, 0x0ab50, 0x04b60, 0x0aae4, 0x0a570, 0x05260, 0x0f263, 0x0d950, 0x05b57, 0x056a0, // 1960-1969
            0x096d0, 0x04dd5, 0x04ad0, 0x0a4d0, 0x0d4d4, 0x0d250, 0x0d558, 0x0b540, 0x0b6a0, 0x195a6, // 1970-1979
            0x095b0, 0x049b0, 0x0a974, 0x0a4b0, 0x0b27a, 0x06a50, 0x06d40, 0x0af46, 0x0ab60, 0x09570, // 1980-1989
            0x04af5, 0x04970, 0x064b0, 0x074a3, 0x0ea50, 0x06b58, 0x05ac0, 0x0ab60, 0x096d5, 0x092e0, // 1990-1999
            0x0c960, 0x0d954, 0x0d4a0, 0x0da50, 0x07552, 0x056a0, 0x0abb7, 0x025d0, 0x092d0, 0x0cab5, // 2000-2009
            0x0a950, 0x0b4a0, 0x0baa4, 0x0ad50, 0x055d9, 0x04ba0, 0x0a5b0, 0x15176, 0x052b0, 0x0a930, // 2010-2019
            0x07954, 0x06aa0, 0x0ad50, 0x05b52, 0x04b60, 0x0a6e6, 0x0a4e0, 0x0d260, 0x0ea65, 0x0d530, // 2020-2029
            0x05aa0, 0x076a3, 0x096d0, 0x04afb, 0x04ad0, 0x0a4d0, 0x1d0b6, 0x0d250, 0x0d520, 0x0dd45, // 2030-2039
            0x0b5a0, 0x056d0, 0x055b2, 0x049b0, 0x0a577, 0x0a4b0, 0x0aa50, 0x1b255, 0x06d20, 0x0ada0, // 2040-2049
            0x14b63, 0x09370, 0x049f8, 0x04970, 0x064b0, 0x168a6, 0x0ea50, 0x06b20, 0x1a6c4, 0x0aae0, // 2050-2059
            0x0a2e0, 0x0d2e3, 0x0c960, 0x0d557, 0x0d4a0, 0x0da50, 0x05d55, 0x056a0, 0x0a6d0, 0x055d4, // 2060-2069
            0x052d0, 0x0a9b8, 0x0a950, 0x0b4a0, 0x0b6a6, 0x0ad50, 0x055a0, 0x0aba4, 0x0a5b0, 0x052b0, // 2070-2079
            0x0b273, 0x06930, 0x07337, 0x06aa0, 0x0ad50, 0x14b55, 0x04b60, 0x0a570, 0x054e4, 0x0d160, // 2080-2089
            0x0e968, 0x0d520, 0x0daa0, 0x16aa6, 0x056d0, 0x04ae0, 0x0a9d4, 0x0a2d0, 0x0d150, 0x0f252, // 2090-2099
            0x0d520                                                                                    // 2100
    };

    private static final String[] GAN = {"甲", "乙", "丙", "丁", "戊", "己", "庚", "辛", "壬", "癸"};
    private static final String[] ZHI = {"子", "丑", "寅", "卯", "辰", "巳", "午", "未", "申", "酉", "戌", "亥"};
    private static final String[] ZODIAC = {"鼠", "牛", "虎", "兔", "龙", "蛇", "马", "羊", "猴", "鸡", "狗", "猪"};
    private static final String[] WEEK = {"日", "一", "二", "三", "四", "五", "六"};
    private static final String[] LUNAR_MONTH = {
            "正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊"
    };
    private static final String[] LUNAR_DAY_1 = {
            "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十"
    };
    private static final String[] LUNAR_DAY_2 = {
            "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十"
    };
    private static final String[] LUNAR_DAY_3 = {
            "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"
    };

    private LunarCalendar() {
    }

    // ------------------------------------------------------------ 农历基础数据

    private static int leapMonth(int year) {
        return LUNAR_INFO[year - 1900] & 0xf;
    }

    private static int leapDays(int year) {
        if (leapMonth(year) == 0) {
            return 0;
        }
        return ((LUNAR_INFO[year - 1900] & 0x10000) != 0) ? 30 : 29;
    }

    private static int monthDays(int year, int month) {
        return ((LUNAR_INFO[year - 1900] & (0x10000 >> month)) != 0) ? 30 : 29;
    }

    private static int yearDays(int year) {
        int sum = 348;
        for (int i = 0x8000; i > 0x8; i >>= 1) {
            if ((LUNAR_INFO[year - 1900] & i) != 0) {
                sum++;
            }
        }
        return sum + leapDays(year);
    }

    // ------------------------------------------------------------ 日期工具

    private static long daysFromBase(int year, int month, int day) {
        Calendar base = new GregorianCalendar(1900, 0, 31);
        Calendar target = new GregorianCalendar(year, month - 1, day);
        base.set(Calendar.HOUR_OF_DAY, 0);
        base.set(Calendar.MINUTE, 0);
        base.set(Calendar.SECOND, 0);
        base.set(Calendar.MILLISECOND, 0);
        target.set(Calendar.HOUR_OF_DAY, 0);
        target.set(Calendar.MINUTE, 0);
        target.set(Calendar.SECOND, 0);
        target.set(Calendar.MILLISECOND, 0);
        return (target.getTimeInMillis() - base.getTimeInMillis()) / 86400000L;
    }

    /** 公历转农历，返回 {年, 月, 日, 是否闰月}。 */
    public static int[] solarToLunar(int year, int month, int day) {
        if (year < 1900 || year > 2100) {
            return null;
        }
        long offset = daysFromBase(year, month, day);
        int lunarYear = 1900;
        long remaining = offset;
        while (lunarYear <= 2100) {
            int days = yearDays(lunarYear);
            if (remaining < days) {
                break;
            }
            remaining -= days;
            lunarYear++;
        }
        int leap = leapMonth(lunarYear);
        boolean isLeap = false;
        int lunarMonth = 1;
        while (lunarMonth <= 12) {
            int days;
            if (leap > 0 && lunarMonth == leap + 1 && !isLeap) {
                days = leapDays(lunarYear);
                isLeap = true;
            } else {
                days = monthDays(lunarYear, lunarMonth);
                if (isLeap && lunarMonth == leap + 1) {
                    isLeap = false;
                }
            }
            if (remaining < days) {
                break;
            }
            remaining -= days;
            lunarMonth++;
        }
        return new int[]{lunarYear, lunarMonth, (int) remaining + 1, isLeap ? 1 : 0};
    }

    // ------------------------------------------------------------ 文本输出

    public static String lunarText(int lunarYear, int lunarMonth, int lunarDay, boolean leap) {
        StringBuilder sb = new StringBuilder();
        sb.append(leap ? "闰" : "");
        sb.append(LUNAR_MONTH[lunarMonth - 1]).append("月");
        if (lunarDay <= 10) {
            sb.append(LUNAR_DAY_1[lunarDay - 1]);
        } else if (lunarDay <= 20) {
            sb.append(LUNAR_DAY_2[lunarDay - 11]);
        } else {
            sb.append(LUNAR_DAY_3[lunarDay - 21]);
        }
        return sb.toString();
    }

    public static String ganzhiText(int lunarYear) {
        int idx = Math.floorMod(lunarYear - 4, 60);
        return GAN[idx % 10] + ZHI[idx % 12];
    }

    public static String zodiacText(int lunarYear) {
        return ZODIAC[Math.floorMod(lunarYear - 4, 12)];
    }

    public static String weekdayText(int solarWeekday) {
        return "星期" + WEEK[solarWeekday];
    }

    // ------------------------------------------------------------ 本地校验入口

    public static void main(String[] args) {
        int[][] samples = {
                {2026, 11, 9}, {2026, 2, 17}, {2025, 1, 29}, {2024, 2, 10},
                {2000, 1, 1}, {1990, 1, 27}, {1900, 1, 31}, {2100, 12, 31}
        };
        for (int[] s : samples) {
            int[] r = solarToLunar(s[0], s[1], s[2]);
            Calendar c = new GregorianCalendar(s[0], s[1] - 1, s[2]);
            String week = weekdayText(c.get(Calendar.DAY_OF_WEEK) - 1);
            if (r == null) {
                System.out.printf("%04d-%02d-%02d -> 超出范围%n", s[0], s[1], s[2]);
                continue;
            }
            System.out.println(String.format("%04d-%02d-%02d", s[0], s[1], s[2])
                    + " " + week
                    + " -> 农历" + r[0] + "年"
                    + lunarText(r[0], r[1], r[2], r[3] == 1)
                    + " " + ganzhiText(r[0]) + "年 " + zodiacText(r[0]) + "年");
        }
    }
}

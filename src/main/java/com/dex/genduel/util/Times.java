package com.dex.genduel.util;

/** Durations in Vietnamese words and as a clock. */
public final class Times {

    private Times() {
    }

    /** 300 -> "5 phút", 90 -> "1 phút 30 giây", 45 -> "45 giây". */
    public static String words(long seconds) {
        long s = Math.max(0, seconds);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        StringBuilder b = new StringBuilder();
        if (h > 0) b.append(h).append(" giờ");
        if (m > 0) b.append(b.isEmpty() ? "" : " ").append(m).append(" phút");
        if (sec > 0 || b.isEmpty()) b.append(b.isEmpty() ? "" : " ").append(sec).append(" giây");
        return b.toString();
    }

    /** 754 -> "12:34". */
    public static String clock(long seconds) {
        long s = Math.max(0, seconds);
        return String.format("%02d:%02d", s / 60, s % 60);
    }
}

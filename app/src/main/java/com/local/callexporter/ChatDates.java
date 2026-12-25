package com.local.callexporter;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a date label. Returns dd/MM/yyyy, or null when the whole text is not one date. */
final class ChatDates {
    private static final String MONTHS = "janfebmaraprmayjunjulaugsepoctnovdec";
    private static final String MON = "(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.?";
    private static final Pattern NUM = Pattern.compile("(\\d{1,2})\\s?[/.\\-]\\s?(\\d{1,2})\\s?[/.\\-]\\s?(\\d{4}|\\d{2})");
    private static final Pattern ISO = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})");
    private static final Pattern DM = Pattern.compile("(\\d{1,2})(?:st|nd|rd|th)?\\s+" + MON + "(?:,?\\s+(\\d{4}))?");
    private static final Pattern MD = Pattern.compile(MON + "\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s+(\\d{4}))?");
    private static final String[] WEEK = {"sun", "mon", "tue", "wed", "thu", "fri", "sat"};

    static String parse(String raw, long takenAt) {
        String s = raw.toLowerCase(Locale.US).replace('\n', ' ').replaceAll("[\u2022\u00b7|]", " ").trim();
        Calendar taken = Calendar.getInstance();
        taken.setTimeInMillis(takenAt);
        if (s.equals("today")) return show(taken);
        if (s.equals("yesterday")) { taken.add(Calendar.DAY_OF_MONTH, -1); return show(taken); }
        for (int i = 0; i < 7; i++) {
            if (s.matches(WEEK[i] + "(day|sday|nesday|rsday|urday)?")) {
                do taken.add(Calendar.DAY_OF_MONTH, -1); while (taken.get(Calendar.DAY_OF_WEEK) != i + 1);
                return show(taken);
            }
        }
        s = s.replaceFirst("^(mon|tue|wed|thu|fri|sat|sun)[a-z]*,?\\s+", "");
        Matcher m = NUM.matcher(s);
        if (m.matches()) return make(num(m.group(3)), num(m.group(2)), num(m.group(1)), taken);
        m = ISO.matcher(s);
        if (m.matches()) return make(num(m.group(1)), num(m.group(2)), num(m.group(3)), taken);
        m = DM.matcher(s);
        if (m.matches()) return make(m.group(3) == null ? -1 : num(m.group(3)), month(m.group(2)), num(m.group(1)), taken);
        m = MD.matcher(s);
        if (m.matches()) return make(m.group(3) == null ? -1 : num(m.group(3)), month(m.group(1)), num(m.group(2)), taken);
        return null;
    }

    private static int num(String s) { return Integer.parseInt(s); }
    private static int month(String s) { return MONTHS.indexOf(s) / 3 + 1; }

    private static String make(int year, int month, int day, Calendar taken) {
        boolean noYear = year < 0;
        if (noYear) year = taken.get(Calendar.YEAR);
        else if (year < 100) year += 2000;
        GregorianCalendar c = new GregorianCalendar(year, month - 1, day);
        c.setLenient(false);
        try { c.getTimeInMillis(); } catch (IllegalArgumentException e) { return null; }
        if (noYear && c.after(taken)) c.add(Calendar.YEAR, -1);
        if (c.get(Calendar.YEAR) < 2000 || c.after(taken)) return null;
        return show(c);
    }

    private static String show(Calendar c) {
        return String.format(Locale.US, "%02d/%02d/%04d", c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1, c.get(Calendar.YEAR));
    }
}

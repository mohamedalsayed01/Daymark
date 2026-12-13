package dev.daymark.watch;

import java.util.Locale;
import java.util.regex.Pattern;

/** Normalize a private copy for local command matching. Chat always gets the original text. */
final class Arabic {
    static final Locale LOCALE = Locale.forLanguageTag("ar-EG");
    private static final Pattern MARKS = Pattern.compile("[ـً-ْ\u200e\u200f\u061c]");
    private static final String DIGITS = "٠١٢٣٤٥٦٧٨٩";

    private Arabic() {}

    static boolean contains(String text) {
        for (int i = 0; i < text.length(); ++i) {
            char ch = text.charAt(i);
            if (ch >= 'ء' && ch <= 'ي' || ch >= '٠' && ch <= '٩' || ch >= '۰' && ch <= '۹') {
                return true;
            }
        }
        return false;
    }

    static String normalize(String text) {
        String plain = MARKS.matcher(text).replaceAll("")
                .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
                .replace('ى', 'ي').replace('٫', '.').replace('؟', '?');
        StringBuilder normalized = new StringBuilder(plain.length());
        for (int i = 0; i < plain.length(); ++i) {
            char ch = plain.charAt(i);
            int digit = Character.digit(ch, 10);
            normalized.append(digit < 0 ? ch : (char) ('0' + digit));
        }
        return normalized.toString();
    }

    static String number(String value) {
        StringBuilder text = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); ++i) {
            char ch = value.charAt(i);
            if (ch >= '0' && ch <= '9') {
                text.append(DIGITS.charAt(ch - '0'));
            } else {
                text.append(ch == '.' ? '٫' : ch);
            }
        }
        return text.toString();
    }

    static String unit(String symbol) {
        return switch (symbol) {
            case "km" -> "كم";
            case "mi" -> "ميل";
            case "m" -> "متر";
            case "ft" -> "قدم";
            case "kg" -> "كجم";
            case "lb" -> "رطل";
            case "°C" -> "°م";
            case "°F" -> "°ف";
            default -> symbol;
        };
    }

    static String timer(long amount, int unitSeconds) {
        String duration = switch (unitSeconds) {
            case 3600 -> duration(amount, "ساعة", "ساعتين", "ساعات");
            case 60 -> duration(amount, "دقيقة", "دقيقتين", "دقائق");
            default -> duration(amount, "ثانية", "ثانيتين", "ثوانٍ");
        };
        return "ضبط مؤقّت لمدة " + duration + "؟";
    }

    private static String duration(long amount, String one, String two, String few) {
        if (amount == 1) {
            return one;
        }
        if (amount == 2) {
            return two;
        }
        long last = amount % 100;
        return number(Long.toString(amount)) + " " + (last >= 3 && last <= 10 ? few : one);
    }
}

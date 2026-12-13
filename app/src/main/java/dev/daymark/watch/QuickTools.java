package dev.daymark.watch;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only a complete user request can select a tool. Model output never enters this parser. */
final class QuickTools {
    enum Kind { ANSWER, TIMER, ERROR }

    record Result(Kind kind, String text, int seconds) {
        static Result answer(String text) {
            return new Result(Kind.ANSWER, text, 0);
        }

        static Result error(String text) {
            return new Result(Kind.ERROR, text, 0);
        }
    }

    private static final String NUMBER = "([+-]?(?:[0-9]{1,12}(?:\\.[0-9]{1,8})?|\\.[0-9]{1,8}))";
    private static final String INTRO = "(?:what is |what's |calculate |compute |how much is |احسب |كام |كم )?";
    private static final Pattern MATH = Pattern.compile(INTRO + NUMBER
            + " *(\\+|-|\\*|/|x|×|÷|plus|minus|times|multiplied by|divided by"
            + "|زائد|زايد|ناقص|ضرب|في|قسمة|علي|مقسوم علي) *" + NUMBER);
    private static final Pattern CONVERT = Pattern.compile(
            "(?:convert |what is |what's |حول )?" + NUMBER
                    + " *°?([a-zء-ي]+) (?:in|to|الي|ل) °?([a-zء-ي]+)");
    private static final Pattern TIMER = Pattern.compile(
            "(?:(?:set|start) (?:a )?)?timer (?:for )?(\\d{1,9}|[a-z]+) *(seconds?|minutes?|hours?|secs?|mins?|hrs?|s|m|h)");
    private static final String ARABIC_TIMER_START =
            "(?:(?:اضبط|ظبط|شغل|ابدا) )?(?:ال)?(?:مؤقت|تايمر) (?:لمدة )?";
    private static final Pattern ARABIC_TIMER = Pattern.compile(ARABIC_TIMER_START
                    + "([0-9]{1,9}|[ء-ي]+) *(ثانية|ثواني|ثوان|دقيقة|دقائق|دقايق|ساعة|ساعات)");
    private static final Pattern SHORT_TIMER = Pattern.compile(ARABIC_TIMER_START
            + "(ثانية|ثانيتين|دقيقة|دقيقتين|ساعة|ساعتين)");
    private static final List<String> NUMBERS = List.of("zero", "one", "two", "three", "four",
            "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen",
            "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty");

    private QuickTools() {}

    static Result match(String request, Clock clock, int battery, boolean use24Hour) {
        boolean arabic = Arabic.contains(request);
        String cleaned = arabic ? Arabic.normalize(request) : request;
        String text = cleaned.trim().toLowerCase(Locale.ROOT).replace('’', '\'')
                .replace('−', '-').replaceAll("\\s+", " ").replaceFirst("[?.!]$", "").trim();
        switch (text) {
            case "الساعة", "الساعه", "الوقت", "كم الساعة", "الساعة كام", "الساعه كام",
                    "الساعة كام دلوقتي", "كم الساعة الان", "ما الوقت الان" -> {
                String pattern = use24Hour ? "HH:mm" : "h:mm a";
                return Result.answer(Arabic.number(ZonedDateTime.now(clock).format(
                        DateTimeFormatter.ofPattern(pattern, Arabic.LOCALE))));
            }
            case "التاريخ", "تاريخ اليوم", "ما تاريخ اليوم", "النهارده كام", "النهاردة كام",
                    "النهاردة ايه", "النهارده ايه", "ما هو تاريخ اليوم" -> {
                return Result.answer(Arabic.number(ZonedDateTime.now(clock).format(
                        DateTimeFormatter.ofPattern("EEEE، d MMMM yyyy", Arabic.LOCALE))));
            }
            case "البطارية", "البطاريه", "البطارية كام", "البطاريه كام",
                    "نسبة البطارية", "كم نسبة البطارية", "الشحن كام" -> {
                if (battery < 0 || battery > 100) {
                    return Result.error("نسبة البطارية غير متاحة.");
                }
                return Result.answer("البطارية " + Arabic.number(Integer.toString(battery)) + "٪");
            }
            case "time", "time now", "what time is it", "what's the time", "what is the time" -> {
                String pattern = use24Hour ? "HH:mm" : "h:mm a";
                return Result.answer(ZonedDateTime.now(clock).format(
                        DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)));
            }
            case "date", "today's date", "what's the date", "what is the date",
                    "what day is it", "what's today's date", "what is today's date" -> {
                return Result.answer(ZonedDateTime.now(clock).format(
                        DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)));
            }
            case "battery", "battery level", "battery percentage", "what's my battery",
                    "how much battery is left" -> {
                if (battery < 0 || battery > 100) {
                    return Result.error("Battery level unavailable.");
                }
                return Result.answer(battery + "% battery left");
            }
            default -> {
                Matcher timer = TIMER.matcher(text);
                if (timer.matches()) {
                    return timer(timer.group(1), timer.group(2), arabic);
                }
                Matcher shortTimer = SHORT_TIMER.matcher(text);
                if (shortTimer.matches()) {
                    String unit = shortTimer.group(1);
                    return timer(unit.endsWith("ين") ? "2" : "1", unit, true);
                }
                Matcher arabicTimer = ARABIC_TIMER.matcher(text);
                if (arabicTimer.matches()) {
                    return timer(arabicTimer.group(1), arabicTimer.group(2), true);
                }
                Matcher math = MATH.matcher(text);
                if (math.matches()) {
                    return calculate(new BigDecimal(math.group(1)), math.group(2),
                            new BigDecimal(math.group(3)), arabic);
                }
                Matcher conversion = CONVERT.matcher(text);
                if (conversion.matches()) {
                    return convert(new BigDecimal(conversion.group(1)),
                            unit(conversion.group(2)), unit(conversion.group(3)), arabic);
                }
                return null;
            }
        }
    }

    private static Result timer(String amount, String unit, boolean arabic) {
        long count = switch (amount) {
            case "صفر" -> 0;
            case "واحدة", "واحد" -> 1;
            case "اتنين", "اثنين" -> 2;
            case "ثلاث", "ثلاثة", "تلات", "تلاتة" -> 3;
            case "اربع", "اربعة" -> 4;
            case "خمس", "خمسة" -> 5;
            case "ست", "ستة" -> 6;
            case "سبع", "سبعة" -> 7;
            case "ثمان", "ثمانية" -> 8;
            case "تسع", "تسعة" -> 9;
            case "عشر", "عشرة" -> 10;
            default -> Character.isDigit(amount.charAt(0))
                    ? Long.parseLong(amount) : NUMBERS.indexOf(amount);
        };
        if (count < 0) {
            return null;
        }
        int factor = switch (unit.charAt(0)) {
            case 'h', 'س' -> 3600;
            case 'm', 'د' -> 60;
            default -> 1;
        };
        long seconds = count * factor;
        if (seconds < 1 || seconds > 86400) {
            return Result.error(arabic ? "اختر مدة من ثانية إلى ٢٤ ساعة."
                    : "Choose a timer from 1 second to 24 hours.");
        }
        if (arabic) {
            return new Result(Kind.TIMER, Arabic.timer(count, factor), (int) seconds);
        }
        String label = switch (factor) {
            case 3600 -> "hour";
            case 60 -> "minute";
            default -> "second";
        };
        return new Result(Kind.TIMER, "Set a timer for " + count + " " + label
                + (count == 1 ? "" : "s") + " in Clock?", (int) seconds);
    }

    private static Result calculate(BigDecimal a, String op, BigDecimal b, boolean arabic) {
        BigDecimal result = switch (op) {
            case "+", "plus", "زائد", "زايد" -> a.add(b);
            case "-", "minus", "ناقص" -> a.subtract(b);
            case "x", "*", "×", "times", "multiplied by", "ضرب", "في" -> a.multiply(b);
            case "/", "÷", "divided by", "علي", "قسمة", "مقسوم علي" ->
                    b.signum() == 0 ? null : divide(a, b);
            default -> throw new IllegalArgumentException("Unsupported operator");
        };
        if (result == null) {
            return Result.error(arabic ? "لا يمكن القسمة على صفر." : "Cannot divide by zero.");
        }
        String value = format(result);
        return Result.answer(arabic ? Arabic.number(value) : value);
    }

    private static String unit(String value) {
        return switch (value) {
            case "celsius", "c", "مئوي", "مئوية", "سيليزي" -> "°C";
            case "fahrenheit", "f", "فهرنهايت" -> "°F";
            case "mile", "miles", "ميل", "اميال" -> "mi";
            case "kilometer", "kilometers", "kilometre", "kilometres", "كم", "كيلومتر" -> "km";
            case "meter", "meters", "metre", "metres", "متر", "امتار" -> "m";
            case "foot", "feet", "قدم", "اقدام" -> "ft";
            case "kilogram", "kilograms", "kilo", "kilos", "كيلو", "كيلوجرام", "كجم" -> "kg";
            case "pound", "pounds", "lbs", "رطل", "باوند" -> "lb";
            default -> value;
        };
    }

    private static Result convert(BigDecimal n, String from, String to, boolean arabic) {
        BigDecimal result = switch (from + "/" + to) {
            case "mi/km" -> n.multiply(new BigDecimal("1.609344"));
            case "km/mi" -> divide(n, new BigDecimal("1.609344"));
            case "ft/m" -> n.multiply(new BigDecimal("0.3048"));
            case "m/ft" -> divide(n, new BigDecimal("0.3048"));
            case "lb/kg" -> n.multiply(new BigDecimal("0.45359237"));
            case "kg/lb" -> divide(n, new BigDecimal("0.45359237"));
            case "°C/°F" -> n.multiply(new BigDecimal("1.8")).add(BigDecimal.valueOf(32));
            case "°F/°C" -> divide(n.subtract(BigDecimal.valueOf(32)), new BigDecimal("1.8"));
            default -> null;
        };
        if (result == null) {
            return null;
        }
        return Result.answer(arabic ? Arabic.number(format(result)) + " " + Arabic.unit(to)
                : format(result) + " " + to);
    }

    private static BigDecimal divide(BigDecimal numerator, BigDecimal denominator) {
        return numerator.divide(denominator, 6, RoundingMode.HALF_UP);
    }

    private static String format(BigDecimal number) {
        return number.setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
}

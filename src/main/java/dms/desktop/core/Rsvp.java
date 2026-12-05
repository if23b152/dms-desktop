package dms.desktop.core;

import java.time.Duration;

/** Timing rules for RSVP speed reading (one word at a time at a fixed point). */
public final class Rsvp {

    public static final int MIN_WPM = 100;
    public static final int MAX_WPM = 1000;

    private Rsvp() {
    }

    public static int clampWpm(int wpm) {
        return Math.clamp(wpm, MIN_WPM, MAX_WPM);
    }

    /** How long a word stays on screen; punctuation and long words get extra time. */
    public static Duration delayFor(String word, int wpm) {
        double ms = 60_000.0 / clampWpm(wpm);
        if (!word.isEmpty()) {
            char last = word.charAt(word.length() - 1);
            if (last == '.' || last == '!' || last == '?') {
                ms *= 2.0;
            } else if (last == ',' || last == ';' || last == ':') {
                ms *= 1.5;
            }
        }
        if (word.length() > 8) {
            ms *= 1.2;
        }
        return Duration.ofNanos(Math.round(ms * 1_000_000));
    }

    /** Optimal recognition point: the letter the eye should fix on, highlighted in the reader. */
    public static int focusIndex(String word) {
        int n = word.length();
        if (n <= 1) {
            return 0;
        }
        if (n <= 5) {
            return 1;
        }
        if (n <= 9) {
            return 2;
        }
        if (n <= 13) {
            return 3;
        }
        return 4;
    }
}

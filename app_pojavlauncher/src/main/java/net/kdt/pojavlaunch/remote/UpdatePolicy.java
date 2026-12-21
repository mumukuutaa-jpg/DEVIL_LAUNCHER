package net.kdt.pojavlaunch.remote;

import java.math.BigInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Version precedence and update decisions, independent of Android and Firebase. */
public final class UpdatePolicy {
    private static final Pattern VERSION = Pattern.compile(
            "^[vV]?(0|[1-9][0-9]*)(?:\\.(0|[1-9][0-9]*))?(?:\\.(0|[1-9][0-9]*))?"
                    + "(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?"
                    + "(?:\\+[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?$");

    private UpdatePolicy() { }

    /** Returns null for malformed versions instead of treating them as newer. */
    public static Integer compare(String left, String right) {
        if (left == null || right == null || left.length() > 128 || right.length() > 128) return null;
        Matcher a = VERSION.matcher(left.trim());
        Matcher b = VERSION.matcher(right.trim());
        if (!a.matches() || !b.matches()
                || !validPrerelease(a.group(4)) || !validPrerelease(b.group(4))) return null;
        for (int i = 1; i <= 3; i++) {
            BigInteger x = new BigInteger(a.group(i) == null ? "0" : a.group(i));
            BigInteger y = new BigInteger(b.group(i) == null ? "0" : b.group(i));
            int result = x.compareTo(y);
            if (result != 0) return result;
        }
        String ap = a.group(4), bp = b.group(4);
        if (ap == null || bp == null) return ap == null ? (bp == null ? 0 : 1) : -1;
        String[] as = ap.split("\\."), bs = bp.split("\\.");
        for (int i = 0; i < Math.min(as.length, bs.length); i++) {
            boolean an = as[i].matches("[0-9]+"), bn = bs[i].matches("[0-9]+");
            if ((an && as[i].length() > 1 && as[i].startsWith("0"))
                    || (bn && bs[i].length() > 1 && bs[i].startsWith("0"))) return null;
            int result = an && bn ? new BigInteger(as[i]).compareTo(new BigInteger(bs[i]))
                    : an != bn ? (an ? -1 : 1) : as[i].compareTo(bs[i]);
            if (result != 0) return result;
        }
        return Integer.compare(as.length, bs.length);
    }

    private static boolean validPrerelease(String value) {
        if (value == null) return true;
        for (String part : value.split("\\.")) {
            if (part.matches("[0-9]+") && part.length() > 1 && part.startsWith("0")) return false;
        }
        return true;
    }

    public static Decision evaluate(String installed, String latest, String minimum, boolean force) {
        Integer latestComparison = compare(installed, latest);
        Integer minimumComparison = compare(installed, minimum);
        boolean belowLatest = latestComparison != null && latestComparison < 0;
        boolean belowMinimum = minimumComparison != null && minimumComparison < 0;
        boolean show = belowLatest || belowMinimum;
        return new Decision(show, show && (force || belowMinimum));
    }

    public static final class Decision {
        public final boolean show;
        public final boolean required;
        Decision(boolean show, boolean required) { this.show = show; this.required = required; }
    }
}

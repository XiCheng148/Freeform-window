package app.freeformwindow.sidebar;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class UpdateVersion {
    private static final Pattern VERSION = Pattern.compile("v?([0-9]{1,9})\\.([0-9]{1,9})\\.([0-9]{1,9})");

    static boolean newer(String candidate, String installed) {
        Matcher a = VERSION.matcher(candidate), b = VERSION.matcher(installed);
        if (!a.matches() || !b.matches()) return false;
        for (int i = 1; i <= 3; i++) {
            int result = Integer.compare(Integer.parseInt(a.group(i)), Integer.parseInt(b.group(i)));
            if (result != 0) return result > 0;
        }
        return false;
    }
}

package app.freeformwindow.sidebar;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 判斷鍵盤輸入的目的地，不使用鍵盤本身所在的顯示 ID。 */
final class ImeTarget {
    private static final Pattern DISPLAY = Pattern.compile("mSelfReportedDisplayId=(\\d+)(?=[ },]|$)");

    static boolean isEditing(BufferedReader dump, int display) throws IOException {
        boolean client = false, focused = false, hasFocusedClient = false, shown = false;
        String line;
        while ((line = dump.readLine()) != null) {
            line = line.trim();
            if (line.startsWith("mCurClient=")) client = onDisplay(line, display);
            if (line.startsWith("mFocusedWindowClient=") || line.startsWith("mCurFocusedWindowClient=")) {
                hasFocusedClient = true;
                focused = onDisplay(line, display);
            }
            if (line.equals("mInputShown=true")) shown = true;
            // 可見旗標是 0x2；ACTIVE (0x1) 不代表鍵盤仍在畫面上。
            if (line.matches("mImeWindowVis=\\d+")) {
                shown |= (Integer.parseInt(line.substring("mImeWindowVis=".length())) & 2) != 0;
            }
        }
        return display > 0 && client && (!hasFocusedClient || focused) && shown;
    }

    private static boolean onDisplay(String line, int display) {
        Matcher match = DISPLAY.matcher(line);
        return match.find() && match.group(1).equals(Integer.toString(display));
    }
}

package app.freeformwindow.sidebar;

import java.io.BufferedReader;
import java.io.StringReader;

public final class ImeTargetTest {
    private static void expect(boolean expected, String snapshot) throws Exception {
        if (ImeTarget.isEditing(new BufferedReader(new StringReader(snapshot)), 25) != expected) {
            throw new AssertionError(snapshot);
        }
    }

    public static void main(String[] args) throws Exception {
        String target = "mCurClient=ClientState{a mUid=10335 mPid=42 mSelfReportedDisplayId=25}\n";
        expect(true, target + "mInputShown=true\nmCurTokenDisplayId=0");
        expect(true, target + "mImeWindowVis=3");
        expect(false, target + "mInputShown=false\nmImeWindowVis=1");
        expect(false, target.replace("=25", "=0") + "mInputShown=true");
        expect(false, target.replace("=25", "=250") + "mInputShown=true");
        expect(false, target + "mInputShown=true\nmFocusedWindowClient=ClientState{b mSelfReportedDisplayId=0}");
        expect(false, "mCurClient=null\nmInputShown=true");
        expect(false, "Permission Denial");
        System.out.println("IME: small-window client, physical keyboard display, hidden, background and stale focus");
    }
}

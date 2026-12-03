package app.freeformwindow.sidebar;

public final class UpdateVersionTest {
    public static void main(String[] args) {
        expect(true, "v0.10.0", "0.9.99");
        expect(true, "v1.0.0", "0.7.7");
        expect(true, "v0.7.8", "0.7.7");
        expect(false, "v0.7.7", "0.7.7");
        expect(false, "v0.7.6", "0.7.7");
        expect(false, "archive-v0.7.8", "0.7.7");
        expect(false, "v0.7.8-preview", "0.7.7");
        expect(false, "v99999999999.7.8", "0.7.7");
        System.out.println("Update version: stable numeric upgrades only");
    }

    private static void expect(boolean expected, String release, String installed) {
        if (UpdateVersion.newer(release, installed) != expected) throw new AssertionError(release);
    }
}

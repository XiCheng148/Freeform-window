package app.freeformwindow.sidebar;

public final class MainWindowHandoffTest {
    private static void expect(boolean expected, boolean actual) {
        if (expected != actual) throw new AssertionError("Expected " + expected + " but was " + actual);
    }

    public static void main(String[] args) {
        MainWindowHandoff launcher = new MainWindowHandoff("demo.calc", 9, "launcher", 1);
        expect(false, launcher.onPhysicalTasks(false, "launcher", 1));
        expect(false, launcher.onPhysicalTasks(false, null, -1));
        expect(false, launcher.onPhysicalTasks(false, "demo.other", 3));
        expect(true, launcher.onPhysicalTasks(false, "demo.calc", 4));

        MainWindowHandoff sameAppAlreadyOpen = new MainWindowHandoff("demo.calc", 9, "demo.calc", 4);
        expect(false, sameAppAlreadyOpen.onPhysicalTasks(false, "demo.calc", 4));
        expect(false, sameAppAlreadyOpen.onPhysicalTasks(false, null, -1));
        expect(false, sameAppAlreadyOpen.onPhysicalTasks(false, "demo.calc", 4));
        expect(false, sameAppAlreadyOpen.onPhysicalTasks(false, "launcher", 1));
        expect(true, sameAppAlreadyOpen.onPhysicalTasks(false, "demo.calc", 4));

        MainWindowHandoff newInstance = new MainWindowHandoff("demo.calc", 9, "demo.calc", 4);
        expect(true, newInstance.onPhysicalTasks(false, "demo.calc", 5));

        MainWindowHandoff movedTask = new MainWindowHandoff("demo.calc", 9, "demo.calc", 4);
        expect(true, movedTask.onPhysicalTasks(true, null, -1));
        expect(true, movedTask.onPhysicalTasks(false, "demo.calc", 9));
        System.out.println("Main window handoff: direct launch, recents, same-app baseline, task migration and missing focus");
    }
}

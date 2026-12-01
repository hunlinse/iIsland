package dev.android.dynamicisland.settings;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/** Restarts the selected LSPosed scope so its hooks reload without rebooting the phone. */
final class ScopeRestarter {
    private static final String SYSTEM_UI = "com.android.systemui";
    private static final String ONE_UI_HOME = "com.sec.android.app.launcher";
    private static final long TIMEOUT_SECONDS = 10;

    private ScopeRestarter() {
    }

    /** Call off the main thread. Android starts System UI again after its process exits. */
    static boolean restartSystemUi() {
        // Samsung's brief-popup renderer is a separate process in the same LSPosed scope.
        return run("pkill -f '^" + SYSTEM_UI.replace(".", "[.]") + "(:edgelighting)?$'") || run("killall " + SYSTEM_UI);
    }

    /** Restarts and opens Samsung's launcher for the current Android user. */
    static boolean restartOneUiHome() {
        return run("am force-stop --user current " + ONE_UI_HOME
                + " && am start --user current -a android.intent.action.MAIN -c android.intent.category.HOME -p "
                + ONE_UI_HOME);
    }

    private static boolean run(String command) {
        try {
            Process process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException e) {
            return false; // no su binary
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}

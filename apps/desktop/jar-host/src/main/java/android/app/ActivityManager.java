package android.app;

import java.util.Collections;
import java.util.List;

/**
 * Desktop host shim for {@code android.app.ActivityManager}.
 */
public class ActivityManager {
    public List<RunningAppProcessInfo> getRunningAppProcesses() {
        return Collections.emptyList();
    }

    public void getMemoryInfo(MemoryInfo outInfo) {
        if (outInfo != null) {
            outInfo.availMem = Runtime.getRuntime().freeMemory();
            outInfo.totalMem = Runtime.getRuntime().totalMemory();
            outInfo.lowMemory = false;
        }
    }

    public static class RunningAppProcessInfo {
        public String processName = "";
        public int pid = 0;
    }

    public static class MemoryInfo {
        public long availMem;
        public long totalMem;
        public boolean lowMemory;
    }
}

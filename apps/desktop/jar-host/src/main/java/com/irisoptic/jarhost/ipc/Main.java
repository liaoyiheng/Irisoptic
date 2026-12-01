package com.irisoptic.jarhost.ipc;

import android.util.Log;
import com.irisoptic.jarhost.desktop.DesktopContext;
import com.irisoptic.jarhost.loader.JarSpiderHost;
import java.io.PrintStream;

/**
 * Entry point for the Irisoptic local JAR Spider host process.
 * Redirects {@code System.out} to {@code System.err} so third-party spider logs
 * cannot corrupt the NDJSON IPC channel on stdout.
 */
public final class Main {
    private static final String TAG = "JarHostMain";

    private Main() {
    }

    public static void main(String[] args) {
        PrintStream ipcStdout = System.out;
        System.setOut(System.err);

        DesktopContext context = DesktopContext.createDefault();
        try (JarSpiderHost host = new JarSpiderHost(context)) {
            IpcServer server = new IpcServer(host);
            server.serve(System.in, ipcStdout);
        } catch (Exception ex) {
            Log.e(TAG, "Fatal error in JAR spider host IPC loop", ex);
            System.exit(1);
        }
    }
}

package com.mivpn.app;

import android.app.Application;
import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;

public class MiVpnApp extends Application {
    private VpnController controller;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        installCrashLogger(base);
    }

    /** Si la app se cierra por un error, lo guarda para mostrarlo en pantalla la próxima vez. */
    private static void installCrashLogger(final Context c) {
        final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    e.printStackTrace(new PrintWriter(sw));
                    FileWriter fw = new FileWriter(new File(c.getFilesDir(), "crash.txt"));
                    fw.write(sw.toString());
                    fw.close();
                } catch (Throwable ignored) { }
                if (old != null) old.uncaughtException(t, e);
            }
        });
    }

    static VpnController of(Context c) {
        MiVpnApp a = (MiVpnApp) c.getApplicationContext();
        if (a.controller == null) a.controller = new VpnController(a);
        return a.controller;
    }
}

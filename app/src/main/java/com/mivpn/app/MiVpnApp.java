package com.mivpn.app;

import android.app.Application;
import android.content.Context;

public class MiVpnApp extends Application {
    private VpnController controller;

    @Override
    public void onCreate() {
        super.onCreate();
        controller = new VpnController(this);
    }

    static VpnController of(Context c) {
        return ((MiVpnApp) c.getApplicationContext()).controller;
    }
}

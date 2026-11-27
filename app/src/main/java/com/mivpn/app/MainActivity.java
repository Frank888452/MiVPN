package com.mivpn.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.os.SystemClock;
import android.graphics.Color;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.PrintWriter;
import java.io.StringWriter;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;
import java.util.List;

public class MainActivity extends Activity implements VpnController.Listener {
    private static final int REQ_API = 1;
    private static final int REQ_VPN = 2;
    private static final String[] KEYS = {"MX", "CO", "BO", "AUTO"};

    private final TextView[] cards = new TextView[4];
    private TextView btnRefresh, btnConnect, btnReconnect, tvMsg, vCountry, vPing, vIp, vTime;
    private SharedPreferences prefs;
    private VpnController vpn;
    private String selected = "AUTO";
    private boolean autoReconnect;
    private boolean refreshing;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            renderInfo();
            ui.postDelayed(this, 1000);
        }
    };

    private final View.OnFocusChangeListener focusAnim = new View.OnFocusChangeListener() {
        @Override
        public void onFocusChange(View v, boolean has) {
            float s = has ? 1.06f : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(120).start();
        }
    };

    private boolean failed;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        File crash = new File(getFilesDir(), "crash.txt");
        if (crash.exists()) {
            String txt = readAndDelete(crash);
            failed = true;
            showText("MiVPN se cerró la vez anterior por este error.\nSacale una foto y pasásela a Claude. Volvé atrás y abrí de nuevo.\n\n" + txt);
            return;
        }
        try {
            init();
        } catch (Throwable t) {
            failed = true;
            showText("Error al iniciar MiVPN (sacale una foto):\n\n" + stack(t));
        }
    }

    private void init() {
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences("mivpn", MODE_PRIVATE);
        vpn = MiVpnApp.of(this);

        selected = prefs.getString("country", "AUTO");
        autoReconnect = prefs.getBoolean("autoReconnect", false);
        vpn.setCountry(selected);
        vpn.setAutoReconnect(autoReconnect);

        cards[0] = (TextView) findViewById(R.id.card_mx);
        cards[1] = (TextView) findViewById(R.id.card_co);
        cards[2] = (TextView) findViewById(R.id.card_bo);
        cards[3] = (TextView) findViewById(R.id.card_auto);
        btnRefresh = (TextView) findViewById(R.id.btnRefresh);
        btnConnect = (TextView) findViewById(R.id.btnConnect);
        btnReconnect = (TextView) findViewById(R.id.btnReconnect);
        tvMsg = (TextView) findViewById(R.id.tvMsg);
        vCountry = (TextView) findViewById(R.id.vCountry);
        vPing = (TextView) findViewById(R.id.vPing);
        vIp = (TextView) findViewById(R.id.vIp);
        vTime = (TextView) findViewById(R.id.vTime);

        for (int i = 0; i < 4; i++) {
            final String key = KEYS[i];
            cards[i].setOnFocusChangeListener(focusAnim);
            cards[i].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (vpn.getState() != VpnController.State.DISCONNECTED) return;
                    selected = key;
                    prefs.edit().putString("country", key).apply();
                    vpn.setCountry(key);
                    renderSelection();
                }
            });
        }
        btnRefresh.setOnFocusChangeListener(focusAnim);
        btnConnect.setOnFocusChangeListener(focusAnim);
        btnReconnect.setOnFocusChangeListener(focusAnim);
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { refreshNodes(); }
        });
        btnConnect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { onConnectPressed(); }
        });
        btnReconnect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                autoReconnect = !autoReconnect;
                prefs.edit().putBoolean("autoReconnect", autoReconnect).apply();
                vpn.setAutoReconnect(autoReconnect);
                renderReconnect();
            }
        });

        renderSelection();
        renderReconnect();
        btnConnect.requestFocus(); // foco inicial: botón CONECTAR
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (failed) return;
        try {
            vpn.setListener(this);
            if (!vpn.bind()) {
                vpn.info("Falta instalar OpenVPN for Android (ics-openvpn).");
            }
            onStateChanged();
            ui.post(tick);
        } catch (Throwable t) {
            failed = true;
            showText("Error en MiVPN (sacale una foto):\n\n" + stack(t));
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (failed) return;
        vpn.setListener(null);
        ui.removeCallbacks(tick);
    }

    // ---------- acciones ----------
    private void onConnectPressed() {
        if (vpn.getState() != VpnController.State.DISCONNECTED) {
            vpn.stop();
            return;
        }
        if (!vpn.bind()) {
            vpn.info("Falta instalar OpenVPN for Android (ics-openvpn). Mirá el LEEME.");
            return;
        }
        if (!vpn.isReady()) {
            vpn.info("Esperando a OpenVPN for Android... tocá CONECTAR de nuevo en un segundo.");
            return;
        }
        try {
            Intent i = vpn.api().prepare(getPackageName());
            if (i != null) {
                startActivityForResult(i, REQ_API);
                return;
            }
            Intent v = vpn.api().prepareVPNService();
            if (v != null) {
                startActivityForResult(v, REQ_VPN);
                return;
            }
        } catch (RemoteException e) {
            vpn.info("Error hablando con OpenVPN for Android.");
            return;
        } catch (ActivityNotFoundException e) {
            vpn.info("Este equipo no tiene el diálogo de permiso VPN de Android.");
            return;
        } catch (RuntimeException e) {
            vpn.info("OpenVPN for Android rechazó la solicitud.");
            return;
        }
        vpn.registerCallback(); // ya autorizada: ahora sí podemos recibir el estado
        vpn.connect(selected);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_API || req == REQ_VPN) {
            if (res == RESULT_OK) onConnectPressed();
            else vpn.info("Hace falta aceptar el permiso para poder conectar.");
        }
    }

    private void refreshNodes() {
        if (refreshing) return;
        refreshing = true;
        vpn.info("Actualizando nodos...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String r;
                try {
                    List<Node> all = vpn.repo().load(true);
                    int mx = 0, co = 0, bo = 0;
                    for (Node n : all) {
                        if ("MX".equals(n.country)) mx++;
                        else if ("CO".equals(n.country)) co++;
                        else if ("BO".equals(n.country)) bo++;
                    }
                    r = "Nodos útiles: México " + mx + " · Colombia " + co + " · Bolivia " + bo;
                } catch (IOException e) {
                    r = "No se pudo descargar la lista de servidores.";
                }
                final String msg = r;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        refreshing = false;
                        vpn.info(msg);
                    }
                });
            }
        }, "mivpn-refresh").start();
    }

    // ---------- pantalla ----------
    @Override
    public void onStateChanged() {
        VpnController.State s = vpn.getState();
        switch (s) {
            case DISCONNECTED:
                btnConnect.setText("CONECTAR");
                btnConnect.setBackgroundResource(R.drawable.bg_connect_idle);
                break;
            case SEARCHING:
                btnConnect.setText("Buscando mejor servidor...");
                btnConnect.setBackgroundResource(R.drawable.bg_connect_busy);
                break;
            case CONNECTING:
                btnConnect.setText("Conectando...");
                btnConnect.setBackgroundResource(R.drawable.bg_connect_busy);
                break;
            default:
                btnConnect.setText("DESCONECTAR");
                btnConnect.setBackgroundResource(R.drawable.bg_connect_on);
                break;
        }
        String m = vpn.getMessage();
        tvMsg.setText(m == null || m.length() == 0 ? "Desconectado" : m);
        tvMsg.setTextColor(s == VpnController.State.CONNECTED ? 0xFF00E5A0 : 0xFFBDBDBD);
        renderInfo();
    }

    private void renderSelection() {
        for (int i = 0; i < 4; i++) cards[i].setSelected(KEYS[i].equals(selected));
        int idx = 3;
        for (int i = 0; i < 4; i++) if (KEYS[i].equals(selected)) idx = i;
        btnConnect.setNextFocusUpId(cards[idx].getId());
        btnRefresh.setNextFocusDownId(cards[idx].getId());
    }

    private void renderReconnect() {
        btnReconnect.setText("Reconexión automática: " + (autoReconnect ? "SÍ" : "NO"));
    }

    private void renderInfo() {
        if (vpn.getState() == VpnController.State.CONNECTED) {
            Node n = vpn.getCurrent();
            vCountry.setText(Node.countryName(n != null ? n.country : vpn.getCountry()));
            vPing.setText(n != null ? n.ping + " ms · " + n.speedText() : "—");
            String ip = tunnelIp();
            vIp.setText(ip != null ? ip : "—");
            long sec = (SystemClock.elapsedRealtime() - vpn.getConnectedAt()) / 1000;
            vTime.setText(String.format(java.util.Locale.US, "%02d:%02d:%02d",
                    sec / 3600, (sec / 60) % 60, sec % 60));
        } else {
            vCountry.setText("—");
            vPing.setText("—");
            vIp.setText("—");
            vTime.setText("00:00:00");
        }
    }

    private static String stack(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    private static String readAndDelete(File f) {
        StringBuilder sb = new StringBuilder();
        try {
            BufferedReader r = new BufferedReader(new FileReader(f));
            String line;
            int n = 0;
            while ((line = r.readLine()) != null && n++ < 40) sb.append(line).append('\n');
            r.close();
        } catch (Exception ignored) { }
        f.delete();
        return sb.toString();
    }

    private void showText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(13);
        tv.setPadding(24, 24, 24, 24);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.BLACK);
        sv.setFocusable(true);
        sv.addView(tv);
        setContentView(sv);
        sv.requestFocus();
    }

    private static String tunnelIp() {
        try {
            Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces();
            while (e != null && e.hasMoreElements()) {
                NetworkInterface ni = e.nextElement();
                String name = ni.getName();
                if (name != null && (name.startsWith("tun") || name.startsWith("ppp"))) {
                    Enumeration<InetAddress> a = ni.getInetAddresses();
                    while (a.hasMoreElements()) {
                        InetAddress ad = a.nextElement();
                        if (ad instanceof Inet4Address) return ad.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) { }
        return null;
    }
}

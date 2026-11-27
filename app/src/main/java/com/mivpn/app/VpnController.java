package com.mivpn.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.SystemClock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import de.blinkt.openvpn.api.IOpenVPNAPIService;
import de.blinkt.openvpn.api.IOpenVPNStatusCallback;

/**
 * Cerebro de la conexión: elige el mejor nodo, lo manda a OpenVPN for Android (ics-openvpn)
 * por su API remota y, si falla o tarda más de 10 s, pasa solo al siguiente nodo.
 */
final class VpnController {
    enum State { DISCONNECTED, SEARCHING, CONNECTING, CONNECTED }

    interface Listener { void onStateChanged(); }

    static final String ICS_PACKAGE = "de.blinkt.openvpn";
    static final String ICS_ACTION = "de.blinkt.openvpn.api.IOpenVPNAPIService";
    static final long ATTEMPT_TIMEOUT_MS = 10000L;   // 10 s por nodo
    static final int MAX_ATTEMPTS = 30;

    private final Context app;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final VpnGateRepository repo;
    private Listener listener;
    private IOpenVPNAPIService api;
    private boolean bindOk;
    private boolean cbRegistered;

    private State state = State.DISCONNECTED;
    private String message = "Desconectado";
    private String country = "AUTO";
    private boolean autoReconnect;
    private boolean userStopped;
    private int gen;
    private List<Node> queue = new ArrayList<Node>();
    private int idx;
    private Node current;
    private long connectedAt;

    private final Runnable attemptTimeout = new Runnable() {
        @Override
        public void run() {
            if (state == State.CONNECTING) failAttempt();
        }
    };

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            api = IOpenVPNAPIService.Stub.asInterface(binder);
            registerCallback(); // si todavía no está autorizada, falla en silencio y se reintenta luego
            notifyListener();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            api = null;
            cbRegistered = false;
        }
    };

    private final IOpenVPNStatusCallback.Stub statusCb = new IOpenVPNStatusCallback.Stub() {
        @Override
        public void newStatus(String uuid, final String st, String msg, String level) {
            h.post(new Runnable() {
                @Override
                public void run() {
                    onVpnStatus(st);
                }
            });
        }
    };

    VpnController(Context c) {
        app = c.getApplicationContext();
        repo = new VpnGateRepository(app);
    }

    // ---------- API para la pantalla ----------
    void setListener(Listener l) { listener = l; }
    VpnGateRepository repo() { return repo; }
    IOpenVPNAPIService api() { return api; }
    boolean isReady() { return api != null; }
    State getState() { return state; }
    String getMessage() { return message; }
    Node getCurrent() { return current; }
    String getCountry() { return country; }
    long getConnectedAt() { return connectedAt; }
    void setAutoReconnect(boolean v) { autoReconnect = v; }
    void setCountry(String c) { if (state == State.DISCONNECTED) country = c; }

    /** Registra el aviso de estado. Solo funciona una vez que OpenVPN for Android autorizó a MiVPN. */
    boolean registerCallback() {
        if (cbRegistered || api == null) return cbRegistered;
        try {
            api.registerStatusCallback(statusCb);
            cbRegistered = true;
        } catch (Throwable e) {   // SecurityException = "Unauthorized OpenVPN API Caller"
            cbRegistered = false;
        }
        return cbRegistered;
    }

    /** Se conecta al servicio de OpenVPN for Android. false => no está instalado. */
    boolean bind() {
        if (bindOk) return true;
        Intent i = new Intent(ICS_ACTION);
        i.setPackage(ICS_PACKAGE);
        try {
            bindOk = app.bindService(i, conn, Context.BIND_AUTO_CREATE);
        } catch (SecurityException e) {
            bindOk = false;
        }
        return bindOk;
    }

    void info(String m) {
        if (state == State.DISCONNECTED) {
            message = m;
            notifyListener();
        }
    }

    /** Arranca la búsqueda del mejor nodo para el país (MX, CO, BO o AUTO). */
    void connect(String countryKey) {
        country = countryKey;
        userStopped = false;
        registerCallback();
        final int g = ++gen;
        h.removeCallbacks(attemptTimeout);
        setState(State.SEARCHING, "Buscando mejor servidor...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Node> found = null;
                String err = null;
                try {
                    found = VpnGateRepository.pick(repo.load(false), country);
                } catch (IOException e) {
                    err = "No se pudo descargar la lista de servidores. Revisá tu conexión a internet.";
                }
                final List<Node> sel = found;
                final String error = err;
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        if (g != gen) return; // cancelado mientras tanto
                        if (error != null) {
                            setState(State.DISCONNECTED, error);
                        } else if (sel == null || sel.isEmpty()) {
                            setState(State.DISCONNECTED, "Ahora no hay servidores disponibles para "
                                    + Node.countryName(country) + ". Probá ACTUALIZAR NODOS o elegí otro país.");
                        } else {
                            queue = sel;
                            idx = 0;
                            tryNext();
                        }
                    }
                });
            }
        }, "mivpn-nodes").start();
    }

    void stop() {
        userStopped = true;
        gen++;
        h.removeCallbacksAndMessages(null);
        try {
            if (api != null) api.disconnect();
        } catch (Exception ignored) { }
        current = null;
        setState(State.DISCONNECTED, "Desconectado");
    }

    // ---------- Lógica interna ----------
    private void tryNext() {
        if (api == null) {
            setState(State.DISCONNECTED, "Se perdió el contacto con OpenVPN for Android. Abrilo una vez y reintentá.");
            return;
        }
        int limit = Math.min(queue.size(), MAX_ATTEMPTS);
        if (idx >= limit) {
            current = null;
            setState(State.DISCONNECTED, "No se pudo conectar con ningún servidor de "
                    + Node.countryName(country) + ". Probá ACTUALIZAR NODOS o elegí otro país.");
            return;
        }
        current = queue.get(idx++);
        setState(State.CONNECTING, "Conectando... (servidor " + idx + " de " + limit + ")");
        try {
            api.startVPN(OvpnBuilder.build(current));
        } catch (Exception e) {   // RemoteException, SecurityException, perfil inválido...
            failAttempt();
            return;
        }
        h.removeCallbacks(attemptTimeout);
        h.postDelayed(attemptTimeout, ATTEMPT_TIMEOUT_MS);
    }

    private void failAttempt() {
        h.removeCallbacks(attemptTimeout);
        try {
            if (api != null) api.disconnect();
        } catch (Exception ignored) { }
        final int g = gen;
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (g == gen && state == State.CONNECTING) tryNext();
            }
        }, 1200);
    }

    private void onVpnStatus(String st) {
        switch (state) {
            case CONNECTING:
                if ("CONNECTED".equals(st)) {
                    h.removeCallbacks(attemptTimeout);
                    connectedAt = SystemClock.elapsedRealtime();
                    setState(State.CONNECTED, "Conectado");
                } else if ("AUTH_FAILED".equals(st)) {
                    failAttempt();
                }
                break;
            case CONNECTED:
                if ("EXITING".equals(st) || "NOPROCESS".equals(st)) {
                    onDropped();
                } else if ("CONNECTED".equals(st)) {
                    message = "Conectado";
                    notifyListener();
                } else if ("RECONNECTING".equals(st) || "NONETWORK".equals(st) || "CONNECTRETRY".equals(st)) {
                    message = "Reconectando...";
                    notifyListener();
                }
                break;
            case DISCONNECTED:
                // La app se reabrió y el túnel ya estaba activo: lo "adoptamos".
                if ("CONNECTED".equals(st) && !userStopped) {
                    connectedAt = SystemClock.elapsedRealtime();
                    current = null;
                    setState(State.CONNECTED, "Conectado");
                }
                break;
            default:
                break;
        }
    }

    private void onDropped() {
        h.removeCallbacks(attemptTimeout);
        if (userStopped) {
            setState(State.DISCONNECTED, "Desconectado");
        } else if (autoReconnect) {
            final int g = ++gen;
            setState(State.SEARCHING, "Conexión perdida. Reconectando...");
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (g == gen) connect(country);
                }
            }, 2000);
        } else {
            setState(State.DISCONNECTED, "Se perdió la conexión.");
        }
    }

    private void setState(State s, String msg) {
        state = s;
        message = msg;
        notifyListener();
    }

    private void notifyListener() {
        if (listener != null) listener.onStateChanged();
    }
}

package com.mivpn.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Descarga el feed de VPN Gate en streaming, guarda solo JP/KR/MX/CO/BO y cachea 15 minutos. */
final class VpnGateRepository {
    static final String[] FEEDS = {
            "http://www.vpngate.net/api/iphone/",
            "https://www.vpngate.net/api/iphone/",
            "http://vpngate.net/api/iphone/",
            "https://vpngate.net/api/iphone/"
    };
    static final long CACHE_TTL_MS = 15 * 60 * 1000L;

    private final File cacheFile;
    private final File tmpFile;

    VpnGateRepository(Context c) {
        cacheFile = new File(c.getCacheDir(), "vpngate_nodes_v2.csv");
        tmpFile = new File(c.getCacheDir(), "vpngate_nodes_v2.tmp");
    }

    /** Bloqueante: llamar desde un hilo de fondo. Devuelve los nodos ordenados de mejor a peor. */
    synchronized List<Node> load(boolean forceRefresh) throws IOException {
        boolean fresh = cacheFile.exists()
                && System.currentTimeMillis() - cacheFile.lastModified() < CACHE_TTL_MS;
        if (fresh && !forceRefresh) return parse(cacheFile);
        try {
            download();
        } catch (IOException e) {
            if (cacheFile.exists()) return parse(cacheFile); // caché vencida mejor que nada
            throw e;
        }
        return parse(cacheFile);
    }

    static List<Node> pick(List<Node> all, String key) {
        List<Node> out = new ArrayList<Node>();
        for (Node n : all) {
            if ("AUTO".equals(key) || n.country.equals(key)) out.add(n);
        }
        return out; // ya viene ordenada por puntaje
    }

    private void download() throws IOException {
        IOException last = null;
        for (String url : FEEDS) {
            try {
                fetch(url);
                return;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last != null ? last : new IOException("Sin fuentes");
    }

    private void fetch(String urlStr) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(25000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) MiVPN/1.0");
        BufferedReader r = null;
        BufferedWriter w = null;
        boolean header = false;
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"), 16384);
            w = new BufferedWriter(new FileWriter(tmpFile, false));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("*vpn_servers")) {
                    header = true;
                    continue;
                }
                if (line.length() == 0 || line.charAt(0) == '*' || line.charAt(0) == '#') continue;
                String[] f = line.split(",");
                if (f.length < 15) continue;
                String cc = f[6];
                if ("JP".equals(cc) || "KR".equals(cc) || "MX".equals(cc) || "CO".equals(cc) || "BO".equals(cc)) {
                    w.write(line);
                    w.newLine();
                }
            }
            w.flush();
        } finally {
            try { if (r != null) r.close(); } catch (IOException ignored) { }
            try { if (w != null) w.close(); } catch (IOException ignored) { }
            c.disconnect();
        }
        if (!header) throw new IOException("Respuesta inválida");
        if (cacheFile.exists()) cacheFile.delete();
        if (!tmpFile.renameTo(cacheFile)) throw new IOException("No se pudo guardar la caché");
    }

    private List<Node> parse(File file) throws IOException {
        List<Node> list = new ArrayList<Node>();
        BufferedReader r = new BufferedReader(new FileReader(file), 16384);
        try {
            String line;
            while ((line = r.readLine()) != null) {
                String[] f = line.split(",");
                if (f.length < 15) continue;
                int ping;
                long speed;
                try {
                    ping = Integer.parseInt(f[3].trim());
                    speed = Long.parseLong(f[4].trim());
                } catch (NumberFormatException e) {
                    continue; // ping "-" o inválido
                }
                if (ping <= 0 || speed <= 0) continue;
                String b64 = f[f.length - 1].trim();
                if (b64.length() < 100) continue;
                list.add(new Node(f[0], f[1], f[6], ping, speed, b64));
            }
        } finally {
            r.close();
        }
        Collections.sort(list, new Comparator<Node>() {
            @Override
            public int compare(Node a, Node b) {
                return Double.compare(b.score, a.score);
            }
        });
        return list;
    }
}

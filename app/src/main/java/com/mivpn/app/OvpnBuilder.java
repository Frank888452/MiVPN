package com.mivpn.app;

import android.util.Base64;

/** Convierte el campo Base64 de VPN Gate en un .ovpn limpio y compatible con OpenVPN 2.5/2.6. */
final class OvpnBuilder {
    private OvpnBuilder() { }

    static String build(Node n) throws java.io.UnsupportedEncodingException {
        String raw = new String(Base64.decode(n.b64, Base64.DEFAULT), "UTF-8").replace("\r", "");
        StringBuilder out = new StringBuilder(raw.length() + 400);
        String cipher = null;
        boolean hasDataCiphers = false;
        boolean hasCertProfile = false;
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (t.length() == 0 || t.startsWith("#") || t.startsWith(";")) continue;
            if (t.startsWith("auth-user-pass")) continue;          // lo ponemos inline abajo
            if (t.startsWith("cipher ")) cipher = t.substring(7).trim();
            if (t.startsWith("data-ciphers") || t.startsWith("ncp-ciphers")) hasDataCiphers = true;
            if (t.startsWith("tls-cert-profile")) hasCertProfile = true;
            out.append(t).append('\n');
        }
        if (!hasDataCiphers && cipher != null) {
            String list = "AES-256-GCM:AES-128-GCM:CHACHA20-POLY1305";
            if (!list.contains(cipher)) list += ":" + cipher;
            out.append("data-ciphers ").append(list).append('\n');
        }
        // Algunos nodos de VPN Gate usan certificados viejos (RSA 1024 / SHA1).
        if (!hasCertProfile) out.append("tls-cert-profile insecure\n");
        out.append("<auth-user-pass>\nvpn\nvpn\n</auth-user-pass>\n");
        return out.toString();
    }
}

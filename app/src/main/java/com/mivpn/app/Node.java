package com.mivpn.app;

/** Un servidor de VPN Gate ya filtrado (MX / CO / BO). */
final class Node {
    final String host;
    final String ip;
    final String country;   // JP, KR, MX, CO, BO
    final int ping;         // ms
    final long speed;       // bits por segundo
    final String b64;       // OpenVPN_ConfigData_Base64
    final double score;

    Node(String host, String ip, String country, int ping, long speed, String b64) {
        this.host = host;
        this.ip = ip;
        this.country = country;
        this.ping = ping;
        this.speed = speed;
        this.b64 = b64;
        // Puntaje: más velocidad y menos ping => mejor.
        this.score = (speed / 1000000.0) * 100.0 / (ping + 40.0);
    }

    String speedText() {
        return String.format(java.util.Locale.US, "%.1f Mbps", speed / 1000000.0);
    }

    static String countryName(String key) {
        if ("JP".equals(key)) return "Japón";
        if ("KR".equals(key)) return "Corea del Sur";
        if ("MX".equals(key)) return "México";
        if ("CO".equals(key)) return "Colombia";
        if ("BO".equals(key)) return "Bolivia";
        return "Automático";
    }
}

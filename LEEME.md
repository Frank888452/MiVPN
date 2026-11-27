# MiVPN — cómo compilarla y usarla (paso a paso)

## 1) Compilar el APK con GitHub (sin instalar nada en tu PC)
1. Entrá a https://github.com y creá una cuenta gratis (si no tenés).
2. Arriba a la derecha: **+ → New repository**. Nombre: `MiVPN`. Dejalo **Public** (así Actions es gratis e ilimitado). Tocá **Create repository**.
3. En la página del repo nuevo tocá **uploading an existing file**.
4. Descomprimí este zip en tu PC y **arrastrá TODO el contenido de la carpeta MiVPN** (las carpetas `app`, `.github`, y los archivos `build.gradle`, `settings.gradle`, `gradle.properties`, `.gitignore`, `LEEME.md`) a la ventana del navegador.
   - Importante: tiene que subirse la carpeta `.github` (empieza con punto). Si tu sistema la oculta, activá "mostrar archivos ocultos".
   - Si `.github` no se sube: en GitHub tocá **Add file → Create new file**, escribí en el nombre `.github/workflows/build.yml` (con las barras, crea las carpetas solo), pegá el contenido de ese archivo y guardá con **Commit**.
5. Abajo tocá **Commit changes**.
6. Andá a la pestaña **Actions**. Vas a ver "Build MiVPN APK" corriendo (tarda 3–6 min). Si pide habilitar workflows, aceptá.
7. Cuando termine en verde ✅, entrá a esa ejecución y abajo, en **Artifacts**, descargá **MiVPN-apk** (es un zip con `app-debug.apk` adentro).
   - Si falla en rojo: abrí la ejecución, copiá el mensaje de error y pasámelo.
   - Para recompilar a mano: Actions → Build MiVPN APK → **Run workflow**.

## 2) Instalar en el TV Box / teléfono
MiVPN usa como motor **OpenVPN for Android (ics-openvpn)**, la implementación open source más estable. Hay que instalar las dos apps (APK por pendrive/ADB):
1. **OpenVPN for Android** (paquete `de.blinkt.openvpn`): bajalo de https://f-droid.org/packages/de.blinkt.openvpn/ (botón "Download APK"). Abrilo una vez y cerralo.
2. **MiVPN**: el `app-debug.apk` de GitHub.
3. Abrí MiVPN → CONECTAR. La primera vez salen dos avisos: permitir que MiVPN controle OpenVPN (aceptar) y el permiso VPN de Android (aceptar).

## 3) Cómo funciona
- Baja el feed de VPN Gate, se queda solo con MX/CO/BO y lo cachea 15 min.
- Ordena por puntaje (más velocidad y menos ping) y prueba el #1; si falla o tarda más de 10 s, salta al #2, #3… (máx. 30).
- "Auto" evalúa los tres países juntos.
- Usuario/clave `vpn`/`vpn` van embebidos en el perfil.
- La notificación en primer plano y el túnel los maneja OpenVPN for Android; por eso Android 6/7 no mata la conexión al abrir otra app.

## 4) Ajustes rápidos (en el código)
- Tiempo por nodo: `ATTEMPT_TIMEOUT_MS` en `VpnController.java`.
- Fuentes del feed: `FEEDS` en `VpnGateRepository.java`.
- Versiones: AGP 8.5.2 + Gradle 8.7 + JDK 17 + compileSdk 34 (sin dependencias externas).

## Avisos honestos
- Los nodos de VPN Gate son de voluntarios: quien opera el nodo puede ver tu tráfico. No uses la VPN para bancos ni contraseñas.
- A veces VPN Gate tiene pocos o cero nodos de Bolivia/México/Colombia; en ese caso la app lo avisa.
- Algunas ROM chinas muy recortadas no traen el diálogo de permiso VPN de Android; ahí no se puede conectar con ninguna app VPN.

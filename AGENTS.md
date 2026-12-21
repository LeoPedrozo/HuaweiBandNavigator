# NavBridge — Contexto del Proyecto

## Objetivo y problema técnico
**NavBridge** (`com.navbridge.app`) es una aplicación puente en **Kotlin y Jetpack Compose (Material 3)** diseñada para reenviar indicaciones paso a paso de **Google Maps** hacia una **Huawei Band 7** a través de **Salud de Huawei**.

Google Maps publica sus indicaciones de ruta como una notificación persistente (`FLAG_ONGOING_EVENT`), pero Salud de Huawei filtra e ignora por diseño las notificaciones persistentes. NavBridge intercepta las notificaciones de `com.google.android.apps.maps`, extrae la maniobra y la calle, y las re-emite como notificaciones estándar efímeras (`setOngoing(false)`) para que Salud de Huawei las reenvíe con vibración a la pulsera.

## Configuración y arquitectura
- **Paquete:** `com.navbridge.app`
- **SDK:** `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`
- **Stack:** Kotlin 2.0.21, AGP 8.7.3, Jetpack Compose BOM `2024.11.00`, Material 3, single-module (`:app`), sin dependencias externas innecesarias.

### Estructura principal
- `app/build.gradle.kts` — configuración del módulo `:app`.
- `app/src/main/AndroidManifest.xml` — permisos `POST_NOTIFICATIONS` y `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `MainActivity` exportada y servicio `NavBridgeListener` con `BIND_NOTIFICATION_LISTENER_SERVICE`.
- `app/src/main/java/com/navbridge/app/NavBridgeListener.kt` — `NotificationListenerService`:
  - Filtra `sbn.packageName == "com.google.android.apps.maps"` (ignorando resúmenes de grupo y exigiendo `sbn.isOngoing`).
  - Extrae `EXTRA_TITLE`, `EXTRA_TEXT` y `EXTRA_SUB_TEXT`.
  - Fallback con `RemoteViews` (`bigContentView ?: contentView`) usando `createPackageContext(..., Context.CONTEXT_IGNORE_SECURITY)` y recorrido recursivo de `TextView`.
  - Debounce inteligente: solo emite cuando cambia la calle/maniobra o al cruzar umbrales (`200 m`, `100 m`, `50 m`, `Ahora`/`Now`).
  - Indicadores Unicode de giro en español e inglés (`⬅️`, `➡️`, `↖️`, `↗️`, `🔄`, `↩️`, `🏁`, `⬆️`).
  - Alternancia de IDs fijos (`1001` y `1002`), cancelando el ID anterior antes de emitir el nuevo con `setOngoing(false)`.
  - Modo silencioso configurable en el teléfono: canal `nav_alerts_high` (`IMPORTANCE_HIGH`) vs `nav_alerts_silent` (`IMPORTANCE_LOW` + `VISIBILITY_SECRET`).
  - API en `companion object`: `lastIntercepted`, `lastSent`, `isSilentMode`, `setSilentMode`, `sendTestNotification` (`➡️ 100 m • Av. Central`).
- `app/src/main/java/com/navbridge/app/MainActivity.kt` — Dashboard en Compose Material 3:
  - Tarjetas de estado y botones para acceso a notificaciones, `POST_NOTIFICATIONS` (Android 13+) y exclusión de optimización de batería, con refresco en `ON_RESUME`.
  - Switch de modo silencioso en el teléfono.
  - Botón **"Probar notificación en Band 7"**.
  - Panel en vivo con la última indicación interceptada y la última enviada al reloj.

## Estado actual
- Código y recursos completos generados y verificados estáticamente.
- **Pendiente de compilación:** en el equipo donde se generó no estaban instalados `gradle`, `kotlinc` ni el Android SDK (`ANDROID_HOME`), por lo que falta compilar/probar en Android Studio o con Gradle/SDK configurado.

# 🧭 HuaweiBandNavigator (NavBridge)

> **Proyecto educativo / Fork de [`satvikpandurangi/MiBandNavigator`](https://github.com/satvikpandurangi/MiBandNavigator)**
>
> Este repositorio parte como un *fork* de **MiBand Navigator** (autor original: **satvikpandurangi**) y está adaptado con fines educativos para funcionar con **Huawei Band 7** a través de **Salud de Huawei (Huawei Health)**.

---

## 📖 Descripción y motivación

Las pulseras **Huawei Band 7** (RTOS / HarmonyOS ligero) no cuentan con integración nativa de Google Maps, y la aplicación **Salud de Huawei** filtra por diseño las notificaciones persistentes (`FLAG_ONGOING_EVENT`) que emite Google Maps durante una ruta.

Inspirado en la arquitectura de **MiBandNavigator** (`NotificationListenerService` + Jetpack Compose), este proyecto adapta el puente de notificaciones específicamente para las particularidades de **Huawei Band 7**:

### 🔧 Modificaciones realizadas para Huawei Band 7
- **Re-emisión compatible con Salud de Huawei:** intercepta las notificaciones activas de `com.google.android.apps.maps` (con fallback sobre `RemoteViews` y `TextView`), y las re-emite como notificaciones estándar no persistentes (`setOngoing(false)`) alternando los IDs `1001` y `1002`.
- **Iconos compatibles con el firmware de Band 7:**
  - **Flechas Unicode simples** (`← → ↑ ↖ ↗ ◎ ↓ ★`) sin selectores de variante emoji (`\uFE0F`), ya que la fuente RTOS de la Band 7 descarta emojis gráficos complejos o secuencias con `\uFE0F`.
  - **Modo ASCII** (`[<-] [->] [^] [<^] [^>] [O] [U] [FIN]`) garantizado en cualquier versión de firmware.
- **Formato optimizado para la pantalla de la pulsera:**
  - Filtra el horario de llegada (ETA) para mostrar solo información relevante de giro y distancia.
  - Fija la **flecha + distancia + calle destino** (y la instrucción **"Luego / Después"** cuando Google Maps la incluye en texto) en el texto inferior (`ContentText`), evitando que el fallback de Huawei Health muestre *"Tienes un mensaje nuevo"* mientras el título superior se desplaza.
- **Control de servicio y cierre limpio:**
  - Switch **"Puente activo"** y botón **"Detener y cerrar app"** usando `requestUnbind()` / `requestRebind()` y `finishAndRemoveTask()` para desconectar el `NotificationListenerService` sin perder el permiso en Ajustes.
- **Panel de pruebas en vivo:** grilla con 8 maniobras de ejemplo (**Derecha**, **Izquierda**, **Recto**, **Lig. izq.**, **Lig. der.**, **Rotonda**, **Retorno**, **Destino**) y monitor en vivo de la última indicación interceptada y enviada.
- **Modo silencioso en el teléfono:** canal `IMPORTANCE_LOW` sin sonido ni vibración en el móvil, manteniendo el reenvío a la pulsera.

---

## 🛠️ Stack técnico

- **Lenguaje:** Kotlin + Jetpack Compose (Material 3)
- **Android Gradle Plugin:** `9.0.0` / Gradle `9.3.0`
- **SDK:** `minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`

---

## 🚀 Uso rápido

1. Compila e instala el módulo `:app` desde Android Studio o con:
   ```bash
   ./gradlew assembleDebug
   ```
2. Abre **NavBridge** en tu teléfono y concede:
   - **Acceso a notificaciones**
   - **Publicar notificaciones** (Android 13+)
   - **Sin optimización de batería**
3. En **Salud de Huawei > Dispositivos > Huawei Band 7 > Notificaciones**, habilita **NavBridge**.
4. Usa los botones de **Probar maniobras en Band 7** para comprobar la visualización en tu pulsera antes de iniciar una ruta en Google Maps.

---

## 🙏 Créditos y licencia

- Proyecto base original: [**MiBandNavigator**](https://github.com/satvikpandurangi/MiBandNavigator) por **satvikpandurangi**.
- Esta adaptación se publica únicamente con **fines educativos** respetando la autoría y el historial original del repositorio base.

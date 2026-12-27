# Funcionalidades y estado del fork (`ext-experimental`)

Este documento describe las extensiones y mejoras implementadas en el repositorio sobre la base de Shizuku (`v13.6.0.r1102.18db54dc`, `targetSdk=36`, `minSdk=24`).

## Arquitectura real de módulos

- **Upstream conservado:** `:server`, `:starter`, `:shell`, `:manager`, `:common`, `:api/*`.
- **Extensiones (`ext/`):**
  - `:ext:core` — contratos base, `DiagnosticLog`, `OperationResult`, `StartResult` (sin dependencias Android).
  - `:ext:runtime` — `ShizukuClient`, `ShizukuRuntime`, cliente ADB/TLS propio, `DefaultAdbServerLauncher`, `AdbTcpModeActivator`, `NetworkShizukuStartOperation`.
  - `:ext:network` (`ext/features/network`) — descubrimiento mDNS (`AndroidNsdMdnsDiscovery`), selector TCP/Wireless y persistencia de puerto TCP autenticado.
  - `:ext:autostart` (`ext/features/autostart`) — inicio automático tras `BOOT_COMPLETED` (desbloqueado) con WorkManager, política de parada manual y `WatchdogController`.
  - `:ext:updater` (`ext/features/updater`) — cliente de GitHub Releases, comparador de versiones (`UpdateVersionComparator`) y descarga/verificación de APK (`ApkDownloaderAndVerifier`).
  - `:ext:devhide` (`ext/features/devhide`) — controlador `DevhideController` con snapshot seguro para pausar y restaurar banderas globales de desarrollador/ADB.
  - `:ext:app` — biblioteca de composición (`ExtAppComposition`) integrada dentro de `:manager` (`moe.shizuku.privileged.api`) para mantener compatibilidad total con las apps cliente de Shizuku.

## Funcionalidades implementadas en `:manager`

### 1. Inicio rápido y resiliencia
- **Autostart y Watchdog:** inicio al arrancar el dispositivo (tras desbloqueo) y vigilancia de caídas inesperadas respetando la parada manual explícita (`ShizukuStopAction`).
- **Modo TCP clásico y activación de puerto TCP:** permite activar y autenticar un puerto ADB TCP hasta el próximo reinicio para reiniciar Shizuku incluso sin Wi-Fi.
- **Quick Settings Tile (`ShizukuTileService`):** acceso rápido para ver estado e iniciar/detener Shizuku.
- **Diagnóstico y registros (`DiagnosticsActivity`):** vista en vivo de estado del servidor, permisos, accesibilidad y eventos de `DiagnosticLog`.

### 2. Optimización de batería en 1 toque
- Permiso `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` en `AndroidManifest.xml`.
- `BatteryOptimizationHelper` usado tanto en la tarjeta de inicio (`BatteryOptimizationViewHolder`) como en *Ajustes → Optimización de batería*:
  - Solicita directamente `Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (diálogo nativo del sistema para permitir ejecución en segundo plano **Sin restricciones** de forma persistente).
  - Incluye fallback automático a `ACTION_APPLICATION_DETAILS_SETTINGS` y `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`.

### 3. Depuración inalámbrica: Vincular / Desvincular / Olvidar
- **Vincular (`adb_pair`):** cuando las notificaciones están habilitadas, inicia `AdbPairingService`, activa `adb_wifi_enabled` si `WRITE_SECURE_SETTINGS` está concedido y abre directamente la pantalla nativa de *Depuración inalámbrica* para emparejar sin pasos intermedios.
- **Desvincular (`adb_unpair`):** es independiente del estado Start/Stop de Shizuku (`button1`). Asegura que *Depuración inalámbrica* muestre dispositivos emparejados y, mediante `WirelessAdbUnpairAccessibilityService`, navega directo a **Detalles del dispositivo (`shizuku`)**.
- **Olvidar instantáneo:** detecta el clic en *Olvidar/Forget* (compatible con Material 3 / Android 14–16) y actualiza `AdbPairingState` a no emparejado de inmediato (~150 ms o al regresar a la app), tanto con Shizuku detenido como con Shizuku en ejecución.

### 4. DevHide (`Ocultar Opciones de desarrollador`)
- Ubicado en **Ajustes → Privacidad y protección por app → Ocultar Opciones de desarrollador** (`DevhideActivity`).
- Permite conceder `WRITE_SECURE_SETTINGS` vía Shizuku (`ShizukuSystemApis.grantRuntimePermission`).
- Guarda un snapshot de `DEVELOPMENT_SETTINGS_ENABLED` y `ADB_ENABLED` antes de ponerlos en `0` y restaura exactamente los valores originales (`DevhideController`, `DevhideRestoreReceiver`, notificación persistente con botón *Restaurar ahora*).
- `<queries>` para `CATEGORY_LAUNCHER` y `CATEGORY_HOME` en `AndroidManifest.xml` para listar aplicaciones instaladas en Android 11+ (`targetSdk=36`).
- **Observador opcional (`DevhideAccessibilityService`):**
  - Pausa los ajustes al entrar a las apps elegidas y los restaura al salir.
  - Ignora IMEs, paquetes transitorios del sistema/OEM (biometría, autofill, Credential Manager, Google Play Services) y overlays no-fullscreen del sistema para evitar restauraciones prematuras dentro de flujos bancarios.
  - Restaura rápido al volver al Launcher (`CATEGORY_HOME`), Ajustes o Shizuku, y aplica un periodo de gracia al cambiar a otras apps.
- **Advertencia explícita de ADB:** activar *Ocultar Depuración USB (ADB)* apaga `adbd` y detiene el servidor Shizuku en dispositivos sin root; la app muestra advertencia tanto al activar el interruptor como en el panel de estado.

### 5. Stealth Mode (`Modo sigilo del launcher`)
- Ubicado en **Ajustes → Privacidad y protección por app → Modo sigilo (ícono del launcher)** (`StealthLauncherController`).
- Utiliza `<activity-alias>` en `AndroidManifest.xml` (`.MainLauncherAlias` y `.StealthLauncherAlias` con `ic_stealth_launcher.xml`):
  - **Normal:** ícono y nombre originales de Shizuku.
  - **Disfrazado:** mostrado como *Config. del sistema* (*System Config*) con ícono neutro.
  - **Oculto del launcher:** oculta ambos alias del cajón de aplicaciones (accesible desde Quick Settings Tile o *Ajustes de Android → Aplicaciones → Shizuku*, con diálogo de confirmación previo).
- **Limitación intencional:** el `applicationId` (`moe.shizuku.privileged.api`) se mantiene sin cambios para no romper la detección por parte de las aplicaciones cliente de Shizuku. Android sin root/LSPosed no permite ocultar un paquete instalado a apps con `QUERY_ALL_PACKAGES`.

### 6. Auto-updater in-app (GitHub Releases)
- Configurado en **Ajustes → Actualizaciones (GitHub Releases)** (`owner/repo` y opción de pre-releases).
- Solo descarga por `https://` (`ApkDownloaderAndVerifier`).
- Valida `SHA-256` cuando la release expone `asset.digest` o `SHA-256:` en las notas.
- Verifica obligatoriamente que el `packageName` y los certificados de firma del APK descargado coincidan con la app instalada antes de lanzar la instalación vía `FileProvider` (`cache/updates/`).

## Compilación y pruebas

```bash
# Pruebas unitarias de los módulos ext y compilación debug
./gradlew :ext:core:test :ext:network:testDebugUnitTest :ext:runtime:testDebugUnitTest :ext:autostart:testDebugUnitTest :ext:updater:testDebugUnitTest :ext:devhide:testDebugUnitTest :ext:app:testDebugUnitTest :manager:assembleDebug

# Compilación release minificada (R8)
./gradlew :manager:assembleRelease
```

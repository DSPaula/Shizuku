# Android emulator runtime validation

**Estado:** inicio del servidor verificado; validación funcional completa pendiente.  
**Fecha:** 2026-12-19  
**Rama:** `master`  
**Commit probado:** `ec42103fc2f14776c55ccfd2879f5ff16c9ffc7b`

## Entorno de prueba

- Dispositivo: Android Emulator (`emulator-5554`).
- Sistema: Android 14 (API 34).
- ABI: `x86_64`.
- Modelo: `sdk_gphone64_x86_64`.
- APK: `shizuku-v13.6.0.r1094.ec42103f-release.apk`.
- Versión: `13.6.0.r1094.ec42103f`.
- Paquete: `moe.shizuku.privileged.api`.

## Resultados

| Comprobación | Resultado |
|---|---|
| Instalación de la APK | SUCCESS |
| Inicio de la aplicación | SUCCESS |
| Detección del dispositivo mediante ADB | SUCCESS |
| Inicio del proceso `shizuku_server` | SUCCESS |
| Conectividad de depuración inalámbrica | SUCCESS tras corregir la conectividad de red |
| Comunicación con aplicaciones cliente | PENDIENTE |
| Ejecución de operaciones privilegiadas | PENDIENTE |

## Incidencia de conectividad

Durante el primer intento, la conexión inalámbrica estableció correctamente el handshake TLS, pero se interrumpió antes de completar el inicio del servidor.

La causa identificada fue la conectividad de red: el equipo estaba conectado a la red VPN de Proxmox PVE y el emulador no tenía acceso adecuado a la red necesaria.

Tras conectar el equipo directamente a la red mediante Ethernet, el servidor pudo iniciarse correctamente.

## Evidencia de ejecución

La inspección de procesos mediante `adb shell ps -A` confirmó:

- Proceso de la aplicación: `moe.shizuku.privileged.api`.
- Proceso del servidor: `shizuku_server`.

El proceso `shizuku_server` confirma que el servidor se inició en el entorno probado.

La consulta `service check shizuku` devolvió `Service shizuku: not found`. Este resultado, por sí solo, no demuestra que el servidor esté detenido ni permite confirmar la disponibilidad del Binder para aplicaciones cliente.

## Alcance y limitaciones

Esta prueba verifica la instalación de la APK y el inicio del proceso del servidor en un emulador Android 14.

No demuestra todavía:

- Que una aplicación cliente pueda conectarse al Binder de Shizuku.
- Que la autorización de aplicaciones cliente funcione correctamente.
- Que las operaciones privilegiadas mediante ADB se ejecuten correctamente.
- Que el comportamiento sea equivalente en dispositivos físicos o en otras versiones de Android.

Estas comprobaciones deberán realizarse antes de considerar completa la validación funcional.

## Conclusión

**Resultado: SUCCESS — inicio del servidor verificado en Android Emulator.**

La validación funcional integral de Shizuku permanece pendiente de las pruebas de comunicación con clientes y ejecución de operaciones privilegiadas.

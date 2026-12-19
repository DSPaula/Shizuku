# Binder lifecycle and service-connection hardening

**Estado:** implementado localmente; pruebas unitarias aprobadas; pendiente de revisión y validación en dispositivos antes de publicar.
**Fecha:** 2026-12-19
**Rama del submódulo `api`:** `fix/binder-lifecycle`

## Propósito

Registro técnico de las correcciones del cliente Shizuku relacionadas con el ciclo de vida del Binder, las reconexiones y la gestión concurrente de callbacks. Este documento conserva las razones de los cambios y las comprobaciones pendientes antes de publicar el fork.

## Problemas identificados

1. **Estado obsoleto entre conexiones:** una conexión anterior podía competir con una nueva y publicar metadatos o callbacks que ya no correspondían al Binder vigente.
2. **Desconexión:** era necesario invalidar coherentemente el estado local para evitar que getters, permisos o listeners utilizaran información de una conexión anterior.
3. **Orden de notificación:** en V11/V13, los listeners de Binder recibido no debían ejecutarse antes de que estuvieran disponibles los metadatos de la aplicación. El flujo pre-V11 debía conservar su comportamiento.
4. **Modificación concurrente de callbacks:** los callbacks podían quitarse a sí mismos durante su iteración, provocando `ConcurrentModificationException`. Dos pruebas reprodujeron este defecto.
5. **Caché concurrente:** las operaciones compuestas de consulta, creación y retirada requerían sincronización explícita.

## Cambios realizados

### `api/src/main/java/rikka/shizuku/Shizuku.java`

- Introducción de identidad interna por conexión (`Connection`) para asociar Binder, aplicación y `DeathRecipient`.
- Protección del estado de conexión y metadatos mediante `BINDER_LOCK`.
- Validación de identidad antes de publicar metadatos o procesar callbacks.
- Limpieza del estado asociado a la conexión anterior al desconectar.
- Separación de los bloqueos de los distintos grupos de listeners.
- Ejecución de IPC y callbacks externos fuera de los bloqueos globales.
- Ajuste del momento de notificación: V11/V13 esperan a la publicación de metadatos; pre-V11 conserva la notificación compatible.
- Conservación del fallback V13 a V11.

### `api/src/main/java/rikka/shizuku/ShizukuServiceConnection.java`

- Protección del conjunto de `ServiceConnection` mediante un bloqueo propio.
- Uso de snapshots para recorrer callbacks sin iterar directamente sobre un conjunto modificable.
- Validación de generación y registro antes de ejecutar cada callback.
- Invalidación de notificaciones pendientes mediante generación en `clearConnections()`.
- Procesamiento único de la muerte del Binder y limpieza de su referencia.
- Retirada inmediata de la conexión muerta de la caché, antes de programar los callbacks de desconexión en el hilo principal.
- Ejecución de callbacks externos fuera del bloqueo interno.

### `api/src/main/java/rikka/shizuku/ShizukuServiceConnections.java`

- Sincronización de las operaciones compuestas de consulta, creación y retirada de entradas.
- Retirada por identidad de instancia para evitar eliminar otra conexión equivalente.

### `api/build.gradle` y pruebas

- Incorporación de JUnit 4.13.2 y Robolectric 4.15.
- Nuevas pruebas de regresión en `api/src/test/` para el ciclo de vida del Binder y los callbacks de servicios.

## Compatibilidad y alcance

- No se modificó el contrato AIDL.
- No se cambiaron las firmas públicas de la API de Shizuku.
- Se conservaron los caminos pre-V11, V11 y V13, incluido el fallback V13 a V11.
- Las correcciones reducen las ventanas de carrera observadas; no constituyen una demostración formal de ausencia de toda carrera posible bajo cualquier intercalado concurrente.

## Verificación realizada

Comando ejecutado desde `api/`:

```bash
LD_LIBRARY_PATH="$HOME/Android/Sdk/build-tools/36.0.0/lib64" ../gradlew :api:testDebugUnitTest --tests rikka.shizuku.ShizukuServiceConnectionTest --tests rikka.shizuku.ShizukuBinderLifecycleTest --console=plain

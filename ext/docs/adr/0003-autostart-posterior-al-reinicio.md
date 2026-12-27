# ADR 0003: Autostart posterior al reinicio

- Estado: Aceptado
- Fecha: 2026-12-20
- Ámbito: `ext/features/autostart/` y `ext/runtime/start/`

## 1. Contexto

La arquitectura propia dispone de `ext/core` y `ext/runtime`.

En runtime ya existen:

- `ShizukuClient`: abstracción para observar Shizuku, consultar el
  estado del Binder y consultar permisos.
- `ShizukuClientImpl`: implementación basada en la API pública de Shizuku.
- `FeatureRegistry`: registro de funcionalidades, sin responsabilidades
  de activación o inicio.

La primera funcionalidad que requiere una operación concreta es
autostart: intentar iniciar el servidor Shizuku después de reiniciar
el dispositivo.

El objetivo es reducir la intervención manual sin asumir que Android
garantiza el inicio bajo cualquier condición de red, energía o
restricción del sistema.

Se estudió Shizuku-Next como referencia técnica. Sus mecanismos se
utilizarán únicamente como referencia selectiva, conforme a las reglas
de licencia y atribución del ADR 0001.

## 2. Decisión

Se implementará una primera versión de autostart posterior al
desbloqueo del dispositivo.

La operación utilizará:

1. `BOOT_COMPLETED` como evento de inicio.
2. Una preferencia explícita para habilitar o deshabilitar autostart.
3. Una marca persistente para respetar la parada manual.
4. TCP clásico cuando el modo TCP esté habilitado, probando primero el
   último puerto que haya completado una conexión ADB autenticada.
5. Wireless como alternativa cuando TCP no esté disponible, reutilizando
   la identidad RSA compartida y persistida antes de iniciar un nuevo pairing.
6. WorkManager para programar el trabajo, gestionar el backoff y
   evitar ejecuciones simultáneas.
7. Confirmación de disponibilidad de Binder antes de informar éxito.

La primera versión no implementará Direct Boot, watchdog, un listener TCP
persistente ni la activación automática del modo TCP. Recordar el modo TCP
elegido y el último puerto autenticado no implica activar ni mantener un
listener.

## 3. Separación de responsabilidades

### 3.1. `ext/features/autostart/`

Será responsable de la política funcional de autostart:

- Preferencia para habilitar o deshabilitar la funcionalidad.
- Receiver de `BOOT_COMPLETED`.
- Habilitación y deshabilitación dinámica del receiver.
- Persistencia de la decisión de parada manual.
- Programación y cancelación del trabajo de autostart.
- Integración con WorkManager.
- Registro de eventos propios de la funcionalidad.

El receiver tendrá una responsabilidad limitada: comprobar que
corresponde reaccionar al evento y solicitar el trabajo. No realizará
descubrimiento de transporte ni conexión ADB.

### 3.2. `ext/runtime/start/`

Será responsable de la operación técnica de inicio del servidor:

- Selección y comprobación del transporte.
- Descubrimiento del servicio Wireless cuando corresponda.
- Conexión mediante el protocolo ADB.
- Autenticación y envío del comando de inicio.
- Espera acotada de confirmación de Binder.
- Liberación de sockets y recursos ante éxito, fallo o cancelación.

No administrará la preferencia de autostart ni decidirá si el usuario
desea iniciar automáticamente el servidor.

### 3.3. Componentes existentes

`ShizukuClient` seguirá siendo la fuente de observación del estado
de Shizuku y de disponibilidad de Binder.

La confirmación del inicio reutilizará `ShizukuClient.isBinderAlive()`
y su mecanismo de notificación de cambios. La espera deberá ser
acotada y contemplar la carrera entre registrar un listener y consultar
el estado actual.

No se creará un segundo monitor Binder.

`FeatureRegistry` no participará en la operación de inicio.

No se creará `runtime/lifecycle/` ni un coordinador general. Se mantiene
la decisión del ADR 0002.

## 4. Preferencias y persistencia

La primera versión utilizará `SharedPreferences` en almacenamiento
normal protegido por credenciales, puesto que el inicio antes del
desbloqueo está expresamente excluido.

Ubicación conceptual:

- Responsable: `ext/features/autostart/`.
- Nombre del archivo: `autostart_prefs`.

Claves acordadas:

| Clave | Tipo | Significado |
|---|---|---|
| `autostart_enabled` | Boolean | Indica si autostart está habilitado. |
| `manual_stop_at` | Long | Marca temporal de la última parada manual; `0` significa que no existe una marca activa. |

La configuración de transporte ADB tendrá persistencia propia, separada de
`autostart_prefs`. Conservará el modo TCP habilitado/deshabilitado y el último
puerto TCP que haya completado una conexión ADB autenticada. No se guardará
como último puerto válido un puerto meramente detectado o sondeado.

La configuración de transporte no modificará la preferencia de autostart ni
la marca de parada manual. Las identidades criptográficas se conservarán en
el almacenamiento seguro definido por ADR 0005.

Deshabilitar autostart no equivale a detener Shizuku. Son decisiones
independientes.

## 5. Parada manual

La decisión explícita del usuario de detener Shizuku debe prevalecer
sobre el inicio automático.

| Evento | Comportamiento |
|---|---|
| El usuario detiene Shizuku manualmente | Registrar `manual_stop_at`. Cancelar el trabajo pendiente. |
| Se recibe `BOOT_COMPLETED` con marca activa | No programar el inicio. |
| Se solicita iniciar explícitamente | Limpiar la marca y permitir una nueva operación. |
| Binder confirma que Shizuku está funcionando | Limpiar la marca; cancelar trabajo pendiente si no existe una operación propia en curso. |
| Shizuku deja de funcionar inesperadamente | No registrar una parada manual. |

Un reinicio no borrará por sí mismo la decisión de parada manual.

Esta política se implementará en `ext/`. No se modificará
`ShizukuSettings` ni se incorporará lógica de autostart al código
upstream.

## 6. Selección del transporte

### 6.1. TCP clásico

TCP clásico solo podrá seleccionarse cuando se cumplan las condiciones
necesarias:

- El modo TCP está habilitado explícitamente.
- Se prueba primero el último puerto TCP autenticado y persistido.
- Si no existe un puerto recordado válido, podrá utilizarse el puerto
  candidato configurado o descubierto por el mecanismo permitido.
- Una comprobación real confirma que el listener acepta conexiones.

El puerto recordado es una optimización, no una garantía: después de cada
reinicio se comprobará de nuevo el listener mediante un socket con timeout
corto y se completará la autenticación ADB. Si el puerto ya no escucha o la
autenticación falla, no se considerará disponible y se continuará con
Wireless.

El último puerto solo se actualizará después de completar correctamente
la conexión y autenticación ADB clásica. Una propiedad del sistema o una
sonda TCP satisfactoria no demuestran por sí solas que exista una sesión
ADB funcional.

La comprobación del socket no sustituye la autenticación ni la validación
posterior del protocolo ADB.

### 6.2. Wireless

Si TCP clásico no está disponible, se utilizará el mecanismo de
descubrimiento Wireless mediante mDNS.

Se distinguirán los servicios:
- `_adb-tls-connect._tcp`: descubrimiento del endpoint de conexión Wireless.
- `_adb-tls-pairing._tcp`: descubrimiento del endpoint de pairing.

Cada resultado de descubrimiento conservará el host y el puerto del endpoint;
no se reducirá a almacenar únicamente el puerto.

Wireless intentará primero utilizar la identidad RSA compartida y persistida,
utilizada tanto para la autenticación ADB clásica como para la identidad de
cliente TLS Wireless. Solo cuando no exista una identidad utilizable, haya
sido revocada o el dispositivo la rechace se iniciará el pairing.

El pairing de primera versión será automático mediante la captura del código
por el AccessibilityService de `ext/app/`. Runtime recibirá el código mediante
un contrato `PairingCodeProvider`, sin depender directamente del servicio de
accesibilidad ni de clases de interfaz. La introducción manual del código
será únicamente el fallback cuando la captura automática no esté habilitada
o falle. El usuario deberá abrir la pantalla de pairing del sistema.

Wireless necesita conectividad de red. El trabajo deberá esperar
conectividad cuando la operación seleccionada la requiera.

El WorkRequest de autostart no impondrá NetworkType.CONNECTED
como restricción global. El Worker debe poder ejecutarse para comprobar
primero si TCP clásico está escuchando, incluso cuando no haya Wi-Fi o
la conectividad disponible sea únicamente móvil.

Si TCP clásico está disponible, se utilizará sin exigir conectividad
Wi-Fi. Si no está disponible, el Worker comprobará la conectividad
necesaria para intentar Wireless y su descubrimiento mDNS. Cuando no
haya conectividad o el descubrimiento no permita continuar, la operación
devolverá RETRYABLE_FAILURE conforme a la política de reintentos del
ADR 0003.

Una restricción CONNECTED solo sería admisible en un WorkRequest
independiente cuya ejecución ya esté destinada exclusivamente a
Wireless; no debe bloquear la comprobación inicial de TCP clásico.

### 6.3. Transportes excluidos

No se habilitarán automáticamente Root, USB ni System.

No se activará TCP persistente para crear artificialmente un listener.

## 7. Política de ejecución y reintentos

Se utilizará un trabajo de ejecución única mediante WorkManager.

La política aprobada distingue el intento inicial de los reintentos:

- Un intento inicial.
- Hasta cinco reintentos adicionales.
- Seis ejecuciones totales como máximo.

El backoff exponencial será:

| Ejecución | Espera anterior |
|---|---:|
| Inicial | Sin espera |
| Reintento 1 | 1 minuto |
| Reintento 2 | 2 minutos |
| Reintento 3 | 4 minutos |
| Reintento 4 | 8 minutos |
| Reintento 5 | 16 minutos |

La ventana acumulada de espera será aproximadamente 31 minutos,
sin contar el tiempo de ejecución ni los períodos durante los cuales
WorkManager espere a que se cumplan sus restricciones.

WorkManager no ofrece un `setMaxAttempts` público. El límite se
controlará mediante la información de intentos disponible en el
Worker (`runAttemptCount`) o un mecanismo equivalente, verificando
que el intento inicial más los cinco reintentos sean el máximo.

Cuando se agoten los intentos:

- Se devolverá un resultado final de fallo.
- Se registrará el error.
- No se volverá a programar automáticamente un bucle de intentos.
- Se esperará a un nuevo `BOOT_COMPLETED` o a una solicitud explícita
  del usuario.

No se implementará un bucle propio de reintentos ni un proceso
permanente de búsqueda de conexión.

## 8. Trabajo único y eventos concurrentes

El nombre único acordado será:

`autostart_start`

Política de programación:

| Evento | Política |
|---|---|
| `BOOT_COMPLETED` | `ExistingWorkPolicy.KEEP` |
| Solicitud explícita de inicio | `ExistingWorkPolicy.REPLACE` |
| Parada manual | `cancelUniqueWork("autostart_start")` |
| Binder disponible externamente | Cancelar trabajo pendiente si no existe una operación propia en curso. |

La implementación deberá impedir operaciones simultáneas y tratar
correctamente las carreras entre cancelación, inicio explícito,
evento de arranque y disponibilidad externa de Binder.

## 9. Receiver y habilitación dinámica

El receiver de arranque se declarará inicialmente deshabilitado
en el manifest (`android:enabled="false"`).

Cuando el usuario habilite autostart, la aplicación habilitará el
componente mediante `PackageManager.setComponentEnabledSetting`.
Cuando lo deshabilite, el componente volverá a quedar deshabilitado.

La aplicación deberá reconciliar el estado del componente con la
preferencia persistida al inicializarse.

El manifest deberá declarar los permisos y el evento de arranque
necesarios. El comportamiento se validará después del desbloqueo.

La integración definitiva del manifest se realizará cuando exista
el módulo de aplicación que consuma la funcionalidad.

## 10. Confirmación de Binder

El envío satisfactorio del comando ADB no equivale a que Shizuku
esté funcionando.

La operación distinguirá:

1. Transporte descubierto.
2. Conexión ADB establecida y autenticada.
3. Comando de inicio enviado.
4. Binder disponible y confirmado.

Solo el cuarto estado permite informar éxito.

La confirmación utilizará el `ShizukuClient` existente. La espera
tendrá un timeout definido durante el diseño técnico y deberá retirar
sus listeners y liberar recursos al finalizar.

La disponibilidad de Binder no debe confundirse con la concesión
de permisos Shizuku a la aplicación.

## 11. Registro y diagnóstico

Se utilizará el tag:

`ExtAutostart`

Se registrarán mediante `Log.i`, `Log.w` y `Log.e`, según corresponda:

- Recepción y evaluación del evento de arranque.
- Preferencia y decisión de parada manual.
- Transporte seleccionado y motivo.
- Fallos de descubrimiento, conexión y autenticación.
- Resultado del comando de inicio.
- Resultado y timeout de la confirmación Binder.
- Número de intento y agotamiento de reintentos.
- Cancelación y liberación de recursos.

La primera versión no almacenará un historial persistente de logs
propio.

## 12. Cliente ADB

La aplicación no dependerá de ejecutar un subproceso `adb`.

La implementación del cliente ADB se decide en el ADR 0004:
se desarrollará un cliente propio en Java/Kotlin, con soporte para
autenticación ADB y los transportes necesarios, incluido Wireless TLS.

Shizuku-Next y el Manager de upstream se utilizarán como referencias
técnicas. No se copiará directamente `AdbClient` ni se incorporarán
dependencias del Manager únicamente para reutilizarlo.

Cualquier reutilización efectiva de código Apache 2.0 requerirá
conservar la licencia y los avisos correspondientes, identificar
los archivos modificados y revisar las licencias de las dependencias,
incluidas las criptográficas.

Antes de incorporar código o dependencias se deberán revisar:

- Licencia y obligaciones de atribución.
- Compatibilidad con Android y con la arquitectura del proyecto.
- Mantenimiento y estado de la biblioteca, si se utiliza.
- Seguridad del almacenamiento y uso de claves.
- Autenticación ADB clásica y Wireless TLS.
- Superficie de código y dependencias que realmente necesita
  la primera versión.

Cualquier código externo efectivamente incorporado deberá cumplir
la política de atribución del ADR 0001.

## 13. Fuera del alcance de esta versión

Quedan expresamente aplazados:

- Direct Boot y `LOCKED_BOOT_COMPLETED`.
- Inicio antes del desbloqueo.
- Watchdog y recuperación continua tras caída.
- Mantener un listener TCP persistente o activar automáticamente el modo
  TCP. Se permite recordar el modo elegido y el último puerto autenticado.
- Hotspot y mecanismos experimentales sin red.
- Root, USB y System como transportes automáticos.
- Activación automática de otras funcionalidades.
- Coordinador general de ciclo de vida.
- Escaneo indiscriminado de puertos.
- Módulos ADB instalables o desinstalables.
- Integraciones con Tasker, MacroDroid y otras features.

Estas capacidades requerirán requisitos verificables y decisiones
posteriores.

## 14. Referencia técnica

Repositorio consultado:

`https://github.com/rushiranpise/Shizuku-Next`

Componentes estudiados:

- `StartTransport.kt`
- `AdbStartRun.kt`
- `AdbStartWorker.kt`
- `StartNowDecision.kt`
- `BootCompleteReceiver.kt`
- `ShizukuReceiverStarter.kt`
- `AdbStarter.kt`
- `AdbClient.kt`
- `ManualStopReceiver.kt`

La referencia no implica adopción integral de su arquitectura ni
de sus políticas operativas.

## 15. Validación requerida

La implementación deberá incluir pruebas para:

1. Preferencia habilitada y deshabilitada.
2. Estado dinámico del receiver.
3. Parada manual persistente entre reinicios.
4. Inicio explícito después de una parada manual.
5. TCP clásico con listener activo.
6. Rechazo de TCP clásico cuando solo existe una propiedad, pero
   no hay listener.
7. Descubrimiento y conexión Wireless.
8. Espera de conectividad cuando corresponda.
9. Backoff y límite de seis ejecuciones totales.
10. Cancelación y reemplazo de trabajo único.
11. Solicitudes simultáneas y carreras de Binder.
12. Confirmación Binder y timeout.
13. Limpieza de sockets, listeners y recursos ante cancelación o fallo.

Además de las pruebas automatizadas, será necesaria validación
funcional en un dispositivo Android real para comprobar reinicio,
desbloqueo, Wireless Debugging, autenticación ADB y disponibilidad
de Binder.

Una compilación satisfactoria no sustituye esta validación.

## 16. Consecuencias

La primera versión tendrá un alcance acotado y una política de
reintentos finita. Se evita así mantener intentos indefinidos ante
ausencia prolongada de conectividad.

La separación entre feature y runtime mantiene la política funcional
fuera de la integración técnica de ADB y Shizuku.

El coste principal es la complejidad de implementar y validar un
cliente ADB compatible con los transportes requeridos, además de
coordinar las restricciones de WorkManager sin impedir el uso de
TCP clásico cuando no necesita conectividad Wi-Fi.

## 17. Revisión

Este ADR deberá revisarse si se amplía el alcance a Direct Boot,
watchdog, TCP persistente, otros transportes o activación de otras
funcionalidades, o si las pruebas demuestran que alguna de las
políticas aquí definidas necesita cambiar.

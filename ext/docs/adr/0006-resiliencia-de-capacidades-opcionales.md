# ADR 0006: Resiliencia frente a capacidades opcionales

- Estado: Aceptado
- Fecha: 2026-12-21
- Ámbito: `ext/runtime/`, `ext/features/network/`

## 1. Contexto

El runtime integra componentes propios y capacidades proporcionadas por
Android. Algunas capacidades pueden no existir, estar deshabilitadas o no
estar disponibles en determinados dispositivos y configuraciones.

Entre ellas se encuentran:

- Android Network Service Discovery (`NsdManager`).
- Descubrimiento mDNS de servicios ADB Wireless.
- Transportes de red y sus mecanismos de autenticación.
- Capacidades criptográficas del sistema, incluido Android Keystore.

La disponibilidad de una capacidad no debe convertirse en un requisito
implícito para inicializar o utilizar componentes independientes de ella.

En particular, el descubrimiento mDNS requiere NSD, pero TCP ADB clásico
no depende de ese servicio. Si la ausencia de NSD impide construir el
runtime, una limitación del transporte Wireless termina inutilizando
también el transporte TCP.

Esta dependencia es un acoplamiento innecesario entre capacidades
independientes.

Los ADR 0004 y 0005 definen la arquitectura ADB, la selección de
transportes y los requisitos de seguridad. Este ADR complementa esas
decisiones estableciendo cómo debe comportarse el sistema cuando una
capacidad opcional no está disponible.

## 2. Decisión

Se establece el principio de resiliencia de capacidades opcionales:

**La ausencia o indisponibilidad de una capacidad opcional no debe
inutilizar el runtime ni las capacidades independientes de ella.**

Se aplicarán las siguientes reglas:

1. El runtime podrá inicializarse aunque una capacidad opcional del
   sistema Android no esté disponible.
2. Una capacidad ausente se representará mediante un resultado explícito
   de indisponibilidad, siempre que el contrato permita continuar sin ella.
3. Los transportes conservarán su independencia. La disponibilidad de
   TCP clásico no dependerá de NSD ni de mDNS.
4. La cancelación explícita tendrá prioridad sobre la representación de
   una capacidad ausente.
5. Los errores reales de operación no se ocultarán como simples casos
   de capacidad no disponible.
6. La liberación de recursos será responsabilidad de su propietario.
   Si una operación de cierre falla y puede reintentarse, el propietario
   no declarará completado el cierre antes de que la limpieza haya
   terminado correctamente.

La ausencia de una capacidad no autoriza a omitir autenticación,
validaciones de seguridad ni requisitos del protocolo.

## 3. Aplicación a la arquitectura ADB

### 3.1. Descubrimiento mDNS

`AdbMdnsDiscovery` conserva la responsabilidad de descubrir servicios
Wireless de pairing y conexión.

Cuando Android no proporciona `NsdManager`:

- La implementación podrá construirse normalmente.
- `discoverPairingEndpoints()` devolverá una lista vacía.
- `discoverConnectionEndpoints()` devolverá una lista vacía.
- No se lanzará una excepción únicamente por la ausencia de NSD.
- La cancelación seguirá propagándose como cancelación, incluso cuando
  NSD no esté disponible.

Los servicios `_adb-tls-pairing._tcp` y `_adb-tls-connect._tcp`
continuarán siendo independientes. La ausencia de uno no autoriza a
sustituirlo por el otro.

Una lista vacía representa que no se obtuvieron endpoints; no demuestra
que el dispositivo remoto carezca de soporte Wireless.

### 3.2. Selección de transporte

`NetworkTransportSelector` mantendrá las reglas de selección de los
ADR 0004 y 0005.

La selección deberá garantizar:

- TCP clásico se evalúa de forma independiente del descubrimiento mDNS.
- La ausencia de NSD no elimina candidatos TCP válidos.
- Wireless se evalúa únicamente cuando sus capacidades necesarias
  están disponibles.
- Los endpoints Wireless conservan el host y el puerto descubiertos.
- Un endpoint descubierto no se considera autenticado por el mero
  hecho de existir.
- El último puerto TCP solo se persiste después de completar la
  autenticación ADB clásica.

La disponibilidad de red, el estado de NSD y la disponibilidad de
cada transporte son condiciones distintas. No deben combinarse en
una única condición global que descarte transportes independientes.

### 3.3. Operación de inicio

`ShizukuStartOperation` conservará el contrato de ADR 0004.

Si no existe un transporte utilizable, la operación devolverá un
`StartResult` estructurado con el `OperationError` correspondiente.

La clasificación será específica del error:

- Un fallo temporal de conectividad podrá producir
  `RETRYABLE_FAILURE`.
- Una incompatibilidad o configuración inválida que requiera
  intervención podrá producir `PERMANENT_FAILURE`.
- Una cancelación explícita producirá `CANCELLED`.

La ausencia de NSD, por sí sola, no constituye un fallo permanente
si todavía puede utilizarse TCP clásico.

La operación no declarará `STARTED` sin confirmar la disponibilidad
de Binder conforme al contrato existente.

## 4. Ciclo de vida y liberación de recursos

Los propietarios de recursos deben garantizar su liberación en los
caminos normales, de error y de cancelación.

Se aplican estas reglas:

1. El propietario de un recurso es responsable de cerrarlo.
2. El cierre debe ser idempotente cuando el contrato lo permita.
3. Si la liberación falla, el estado interno no debe afirmar que el
   recurso está completamente cerrado cuando todavía sea posible
   reintentar la limpieza.
4. Los errores de limpieza no deben ocultarse silenciosamente cuando
   comprometan la liberación efectiva del recurso.
5. La cancelación debe interrumpir o desbloquear las operaciones
   pendientes y permitir la limpieza de los recursos adquiridos.

`ShizukuRuntime` es propietario del ciclo de vida del `ShizukuClient`
compartido que recibe durante su composición. No debe cerrar ese
cliente como parte de una operación individual de inicio.

Las conexiones ADB pertenecen a la operación que las adquiere y deben
cerrarse al terminar dicha operación, sin transferir esa responsabilidad
al runtime compartido.

Los recursos temporales de descubrimiento mDNS, incluidos los listeners
y `MulticastLock`, deben liberarse al finalizar cada descubrimiento.

Esta decisión no introduce un administrador general de recursos ni
un nuevo coordinador de ciclo de vida.

## 5. Consecuencias

### 5.1. Positivas

- El runtime puede inicializarse en dispositivos sin NSD.
- TCP clásico sigue disponible independientemente de mDNS.
- La indisponibilidad de Wireless no se propaga innecesariamente a
  componentes independientes.
- La cancelación conserva una semántica distinta de la ausencia de
  endpoints.
- Los errores de recursos y cierre permanecen observables y recuperables
  cuando sea posible.
- Las condiciones de disponibilidad quedan separadas por capacidad,
  en lugar de depender de una única condición global.

### 5.2. Costes

- Los componentes deben distinguir entre capacidad ausente, resultado
  vacío y fallo operativo.
- La selección de transporte debe probarse con combinaciones diferentes
  de disponibilidad.
- Los propietarios de recursos necesitan estados de cierre coherentes
  y pruebas de reintento cuando el cierre pueda fallar.

## 6. Validación y pruebas

### 6.1. Cobertura implementada

La implementación cuenta con pruebas unitarias y de integración
ejecutadas con JUnit y Robolectric.

**Network — 17 pruebas**

| Clase | Casos relevantes |
| --- | --- |
| `AndroidNsdMdnsDiscoveryTest` | Ausencia de NSD, resultados vacíos, propagación de cancelación e igualdad de endpoints por host y puerto |
| `AndroidNsdMdnsDiscoveryModernTest` | Callback moderno, recepción del endpoint y desregistro del callback |
| `AndroidNsdMdnsDiscoveryLegacyTest` | Listeners independientes para resoluciones heredadas |
| `NetworkTransportSelectorTest` | Prioridad TCP, fallback Wireless, cancelación, disponibilidad multicast, separación pairing/conexión y persistencia del puerto solo después de autenticar TCP |
| `TcpAuthenticationRecorderTest` | Rechazo de puertos inválidos y persistencia después de autenticación correcta |

**Runtime — 70 pruebas**

| Clase o componente | Cobertura relevante |
| --- | --- |
| `ShizukuRuntimeTest` | Cierre idempotente y reintento después de un fallo de cierre |
| `ShizukuClientImplTest` | Registro y eliminación de callbacks, cambios de Binder, permisos, recuperación y aislamiento de errores de listeners |
| `NetworkShizukuStartOperationTest` | Inicio TCP sin NSD, resultado estructurado sin transportes, confirmación Binder, autenticación, cierre de conexión y cancelación |
| `ShizukuStartOperationTest` | Propagación de la señal de cancelación y resultado de la operación |
| `DefaultAdbServerLauncherTest` | Comando de lanzamiento, rutas, escape de argumentos, cancelación y propiedad de la conexión |
| `SocketAdbTransportAuthenticatorTest` | Autenticación RSA mediante firma y envío de clave pública |
| `AdbIdentityTest` y `AdbPublicKeyEncoderTest` | Persistencia de identidad, protección frente a ciphertext modificado, estructura de clave ADB y validaciones |
| `AdbMessageTest`, `AdbPacketStreamTest` y `AdbStreamClientTest` | Codificación, límites, integridad, lectura fragmentada, handshake, identificadores y cancelación |
| `FeatureRegistryTest` | Registro, consulta, eliminación, concurrencia e inmutabilidad de snapshots |

### 6.2. Resultado de ejecución

La regresión conjunta de Network y Runtime se ejecutó con:

```bash
./gradlew :ext:network:testDebugUnitTest :ext:runtime:testDebugUnitTest --rerun-tasks --console=plain
```

Los informes XML de JUnit registraron:

| Módulo | Pruebas | Fallos | Errores | Omitidas |
| --- | ---: | ---: | ---: | ---: |
| `ext/features/network` | 17 | 0 | 0 | 0 |
| `ext/runtime` | 70 | 0 | 0 | 0 |
| **Total** | **87** | **0** | **0** | **0** |

Las rutas NSD modernas y heredadas se probaron con Robolectric
en API 34 y API 33, respectivamente.

Estos resultados acreditan la ejecución satisfactoria de las pruebas
automatizadas registradas. No equivalen a una validación sobre
dispositivos físicos.

### 6.3. Validación pendiente en dispositivos

Queda pendiente comprobar en dispositivos Android reales:

- Inicialización del runtime cuando `NsdManager` no está disponible.
- Descubrimiento mDNS real de servicios Wireless.
- Comportamiento de callbacks NSD y liberación de recursos bajo
  condiciones reales del sistema.
- Inicio por TCP ADB clásico cuando el descubrimiento mDNS no está
  disponible.
- Cancelación y cierre durante operaciones reales de red.

La compilación satisfactoria no sustituye la ejecución de pruebas.
Del mismo modo, las pruebas Robolectric no sustituyen la validación
funcional en dispositivos físicos.

## 7. No objetivos

Este ADR no introduce:

- Un mecanismo alternativo de descubrimiento Wireless.
- Escaneo indiscriminado de puertos.
- Activación automática de Wireless Debugging.
- Creación automática de listeners TCP.
- Un nuevo protocolo de pairing.
- Una implementación TLS Wireless que todavía no exista.
- Un fallback criptográfico que omita la autenticación.
- Un coordinador general del ciclo de vida de las funcionalidades.
- Nuevas interfaces sin un consumidor concreto.

La disponibilidad de Android Keystore y de otras capacidades
criptográficas deberá tratarse conforme a los requisitos de seguridad
del ADR 0005. La degradación de una capacidad criptográfica nunca
debe presentarse como equivalente en seguridad a la capacidad ausente.

## 8. Relación con otros ADR

- ADR 0001 establece los límites entre `core`, `runtime`, `features`
  y `app`. Este ADR no modifica esos límites.
- ADR 0002 conserva las decisiones de coordinación del ciclo de vida.
- ADR 0003 define la política de Autostart y sus reintentos.
- ADR 0004 define los contratos de inicio y la arquitectura ADB.
- ADR 0005 define el alcance de ADB, pairing, seguridad y lanzamiento
  del servidor.

Este ADR complementa los ADR 0004 y 0005 en materia de disponibilidad
y resiliencia. No reemplaza sus contratos ni modifica el orden de
selección de transportes.

## 9. Revisión

Cualquier modificación que convierta una capacidad opcional en
requisito obligatorio del runtime deberá justificarse mediante una
revisión arquitectónica.

La implementación deberá conservar la independencia entre capacidades
y demostrarla mediante pruebas que simulen la ausencia de servicios
del sistema Android.

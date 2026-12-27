# ADR 0004: Contratos de inicio y arquitectura ADB

- Estado: Aceptado
- Fecha: 2026-12-20

## Contexto

Las etapas 3 y 4 definieron el comportamiento de Autostart y su política
de reintentos. Este ADR establece los contratos mínimos de la operación
de inicio y las decisiones arquitectónicas para la integración ADB.

El comportamiento de Autostart permanece definido en el ADR 0003.
Este documento define cómo se ejecuta y confirma una operación de inicio
desde runtime.

La primera versión no implementará un coordinador general del ciclo de
vida de las features, Direct Boot, Watchdog, Root ni activación de otras
funciones.

## 1. Separación de responsabilidades

Se mantienen las siguientes responsabilidades:

- La aplicación es propietaria de la instancia compartida de
  ShizukuClient.
- ShizukuClient observa el Binder y el estado de permisos.
- ShizukuStartOperation ejecuta una operación completa de inicio.
- El componente Autostart decide cuándo solicitar el inicio.
- WorkManager ejecuta el trabajo y administra los reintentos.
- FeatureRegistry administra registros de features, no inicia ni activa
  operaciones.

ShizukuStartOperation no debe cerrar ni apropiarse del ciclo de vida
de la instancia compartida de ShizukuClient.

## 2. Contrato StartResult

StartResult será un modelo inmutable ubicado en:

    ext/core/start/

Representará el resultado de una operación de inicio mediante cinco
estados:

- STARTED: el comando de inicio se ejecutó y Binder fue confirmado.
- ALREADY_RUNNING: Binder ya estaba disponible antes de iniciar.
- RETRYABLE_FAILURE: ocurrió un fallo temporal que permite reintentar.
- PERMANENT_FAILURE: ocurrió un fallo que no debe reintentarse
  automáticamente.
- CANCELLED: la operación terminó por una solicitud de cancelación.

### 2.1. Relación con OperationError

Se reutilizará OperationError, existente en ext/core. No se creará
una jerarquía de errores duplicada.

Las invariantes de StartResult serán:

| Estado | OperationError |
| --- | --- |
| STARTED | Ausente |
| ALREADY_RUNNING | Ausente |
| RETRYABLE_FAILURE | Obligatorio |
| PERMANENT_FAILURE | Obligatorio |
| CANCELLED | Ausente |

CANCELLED no lleva OperationError: representa una terminación solicitada,
no un fallo operativo.

El Javadoc de StartResult deberá documentar expresamente estas
invariantes. Los constructores o fábricas deberán impedir combinaciones
inconsistentes.

La clasificación entre fallo temporal y permanente corresponde a la
operación de inicio, con información suficiente para que WorkManager
decida si reintenta.

## 3. Contrato ShizukuStartOperation

La interfaz ShizukuStartOperation pertenecerá a:

    ext/runtime/start/

Su responsabilidad será ejecutar una operación completa de inicio:

1. Comprobar si Binder ya está disponible.
2. Seleccionar el transporte disponible.
3. Establecer la conexión ADB.
4. Enviar el comando de inicio.
5. Confirmar la disponibilidad de Binder.
6. Devolver StartResult.
7. Liberar los recursos propios de la operación.

La firma conceptual será:

    StartResult execute(CancellationSignal cancellationSignal);

CancellationSignal pertenece a Android; por tanto, este contrato se
ubica en runtime y no en core.

La implementación podrá utilizar una operación bloqueante con timeouts
acotados, ejecutada en un hilo de trabajo de WorkManager. La espera de
interacción mediante PairingCodeProvider también deberá estar acotada y
ser compatible con el tiempo máximo de ejecución del Worker. No se añadirá
infraestructura asíncrona adicional sin una necesidad demostrada.

## 4. Confirmación de Binder

La confirmación de Binder es obligatoria antes de informar STARTED.

La implementación deberá:

- Registrar el listener de estado.
- Volver a consultar el estado actual después del registro para evitar
  perder una transición.
- Considerar que el listener puede ejecutarse inmediatamente.
- Esperar con un límite temporal.
- Retirar el listener en finally.
- Respetar la cancelación y liberar los recursos de espera.

La disponibilidad de Binder no equivale a disponer del permiso de
Shizuku. Son condiciones diferentes y deben conservarse separadas.

La operación no cerrará ShizukuClient, que pertenece a la aplicación.

## 5. Integración con WorkManager

La traducción de resultados será:

| StartResult | Resultado de WorkManager |
| --- | --- |
| STARTED | Result.success() |
| ALREADY_RUNNING | Result.success() |
| RETRYABLE_FAILURE | Result.retry() |
| PERMANENT_FAILURE | Result.failure() |
| CANCELLED | No se traduce a un resultado ordinario de Worker; la cancelación se gestiona mediante WorkManager. |

CANCELLED representa la terminación de la operación por cancelación.
No debe convertirse en Result.success(), Result.retry() ni
Result.failure(); WorkManager no ofrece un Result.cancelled() para
devolver desde doWork().

La cancelación del trabajo debe solicitarse mediante los mecanismos
de WorkManager, como cancelUniqueWork(). Cuando WorkManager detenga el
Worker, este debe respetar la señal de parada, comprobar isStopped()
cuando corresponda y propagar la cancelación a la operación en curso.
La operación debe liberar sus recursos y terminar sin iniciar otra
operación ni programar un reintento. WorkManager es responsable de
mantener el estado CANCELLED del trabajo detenido.

La política de una ejecución inicial y cinco reintentos, con intervalos
de 1, 2, 4, 8 y 16 minutos, permanece definida en el ADR 0003 y será
responsabilidad del Worker. StartResult no administrará contadores ni
temporizadores de reintento.

## 6. Decisión sobre la arquitectura ADB

Se implementará un cliente ADB independiente para esta aplicación.
Las implementaciones del Manager y Shizuku-Next se utilizarán como
referencias técnicas, no como código que deba copiarse íntegramente.

No se utilizará el ejecutable adb mediante subprocess: una aplicación
Android normal no puede asumir que dispone de esa herramienta.

### 6.1. Componentes de referencia

- AdbProtocol: referencia para las constantes del protocolo.
- AdbMessage: referencia para la estructura de mensajes; la nueva
  implementación tendrá validaciones robustas.
- AdbClient: referencia de flujo, no se copiará directamente.
- AdbKey y AdbKeyStore: identidad RSA compartida por la autenticación ADB
  clásica y la identidad de cliente TLS Wireless. La implementación
  criptográfica y su persistencia serán responsabilidades diferenciadas.
- AdbMdns: referencia de descubrimiento; se implementará desacoplado
  de Lifecycle.
- AdbPairingClient: incluido en la primera versión para pairing Wireless.
- AccessibilityService: pertenece a `ext/app/`; captura el código y no
  acopla el protocolo ADB a la interfaz de usuario.
- BootCompleteReceiver del Manager: no se reutilizará directamente.
- starter.cpp: referencia para estudiar el mecanismo de ejecución del
  servidor, cuya distribución se definirá en la etapa 7.

No se incorporarán dependencias del Manager únicamente para reutilizar
estos componentes.

### 6.2. Selección de transporte

La selección seguirá este orden:

1. Si el modo TCP está habilitado, probar primero el último puerto que haya
   completado una conexión ADB autenticada.
2. Comprobar que el listener de ese puerto sigue activo y completar la
   autenticación ADB. Si falla, descartar ese candidato para esta operación.
3. Si TCP no está disponible, descubrir mediante mDNS el servicio
   `_adb-tls-connect._tcp`, conservando el host y el puerto del endpoint.
4. Reutilizar la identidad RSA compartida y persistida. Si falta, fue revocada
   o el dispositivo la rechaza, descubrir `_adb-tls-pairing._tcp` y ejecutar
   el pairing definido en ADR 0005.

El último puerto autenticado se persistirá únicamente después de completar
la conexión ADB clásica. Recordar el puerto no activa TCP ni crea un listener.

Una propiedad del sistema, por sí sola, no demuestra que exista un listener
TCP. El descubrimiento mDNS identifica un servicio; no establece la conexión
ADB ni inicia el servidor.

El pairing automático utilizará la captura del código desde el
AccessibilityService de `ext/app/`; la introducción manual será solo fallback.
Runtime recibirá el código mediante el contrato `PairingCodeProvider`,
sin depender directamente del servicio de accesibilidad ni de clases UI.

La conexión, autenticación y envío del comando corresponden al cliente ADB.

### 6.3. Seguridad y robustez

La implementación deberá incluir:

- Timeouts explícitos de conexión, lectura y escritura.
- Límite superior de tamaño para mensajes entrantes.
- Validación de cabecera, magic, longitud y checksum.
- Validación de comandos y estados del protocolo.
- Gestión segura y persistente de la identidad ADB.
- Android Keystore cuando corresponda.
- TLS conforme al protocolo ADB y verificación explícita de la identidad
  del dispositivo, con el modelo de confianza documentado y auditado.
- Ausencia de registros de claves privadas, tokens y material sensible.
- Cierre garantizado de sockets y streams en todos los caminos de error.
- Tratamiento explícito de errores de autenticación y desconexión.

La implementación de referencia de Shizuku-Next presenta un
`trustManager.checkServerTrusted` vacío. Esto no constituye una validación
convencional de cadena PKI. Antes de adoptar un comportamiento equivalente
se deberá auditar el protocolo de pairing, la vinculación criptográfica de
la identidad del dispositivo y la autenticación efectiva del handshake.
No se afirmará que existe validación PKI convencional si no se implementa.

En ningún caso se omitirá la autenticación del protocolo ADB.

La primera versión reutilizará la identidad Wireless previamente emparejada
cuando siga siendo válida. Si no existe o el dispositivo la rechaza, se
realizará el pairing automático definido en ADR 0005, con entrada manual
del código únicamente como fallback.

La configuración del modo TCP y del último puerto autenticado tendrá
persistencia separada de las identidades criptográficas. El puerto no es
un secreto; las claves privadas y credenciales TLS sí requieren protección
mediante Android Keystore cuando sea compatible.

### 6.4. Clasificación de errores

Los errores temporales de red, desconexiones y timeouts podrán producir
RETRYABLE_FAILURE.

Los errores que requieran intervención permanente, como una incompatibilidad
del protocolo o una configuración inválida que el usuario deba corregir,
podrán producir PERMANENT_FAILURE.

La necesidad de pairing no se clasificará por sí sola como un fallo
permanente: representa una interacción necesaria para continuar el inicio.
La operación solicitará el código mediante `PairingCodeProvider` y continuará
cuando lo reciba.

La espera tendrá un límite explícito. Si el código no puede obtenerse dentro
de ese límite o el proveedor está temporalmente indisponible, la operación
devolverá `RETRYABLE_FAILURE` con un `OperationError` cuyo código identifique
la condición, por ejemplo `PAIRING_CODE_UNAVAILABLE`. No se utilizará
`PERMANENT_FAILURE` para representar la mera ausencia temporal del código.

Si la operación recibe una cancelación explícita mediante su
`CancellationSignal`, devolverá `CANCELLED`. La cancelación solicitada por
el usuario a través de la interfaz de pairing deberá propagarse como
cancelación de la operación cuando corresponda. La condición no se ocultará
como un error genérico.

La clasificación deberá basarse en el error concreto, no en una
conversión indiscriminada de todas las excepciones a fallos reintentables.

## 7. Licencias y reutilización

Antes de reutilizar código externo se revisarán su licencia, avisos
de copyright y obligaciones de atribución.

Para código Apache License 2.0 reutilizado se conservará una copia
de la licencia, los avisos aplicables y la identificación de los
archivos modificados.

También se revisarán individualmente las licencias de las dependencias
criptográficas y de red que se incorporen.

## 8. Alcance excluido

La implementación de los contratos y componentes descritos en este ADR
se realizará siguiendo el plan de implementación de `ext/`. ADR 0005
concreta el alcance de ADB, pairing y distribución del servidor.

Quedan fuera de esta decisión Direct Boot, Root y Watchdog. La distribución
y ejecución del servidor, incluyendo `:server`, `libshizuku.so`,
`app_process`, rutas, permisos y compatibilidad ABI, queda definida por ADR
0005.

La existencia de contratos o decisiones documentadas no significa que el
cliente ADB, el pairing o el lanzamiento del servidor ya estén implementados.

## 9. Consecuencias

Los contratos de resultado e inicio están definidos, pero la implementación
funcional de ADB, mDNS, pairing, Starter y confirmación integral del Binder
sigue pendiente de las etapas correspondientes del plan. La compilación de
los contratos existentes no demuestra que esos flujos estén implementados.

Este ADR complementa el ADR 0003:
- ADR 0003 define cuándo y bajo qué condiciones Autostart solicita
  el inicio.
- ADR 0004 define los contratos y la arquitectura ADB/runtime usados
  para ejecutar y confirmar ese inicio.

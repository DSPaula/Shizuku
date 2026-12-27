# ADR 0005: Alcance de ADB, pairing automático y lanzamiento del servidor

- Estado: Aceptado
- Fecha: 2026-12-20

## Contexto

La implementación independiente necesita iniciar Shizuku desde el entorno
ADB y ejecutar el servidor sin acoplar la arquitectura `ext/` a los módulos
originales. Antes de implementar el cliente, el pairing y el Starter deben
quedar fijados el protocolo, los requisitos de seguridad, el empaquetado y
el contrato de lanzamiento.

Los módulos originales `api/`, `common/`, `manager/`, `server/`, `shell/` y
`starter/` permanecen intactos. Su código se utiliza únicamente como referencia
técnica para mantener la compatibilidad necesaria.

Este ADR completa las decisiones de transporte y seguridad de ADR 0003 y ADR
0004. Cuando exista una contradicción explícita, este ADR sustituye las
exclusiones anteriores relativas al cliente ADB, TLS, pairing y distribución
del servidor.

## 1. Alcance del cliente ADB

La primera versión implementará su propio cliente Java/Kotlin bajo
`ext/runtime`. No se copiará directamente la implementación del Manager
original.

### 1.1. Selección del transporte

El orden de selección será:

1. Si el modo TCP está habilitado, probar primero el último puerto que haya
   completado una conexión ADB clásica autenticada.
2. Confirmar que el listener de ese puerto sigue activo y completar la
   autenticación ADB. Si el puerto recordado ya no funciona, descartarlo para
   esta operación.
3. Si TCP no está disponible, descubrir mediante mDNS el servicio
   `_adb-tls-connect._tcp`, conservando el host y el puerto del endpoint,
   y establecer la conexión TLS.
4. Reutilizar la identidad RSA compartida y persistida; realizar pairing
   únicamente si no existe una identidad utilizable o el dispositivo la
   rechaza. Para ello, descubrir `_adb-tls-pairing._tcp`.

El modo TCP y el último puerto autenticado se persistirán como configuración
de transporte, separados de las claves criptográficas y de las preferencias
de autostart. Recordar el modo o el puerto no activa TCP ni crea un listener.

Una propiedad del sistema, un puerto conocido o un resultado mDNS no demuestran
por sí solos que exista una conexión ADB funcional.

El descubrimiento mDNS distinguirá los servicios:
- `_adb-tls-connect._tcp`: endpoint de conexión TLS Wireless.
- `_adb-tls-pairing._tcp`: endpoint del protocolo de pairing.

Se conservarán el host y el puerto de cada endpoint. Descubrir un servicio
no equivale a establecer una conexión ni a completar la autenticación.

### 1.2. TCP ADB clásico

La implementación deberá contemplar:

1. Conexión TCP a `127.0.0.1:<port>`.
2. Intercambio `A_CNXN`, con negociación de versión y tamaño máximo de datos.
3. Procesamiento de `A_AUTH`.
4. Firma RSA del token de autenticación cuando el dispositivo la solicite.
5. Apertura del canal `shell:` mediante `A_OPEN`.
6. Procesamiento de `A_OKAY`, `A_WRTE` y `A_CLSE`.
7. Envío del comando de inicio mediante `A_WRTE`.
8. Cierre de sockets y recursos en todos los caminos de ejecución.

La autenticación ADB clásica y la identidad de cliente TLS Wireless
utilizarán la misma identidad RSA persistida. La implementación deberá
adaptar esa clave al mecanismo de firma ADB y a la identidad/certificado
de cliente TLS requeridos por cada protocolo, sin generar identidades
independientes para ambos transportes.

El último puerto TCP autenticado se actualizará únicamente después de que
la conexión clásica haya completado la autenticación ADB. Una comprobación
de socket satisfactoria no basta para persistirlo. Si el puerto recordado
deja de escuchar o falla la autenticación, se probará Wireless conforme al
orden de selección.

### 1.3. Wireless ADB y TLS

Wireless ADB utilizará el protocolo ADB sobre TLS conforme al protocolo
implementado por Android.

Antes de iniciar un nuevo pairing, la implementación intentará utilizar
la identidad RSA compartida y persistida. La ausencia, revocación o rechazo
de esa identidad será la condición para iniciar el flujo de pairing de la
sección 1.4.

La implementación deberá contemplar:

- Negociación de transporte mediante `A_STLS` cuando corresponda.
- Handshake TLS con la identidad de cliente previamente emparejada.
- Verificación explícita de la identidad del dispositivo conforme a un
  modelo de confianza documentado y auditado.
- Rechazo de identidades incompatibles o de handshakes no autenticados.
- Timeouts y límites de tamaño durante el handshake y el intercambio ADB.
- Clasificación explícita de errores de autenticación, pairing y conexión.

La implementación de referencia de Shizuku-Next presenta un
`trustManager.checkServerTrusted` vacío. Esto no constituye una validación
convencional de cadena PKI. Antes de adoptar un comportamiento equivalente
se auditarán el protocolo de pairing, la vinculación criptográfica de la
identidad del dispositivo y la autenticación efectiva del handshake.
No se afirmará que existe validación PKI convencional si no se implementa.

No se aceptarán indiscriminadamente certificados TLS ni se omitirá la
autenticación del protocolo ADB.

### 1.4. Pairing automático

El pairing automático forma parte de la primera versión.

El flujo previsto será:

1. Detectar que la identidad RSA compartida no existe, no es utilizable o
   es rechazada por el dispositivo para Wireless.
2. Descubrir `_adb-tls-pairing._tcp` mediante mDNS.
3. Esperar a que el usuario abra la pantalla de Android para emparejar un
   dispositivo mediante código.
4. Solicitar el código de seis dígitos mediante `PairingCodeProvider`.
   El proveedor utilizará la captura automática del `AccessibilityService`
   o la entrada manual como fallback.
5. Entregar el código obtenido al `AdbPairingClient`.
6. Completar el handshake TLS de pairing, enviar el código e intercambiar
   la información pública de la identidad RSA compartida requerida por
   el protocolo.
7. Persistir la identidad compartida después de confirmar el pairing.
8. Establecer la conexión Wireless ADB usando esa misma identidad.

El usuario debe habilitar previamente el servicio de accesibilidad desde los
ajustes de Android. La aplicación no intentará concederse ese permiso ni
modificar por sí misma los ajustes protegidos del sistema.

El servicio de accesibilidad detectará la pantalla de pairing mediante su
estructura y contenido, y extraerá únicamente el código necesario para la
operación. No registrará el contenido de otras pantallas ni almacenará el
código después de utilizarlo.

El pairing manual, mediante introducción del código por el usuario, queda
disponible como fallback si la captura automática no está habilitada o falla.
No será el mecanismo principal.

La aplicación no abrirá ni habilitará por sí misma la pantalla protegida de
Wireless Debugging. El usuario deberá iniciar ese paso del sistema.

### 1.5. Ubicación de los componentes de pairing

- `AdbPairingClient`: `ext/runtime/start/adb/`.
- `AdbKeyStore`: `ext/runtime/start/adb/`.
- `AccessibilityService`: `ext/app/`.
- La interfaz de captura y entrega del código pertenecerá a la aplicación.
- El cliente de pairing no dependerá directamente de clases Android UI ni
  del servicio de accesibilidad.

El runtime recibirá el código mediante el contrato `PairingCodeProvider`,
sin depender directamente del AccessibilityService ni de clases de interfaz.
El proveedor separará la obtención del código de su captura automática y de
la entrada manual. La espera tendrá un límite explícito y respetará la
cancelación de la operación.

### 1.6. Persistencia de la identidad criptográfica

ADB clásico y Wireless utilizarán una única identidad RSA persistida. La
misma clave privada se empleará para firmar los tokens de `A_AUTH` y para
la identidad de cliente TLS Wireless. El certificado X.509 de cliente y
la información pública intercambiada durante el pairing deberán estar
vinculados a esa misma clave.

`AdbKeyStore` administrará la persistencia de la identidad compartida.
La implementación de las operaciones criptográficas se mantendrá separada
de la responsabilidad de almacenar y recuperar el material persistido.

La clave privada se almacenará cifrada mediante AES-GCM (`AES/GCM/NoPadding`).
La clave AES deberá protegerse mediante Android Keystore cuando esté
disponible. Si no puede utilizarse, se permitirá un mecanismo alternativo
de software, documentando que ofrece una protección inferior y sin
presentarlo como equivalente a Android Keystore.

No se garantizará respaldo StrongBox: su disponibilidad y utilización
efectiva no se presupondrán.

Los certificados, claves públicas y metadatos no secretos podrán persistirse
para reconstruir la identidad y reconocer el dispositivo emparejado.
El material privado no se almacenará en texto plano en preferencias ni
archivos de la aplicación.

La identidad se considerará utilizable cuando el material privado pueda
recuperarse y las operaciones criptográficas requeridas funcionen. El
uso Wireless requerirá además que el pairing haya finalizado y que
el dispositivo siga aceptando esa identidad.

La pérdida, revocación o rechazo de la identidad deberá activar el flujo
de pairing, sin asumir que una conexión anterior seguirá autorizada
indefinidamente.

### 1.7. Persistencia de configuración de transporte

La configuración de transporte persistirá, separada de `AdbKeyStore`:

- `tcp_mode_enabled`: preferencia explícita que indica si se permite intentar
  TCP clásico.
- `last_tcp_port`: último puerto TCP que completó correctamente la conexión
  y autenticación ADB clásica; ausente cuando todavía no existe uno válido.

Estos valores no son credenciales y no se almacenarán junto con las claves
privadas. Tampoco pertenecen a `autostart_prefs`, que conserva exclusivamente
la política de autostart y la marca de parada manual definidas en ADR 0003.

En cada operación se comprobará nuevamente el listener y se autenticará la
sesión. Un puerto persistido no se considerará disponible por el mero hecho
de estar guardado. Si falla, se continuará con Wireless; no se activará TCP
ni se intentará crear un listener automáticamente.

El modo TCP deshabilitado excluye el intento TCP, aunque exista un puerto
recordado. La identidad RSA compartida se reutilizará para Wireless sin
repetir pairing mientras siga siendo válida.

## 2. Validación y seguridad del protocolo

La implementación deberá:

- Validar encabezados, magic, longitud y checksum de mensajes ADB.
- Rechazar longitudes negativas, excesivas o inconsistentes.
- Aplicar límites máximos a los datos recibidos.
- Validar comandos, estados y transiciones del protocolo.
- Aplicar timeouts de conexión, lectura, pairing y ejecución.
- Respetar la cancelación de la operación.
- Proteger las identidades criptográficas persistentes.
- No registrar tokens, códigos de pairing, claves privadas ni material
  sensible.
- Cerrar sockets, streams y recursos incluso ante errores o cancelación.
- Clasificar errores recuperables y permanentes mediante `OperationError`.

La implementación TLS deberá verificar la identidad del dispositivo
mediante el modelo de confianza documentado en la sección 1.3. No se
presupondrá una validación convencional de cadena PKI: el mecanismo
efectivo deberá auditarse y probarse antes de considerarlo seguro.

## 3. Comando de inicio y contrato del Starter

### 3.1. Comando ADB

El cliente abrirá el servicio `shell:` mediante `A_OPEN` y enviará el comando
de inicio mediante `A_WRTE`.

El comando utilizará el mecanismo interno del Starter adaptado a la nueva
identidad de la aplicación, equivalente a:

`<starter-path> --apk=<applicationInfo.sourceDir>`

La ruta temporal del script, si se necesita, deberá prepararse y validarse
antes de su ejecución. No se asumirá una ruta fija sin verificar que el
archivo existe y es ejecutable.

### 3.2. Starter propio

El Starter será responsable de preparar y lanzar el proceso servidor. No será
responsable de declarar que Shizuku está listo únicamente porque el proceso
hijo haya sido creado.

El ejecutable nativo de referencia se denomina `libshizuku.so`, pero es un
ejecutable y no una biblioteca que deba cargarse mediante
`System.loadLibrary`.

El Starter propio deberá reproducir el contrato de lanzamiento requerido:

- Ejecutar `/system/bin/app_process`.
- Proporcionar el APK mediante `CLASSPATH=<apk>`.
- Establecer `-Djava.class.path=<apk>`.
- Establecer `-Dshizuku.library.path=<dirname(apk)>/lib/<abi>`.
- Utilizar `/system/bin` como ubicación de ejecución de `app_process`.
- Utilizar `--nice-name=shizuku_server`.
- Proporcionar `--apk=<apk>` al mecanismo de lanzamiento.
- Iniciar la clase `rikka.shizuku.server.ShizukuService`.
- Verificar las condiciones y permisos del entorno antes de iniciar.

El Starter deberá distinguir entre el resultado del lanzamiento del proceso
y la disponibilidad efectiva del Binder.

### 3.3. Prevención de inicios concurrentes

Antes de ejecutar el Starter, la operación consultará `ShizukuClient.isBinderAlive()`.

Si el Binder ya está disponible, devolverá `ALREADY_RUNNING` sin iniciar otro
proceso.

La comprobación previa reduce los inicios duplicados, pero no sustituye la
confirmación posterior del Binder. La operación deberá gestionar los posibles
intentos concurrentes y verificar el estado real antes de informar éxito.

## 4. Identidad y compatibilidad del servidor

La aplicación independiente tendrá como identidad:

- Application ID: `dev.dspaula.ext`.

La implementación deberá adaptar explícitamente:

- `MANAGER_APPLICATION_ID`.
- `REQUEST_PERMISSION_ACTION`.
- La identidad del administrador utilizada por el servidor.
- La declaración y protección de permisos de firma.
- La identidad del paquete que recibe y distribuye el Binder.
- Las acciones y extras necesarios para entregar el Binder.

Se conservará la compatibilidad del contrato público de `ShizukuProvider`,
incluyendo `API_V23` y los nombres públicos utilizados por los consumidores.

Los nombres y acciones del protocolo público de Shizuku no se cambiarán
arbitrariamente. Cualquier adaptación de identidad deberá conservar la
compatibilidad de los consumidores existentes y documentar las diferencias
necesarias para la nueva aplicación.

La implementación deberá comprobar que la aplicación administradora
independiente está instalada y que la identidad y permisos esperados coinciden
antes de considerar válido el entorno del servidor.

## 5. Distribución del servidor: `:ext:server`

Se creará el módulo `:ext:server` como parte de la arquitectura independiente.

La primera implementación reutilizará las fuentes del módulo original
`:server` mediante configuración explícita de `sourceSets`, sin modificar
los archivos originales.

La configuración deberá:

- Incorporar las fuentes necesarias de `:server`.
- Excluir `ServerConstants.java`.
- Proporcionar una versión propia de `ServerConstants` adaptada a
  `dev.dspaula.ext`.
- Resolver explícitamente las dependencias requeridas por el servidor.
- Mantener intactos `server/`, `common/`, `api/` y los demás módulos
  originales.
- Evitar dependencias accidentales del Manager original.

La reutilización de fuentes no autoriza copiar ni modificar el módulo original.
Las diferencias necesarias para la identidad independiente se implementarán
dentro de `ext/`.

## 6. Aplicación: `:ext:app`

Se creará el módulo `:ext:app` con:

- `applicationId = "dev.dspaula.ext"`.
- `implementation project(':ext:server')`.
- `useLegacyPackaging = true`.
- Configuración explícita de las ABI soportadas.
- Declaración de permisos requeridos por la aplicación.
- Declaración del `AccessibilityService` propio para capturar el código de
  pairing.
- Metadatos y configuración de accesibilidad necesarios para que Android
  muestre al usuario la finalidad del servicio.

El servicio de accesibilidad estará ubicado en `ext/app/`, no en
`ext/features/autostart/` ni en `ext/runtime/`.

La aplicación explicará al usuario por qué necesita el permiso y qué dato
concreto captura. El permiso deberá concederse manualmente desde los ajustes
del sistema.

El servicio no se utilizará para conceder permisos protegidos, activar
Wireless Debugging ni realizar acciones fuera del flujo de pairing definido
en este ADR.

## 7. Dependencias nativas

La implementación Java/Kotlin no incorporará dependencias nativas por
anticipado.

La referencia utiliza libc++ estática y BoringSSL `crypto_static` para sus
componentes nativos.

Se aplicarán estas reglas:

- No introducir `libc++_shared.so` si los componentes propios utilizan libc++
  enlazada estáticamente.
- Incorporar libc++ estática únicamente si un componente nativo propio la
  necesita.
- Incorporar BoringSSL `crypto_static` únicamente si una implementación nativa
  propia requiere sus primitivas criptográficas.
- No añadir bibliotecas nativas solo para reproducir las dependencias de la
  implementación original.
- Verificar las dependencias y bibliotecas realmente incluidas en el APK.

El transporte TLS podrá utilizar las capacidades criptográficas disponibles
en Android cuando satisfagan los requisitos del protocolo ADB. La elección
entre implementación Java y nativa deberá justificarse por compatibilidad
verificada.

## 8. ABI y empaquetado

La aplicación deberá empaquetar los artefactos que realmente necesite el
Starter y el servidor.

Se verificarán en el APK generado:

- La presencia del ejecutable del Starter en la ubicación esperada.
- La presencia de las bibliotecas nativas requeridas por cada ABI.
- La ruta de bibliotecas que recibirá `app_process`.
- La correspondencia entre ABI del proceso y ABI de las bibliotecas.
- La disponibilidad del APK del servidor como classpath.
- La ausencia de dependencias compartidas no previstas.

Las ABI de referencia son:

- `armeabi-v7a` (mapeada a `arm` por el Starter original).
- `arm64-v8a` (mapeada a `arm64`).
- `x86` (mapeada a `x86`).
- `x86_64` (mapeada a `x86_64`).

Esta lista no implica que todas estén construidas o empaquetadas actualmente.
La compatibilidad efectiva se determinará mediante compilación e inspección
de los artefactos generados.

La lista final de ABI soportadas se documentará a partir del APK real, no
únicamente de la configuración Gradle.

## 9. Orquestación de la operación de inicio

`ShizukuStartOperation` será responsable de coordinar el inicio completo:

1. Consultar si el Binder ya está disponible.
2. Leer la configuración de transporte, incluido el modo TCP y el último
   puerto autenticado.
3. Si TCP está habilitado, comprobar el listener del último puerto recordado
   y completar la autenticación. Persistir el puerto solo tras autenticación
   satisfactoria.
4. Si TCP no está disponible, descubrir `_adb-tls-connect._tcp` y conservar
   el host y puerto del endpoint.
5. Reutilizar la identidad RSA compartida y persistida; si falta o es
   rechazada, descubrir `_adb-tls-pairing._tcp` y ejecutar el pairing.
6. Si el pairing es necesario, obtener el código mediante
   `PairingCodeProvider`, que utilizará captura automática de la aplicación
   o entrada manual como fallback.
7. Si el pairing es necesario, completarlo y persistir la identidad
   compartida.
8. Establecer la conexión ADB Wireless.
9. Ejecutar el comando de inicio mediante `shell:`.
10. Registrar el listener de estado del Binder.
11. Consultar nuevamente el estado después del registro para evitar perder una
    notificación ocurrida durante la suscripción.
12. Esperar con un límite de tiempo definido.
13. Respetar la cancelación.
14. Retirar el listener y liberar los recursos al finalizar.

La operación no cerrará el `ShizukuClient` compartido por la aplicación.

La disponibilidad del Binder, y no la creación del proceso, determina el
éxito de la operación.

### 9.1. Clasificación del resultado

La clasificación final se realizará mediante `StartResult`:

- `STARTED`: el Binder quedó disponible durante esta operación.
- `ALREADY_RUNNING`: el Binder ya estaba disponible.
- `RETRYABLE_FAILURE`: fallo recuperable.
- `PERMANENT_FAILURE`: fallo que requiere corregir configuración o entorno.
- `CANCELLED`: operación terminada por cancelación solicitada.

La clasificación de los casos de pairing seguirá estas reglas:

- Si el proveedor no está disponible temporalmente o no entrega el código
  dentro del límite de espera, devolver `RETRYABLE_FAILURE` con un
  `OperationError` cuyo código identifique la condición, por ejemplo
  `PAIRING_CODE_UNAVAILABLE`.
- La necesidad de pairing, por sí sola, no constituye
  `PERMANENT_FAILURE`.
- Si el usuario cancela explícitamente la operación mediante la señal de
  cancelación, devolver `CANCELLED`, sin convertirlo en un error operativo.
- Los fallos permanentes de protocolo o configuración se clasificarán como
  `PERMANENT_FAILURE` según el error concreto.

La ausencia del permiso de accesibilidad deberá tratarse según la
disponibilidad del proveedor y la posibilidad de utilizar la entrada manual.
No se informará éxito si el transporte o la autenticación no se completaron.

## 10. Verificación y pruebas

La aceptación funcional requerirá pruebas separadas para:

- Construcción y validación de mensajes ADB.
- Negociación y autenticación TCP clásica.
- Firma RSA de tokens `A_AUTH`.
- Negociación TLS Wireless.
- Verificación de la identidad del dispositivo conforme al modelo de
  confianza documentado y auditado en la sección 1.3, sin presuponer
  validación convencional de cadena PKI.
- Pairing automático con captura del código mediante accesibilidad.
- Fallback de pairing manual.
- Persistencia y recuperación de identidades.
- Rechazo y renovación de credenciales inválidas.
- Descubrimiento mDNS y selección del transporte.
- Reutilización del último puerto TCP autenticado después de reiniciar.
- Fallback a Wireless cuando el modo TCP está deshabilitado, el listener
  recordado no existe o falla la autenticación.
- Reutilización de la identidad RSA compartida y válida sin repetir pairing.
- Pairing automático cuando la identidad RSA compartida no es utilizable.
- Fallback manual cuando la captura automática del código falla.
- Ejecución del comando `shell:`.
- Lanzamiento del servidor mediante `app_process`.
- Prevención de inicios concurrentes.
- Confirmación del Binder y cancelación.
- Identidad del administrador y compatibilidad de `ShizukuProvider`.
- Empaquetado y ABI del APK final.

La compilación satisfactoria no se considerará validación funcional. La
aceptación del lanzamiento requerirá pruebas reales en Android y confirmación
de que aplicaciones consumidoras pueden conectarse al Binder.

## 11. Relación con ADR 0004

ADR 0004 ya incluye en la primera versión el cliente ADB propio,
`AdbPairingClient`, el pairing Wireless automático, `AccessibilityService`
en `ext/app/` y la obtención del código mediante `PairingCodeProvider`.
También establece los contratos de la operación de inicio, la confirmación
del Binder, la cancelación, los timeouts y la clasificación de resultados.

Este ADR complementa esas decisiones y concreta los aspectos que ADR 0004
delegó expresamente a este documento:

- El flujo de pairing Wireless, la captura automática del código y la
  entrada manual como alternativa.
- El uso de una identidad RSA compartida entre ADB clásico y Wireless,
  así como su persistencia y protección.
- Los transportes TCP clásico y Wireless TLS, los servicios mDNS y la
  selección del transporte.
- El comando de inicio, el Starter propio y la distribución y ejecución
  independiente del servidor mediante `:ext:server`.
- La aplicación independiente `:ext:app`, la identidad de paquete, la
  compatibilidad pública, la ABI y el empaquetado.

ADR 0005 no sustituye los contratos de ADR 0004. Se mantienen sus decisiones
sobre `StartResult`, `OperationError`, `ShizukuStartOperation`, confirmación
del Binder, cancelación, timeouts y clasificación de errores. Este documento
detalla la implementación ADB y la distribución del servidor dentro del
alcance que ADR 0004 le asignó.

El pairing automático no implica abrir automáticamente Wireless Debugging
ni conceder permisos de accesibilidad. El usuario debe habilitar el servicio
y abrir la pantalla de pairing del sistema.

Las decisiones de autostart y política de reintentos permanecen definidas
por ADR 0003. Este ADR define el mecanismo ADB y el lanzamiento que utilizará
la operación de inicio.

## Consecuencias

- El cliente ADB será una implementación propia bajo `ext/runtime/start/adb/`.
- `AdbMessage`, `AdbProtocol`, `AdbKey`, `AdbKeyStore` y `AdbPairingClient`
  forman parte del alcance de la primera versión.
- TCP clásico y Wireless TLS serán transportes soportados.
- Se recordarán el modo TCP y el último puerto que completó autenticación ADB.
- Un puerto recordado siempre se volverá a comprobar; nunca activará un listener.
- La identidad RSA compartida válida se reutilizará para evitar pairing
  innecesario después de reiniciar.
- El pairing Wireless será automático mediante `AccessibilityService`,
  con pairing manual como fallback.
- ADB clásico y Wireless TLS utilizarán la misma identidad RSA persistida;
  el certificado TLS de cliente estará vinculado a esa clave.
- El Starter será una implementación propia bajo `ext/runtime/start/`.
- El servicio de accesibilidad pertenecerá exclusivamente a `ext/app/`.
- El servidor se distribuirá mediante `:ext:server`, sin modificar los módulos
  originales.
- La aplicación independiente se distribuirá mediante `:ext:app`.
- El empaquetado y las ABI se validarán sobre artefactos reales.
- La disponibilidad del Binder, y no la creación del proceso, determina el
  éxito de la operación de inicio.

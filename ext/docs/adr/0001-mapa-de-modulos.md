# ADR 0001: Mapa de módulos y arquitectura de extensiones

- Estado: Aceptado
- Fecha: 2026-12-20
- Ámbito: `ext/`

> **Actualización (2026-12-27):** El mapa real implementado incluye `:ext:devhide` y `:ext:updater`, y compone `:ext:app` dentro de `:manager`. Véase [ADR 0007](0007-integracion-manager-devhide-updater-stealth.md).

## 1. Contexto

El proyecto mantiene una copia experimental de Shizuku sobre la que se
desarrolla una arquitectura independiente de extensiones.

La arquitectura original de RikkaApps/Shizuku debe conservarse separada
de las nuevas funcionalidades. Las extensiones no deben exigir cambios
arquitectónicos en los módulos upstream ni convertirlos en dependientes
de `ext/`.

El repositorio thedjchi/Shizuku se utiliza exclusivamente como fuente
de consulta. Sus decisiones arquitectónicas no constituyen la base del
diseño de este proyecto.

## 2. Decisión

Se establece `ext/` como espacio exclusivo de la arquitectura propia,
con separación de responsabilidades en los siguientes componentes:

### 2.1. core

Contiene contratos y modelos fundamentales independientes de Android.

Responsabilidades:

- Contratos de las extensiones.
- Descriptores e identidad de las funcionalidades.
- Estados observables de las funcionalidades.
- Resultados y errores de operaciones.

No debe incorporar dependencias Android ni responsabilidades de
integración con Shizuku.

### 2.2. runtime

Contiene la integración con Android y Shizuku.

Responsabilidades:

- Comunicación con Shizuku y su Binder.
- Observación del estado de disponibilidad y permisos.
- Registro de instancias de funcionalidades.
- Coordinación de las operaciones de runtime cuando existan
  requisitos concretos que la justifiquen.

El runtime puede depender de `core` y de la API upstream de Shizuku.

### 2.3. features

Contiene funcionalidades independientes.

Cada funcionalidad puede depender de `core` y/o `runtime`, según sus
necesidades, pero no debe depender directamente de otra funcionalidad.

Las funcionalidades previstas son:

- autostart
- watchdog
- network
- automation
- compatibility
- updater

Su implementación será progresiva y basada en requisitos verificables.

### 2.4. app

Contendrá la aplicación propia de distribución, con identidad:

`dev.dspaula.ext`

Será responsable de la composición de los módulos y de la interacción
con el usuario.

### 2.5. testing

Contendrá infraestructura y utilidades de pruebas compartidas cuando
existan necesidades comunes entre módulos.

### 2.6. docs

Contendrá decisiones arquitectónicas (ADR), documentación técnica y
documentación funcional de las extensiones.

## 3. Límites arquitectónicos

Se establecen las siguientes reglas:

1. Los módulos upstream se mantienen independientes de `ext/`.
2. Ningún módulo upstream debe depender de las extensiones.
3. `core` no incorpora dependencias Android por convención.
4. `runtime` concentra la integración con Shizuku y Android.
5. Las funcionalidades permanecen independientes entre sí.
6. No se crean contratos, interfaces, estados o abstracciones sin un
   consumidor o requisito concreto.
7. La compilación no sustituye la validación funcional.
8. La reutilización de código externo se evalúa individualmente y
   requiere revisar la licencia y atribución del código efectivamente
   incorporado.

## 4. Configuración de construcción

La arquitectura propia utiliza la configuración raíz del proyecto:

- Android Gradle Plugin: 8.13.2.
- Kotlin: 2.1.21.
- compileSdk: 36.
- targetSdk: 36.
- minSdk: 24.
- Java: 21.
- NDK: 29.0.13113456, únicamente cuando sea necesario.

No se duplicará en los módulos de `ext/` la configuración Android
proporcionada por el proyecto raíz.

Se mantienen dos catálogos independientes:

- `libs`: catálogo upstream declarado mediante DSL en `settings.gradle`.
- `extLibs`: catálogo propio definido en `ext/libs.versions.toml`.

La separación de catálogos no implica aislamiento del grafo de
dependencias. Los conflictos se resolverán localmente en los módulos
de `ext/` afectados, sin modificar los módulos upstream.

`ext/ext-common.gradle` proporciona convenciones y funciones auxiliares
compartidas. No debe convertirse en un mecanismo para imponer plugins,
configuraciones Android o versiones globales.

## 5. Estado de implementación

En la fecha de este ADR:

- `ext/core`: implementado con contratos de funcionalidades, descriptores,
  estados y resultados de operaciones.
- `ext/runtime`: implementado con cliente Shizuku, abstracción inyectable
  de API y registro de funcionalidades.
- `ext/features`: pendiente.
- `ext/app`: pendiente.
- `ext/testing`: pendiente.
- Documentación específica de funcionalidades: pendiente.

El registro de funcionalidades administra instancias e identidad.
No activa, desactiva ni inicia funcionalidades.

## 6. Decisiones expresamente pospuestas

No se crearán abstracciones anticipadas para responsabilidades que
todavía no tienen requisitos operativos concretos.

En particular:

- `core/lifecycle` no se crea por ahora.
- No se introduce `LifecycleState` duplicando `FeatureState`.
- No se amplía `ExtFeature` con operaciones de inicio o detención
  sin un consumidor real.
- No se implementa un coordinador de ciclo de vida hasta definir
  sus responsabilidades a partir de casos de uso concretos.
- No se implementa `ShizukuErrorMapper` hasta que exista un consumidor
  que justifique esa capa.
- No se crean módulos de funcionalidades vacíos.

Estas decisiones podrán revisarse mediante un ADR posterior cuando
aparezcan requisitos verificables.

## 7. Consecuencias

La arquitectura puede crecer progresivamente sin imponer contratos
prematuros ni acoplar funcionalidades independientes.

El coste de esta decisión es que algunas responsabilidades de
coordinación y composición permanecen pendientes. Ese coste es
intencional: se prefiere definirlas a partir de necesidades reales
antes que introducir abstracciones especulativas.

## 8. Revisión

Cualquier modificación de los límites entre `core`, `runtime`,
`features` y `app`, o de las reglas de dependencia aquí establecidas,
debe justificarse mediante una decisión arquitectónica documentada.

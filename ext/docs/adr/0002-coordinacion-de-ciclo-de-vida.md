# ADR 0002: Coordinación del ciclo de vida de las funcionalidades

- Estado: Aceptado
- Fecha: 2026-12-20
- Ámbito: `ext/core` y `ext/runtime`

## 1. Contexto

La arquitectura propia dispone de dos componentes que cumplen
responsabilidades diferentes:

- `ShizukuClient` observa la disponibilidad de Shizuku, el estado
  del Binder y los permisos de la aplicación.
- `FeatureRegistry` administra el registro y la consulta de instancias
  de funcionalidades mediante su identificador.

Ambos componentes constituyen la base del runtime, pero todavía no
existe un consumidor funcional que permita definir correctamente
todas las operaciones y transiciones del ciclo de vida.

Introducir ahora un coordinador completo supondría anticipar contratos,
políticas de recuperación y responsabilidades que aún no han sido
validadas mediante casos de uso.

## 2. Decisión

Se pospone la implementación de un coordinador general del ciclo de vida.

La arquitectura mantendrá separadas las responsabilidades de observación
de Shizuku, registro de funcionalidades y futura coordinación de
operaciones.

No se incorporarán operaciones de activación, desactivación, inicio
o detención a los contratos existentes hasta que un caso de uso real
justifique su diseño.

## 3. Responsabilidades actuales

### 3.1. ShizukuClient

Es responsable de:

- Iniciar y cerrar su observación de Shizuku.
- Consultar la disponibilidad del Binder.
- Consultar los permisos necesarios para la aplicación.
- Informar de los cambios de estado observados.
- Exponer las operaciones de API de Shizuku definidas en su contrato.

No es responsable de:

- Registrar funcionalidades.
- Decidir qué funcionalidades deben estar activas.
- Iniciar o detener funcionalidades.
- Definir políticas de recuperación de cada funcionalidad.
- Persistir preferencias de activación.

La recuperación de la conexión con Shizuku no implica, por sí misma,
la reactivación automática de funcionalidades.

### 3.2. FeatureRegistry

Es responsable de:

- Registrar instancias de funcionalidades.
- Garantizar la unicidad de sus identificadores.
- Consultar funcionalidades registradas.
- Retirar funcionalidades del registro.
- Proporcionar una instantánea inmutable de las instancias registradas.

El registro no inicia, activa, detiene ni desactiva funcionalidades.

La operación de registro no debe confundirse con la activación.
Tampoco se presupone que retirar una instancia del registro detenga
una operación que pudiera estar ejecutándose.

### 3.3. ExtFeature y FeatureState

`ExtFeature` proporciona actualmente el descriptor y el estado
de una funcionalidad.

`FeatureState` define los estados disponibles:

- `DISABLED`
- `ENABLED`
- `STARTING`
- `RUNNING`
- `STOPPING`
- `ERROR`

La existencia de estos valores no establece por sí sola una máquina
de estados ni autoriza transiciones automáticas.

Todavía no están definidos los responsables de modificar el estado,
las condiciones válidas de transición ni el comportamiento ante
fallos concurrentes.

No se añadirá lógica de transición hasta que exista una operación
concreta que requiera esas garantías.

## 4. Separación de estados

Se mantiene la distinción entre:

- Estado de Shizuku: disponibilidad del Binder y situación de permisos,
  representados por `ShizukuState`.
- Estado de una funcionalidad: situación propia de esa instancia,
  representada por `FeatureState`.

La disponibilidad de Shizuku no determina automáticamente el estado
de todas las funcionalidades.

Una funcionalidad puede necesitar Shizuku, pero esa dependencia debe
ser declarada y gestionada cuando se implemente el consumidor concreto.

No se introducirá un segundo modelo de estados que duplique
responsabilidades ya representadas por `FeatureState` o `ShizukuState`.

## 5. Decisiones aplazadas

Las siguientes cuestiones permanecen abiertas y no deben resolverse
mediante supuestos en la implementación actual:

1. **Activación y desactivación:** definir las operaciones y sus
   contratos cuando exista la primera funcionalidad que las necesite.
2. **Coordinación:** determinar si se requiere un coordinador central
   y delimitar sus responsabilidades a partir de casos reales.
3. **Persistencia:** decidir cómo almacenar las preferencias de
   activación y cómo restaurarlas al iniciar la aplicación.
4. **Dependencias:** definir cómo declarar y verificar los requisitos
   de Shizuku de cada funcionalidad.
5. **Muerte del Binder:** establecer qué operaciones deben interrumpirse,
   conservarse o reintentarse.
6. **Recuperación:** definir si una funcionalidad debe reanudarse,
   reiniciarse o permanecer desactivada después de recuperar Shizuku.
7. **Errores:** establecer cómo se representan y notifican los fallos
   de inicio, ejecución y detención.
8. **Concurrencia:** definir cómo se coordinan solicitudes simultáneas
   y cómo se evitan transiciones contradictorias.
9. **Registro dinámico:** establecer las reglas para retirar una
   funcionalidad mientras tiene operaciones pendientes o activas.
10. **Cierre:** determinar el orden y las garantías de detención
    cuando la aplicación o el runtime se cierren.

Cada decisión deberá justificarse mediante requisitos verificables
y pruebas que cubran sus condiciones normales y de fallo.

## 6. Criterios para introducir un coordinador

Se podrá diseñar un coordinador cuando exista al menos una funcionalidad
que requiera operaciones de ciclo de vida y se conozcan sus condiciones
de ejecución.

El diseño deberá:

- Mantener `core` independiente de Android.
- Evitar que las funcionalidades dependan directamente unas de otras.
- Mantener la integración con Shizuku dentro de `runtime`.
- Distinguir el estado de conexión del estado de cada funcionalidad.
- Definir explícitamente las transiciones permitidas.
- Considerar errores, concurrencia, cierre y recuperación.
- Evitar iniciar funcionalidades como efecto secundario del registro.
- Permitir pruebas unitarias de las reglas de coordinación.

La implementación deberá acompañarse de pruebas que demuestren
el comportamiento esperado, no solamente la compilación del proyecto.

## 7. Consecuencias

Esta decisión mantiene reducido el acoplamiento del runtime y evita
introducir una máquina de estados prematura.

Como consecuencia, la arquitectura todavía no ofrece activación,
desactivación ni recuperación automática de funcionalidades.
Estas capacidades quedan pendientes hasta que sus requisitos
y garantías puedan definirse y validarse.

La ausencia temporal de un coordinador es una decisión deliberada,
no una funcionalidad implícita de `ShizukuClient` o `FeatureRegistry`.

## 8. Revisión

Este ADR deberá revisarse cuando se implemente la primera funcionalidad
que necesite operaciones de ciclo de vida, o cuando aparezcan requisitos
de persistencia, recuperación o coordinación que justifiquen modificar
las responsabilidades actuales.

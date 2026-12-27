# ADR 0007: Composición en `:manager`, DevHide, Updater y Stealth Mode

- Estado: Aceptado
- Fecha: 2026-12-27
- Ámbito: `ext/`, `manager/`
- Complementa / actualiza el estado de: ADR 0001, ADR 0003, ADR 0004 y ADR 0005

## 1. Contexto

Los ADR 0001–0005 plantearon inicialmente la posibilidad de distribuir una
aplicación separada (`:ext:app` con `:ext:server` e identidad `dev.dspaula.ext`).
Durante la implementación en la rama `ext-experimental` se priorizó la
compatibilidad directa con el ecosistema existente de clientes Shizuku y la
incorporación de nuevas capacidades orientadas al usuario final.

## 2. Decisiones adoptadas

### 2.1. Composición de `ext/` dentro de `:manager`

- `:ext:app` funciona como biblioteca Android (`ExtAppComposition`) consumida por
  `:manager`, manteniendo el `applicationId` `"moe.shizuku.privileged.api"`.
- No se creó `:ext:server`; `:manager` conserva `:server`, `:starter` y los
  proveedores públicos compatibles con aplicaciones cliente ya compiladas.
- Los módulos `ext/core`, `ext/runtime` y `ext/features/*` conservan sus límites
  y pruebas unitarias independientes.

### 2.2. Capacidades añadidas respecto al mapa inicial del ADR 0001

1. **`ext/features/devhide` (`:ext:devhide`) + UI/Servicio en `:manager`:**
   - Control explícito de `DEVELOPMENT_SETTINGS_ENABLED` y `ADB_ENABLED` con
     snapshot previo en `SharedPreferences` y reconciliación de estado.
   - `DevhideAccessibilityService` opcional con filtrado de IMEs y overlays
     transitorios del sistema/OEM y debounce de salida para flujos bancarios.
2. **`ext/features/updater` (`:ext:updater`) + UI en `:manager`:**
   - Consulta bajo demanda a GitHub Releases, comparación semver/revisión y
     descarga HTTPS verificando SHA-256 (si está disponible), `packageName` y
     certificado de firma contra la aplicación instalada.
3. **Stealth Mode en `:manager` (`StealthLauncherController`):**
   - Cambio de ícono/etiqueta u ocultamiento del launcher mediante
     `<activity-alias>` sin alterar `applicationId`.
4. **Usabilidad de batería y ADB Wireless en `:manager`:**
   - Solicitud directa de `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
   - Flujo directo de *Vincular* y *Desvincular/Olvidar* independiente del
     estado Start/Stop de Shizuku.

## 3. Consecuencias

- Se mantiene el 100% de compatibilidad con apps cliente de Shizuku existentes.
- Los estados históricos de los ADR 0001–0005 deben interpretarse junto con
  este ADR y `docs/FEATURES_AND_STATUS.md`.

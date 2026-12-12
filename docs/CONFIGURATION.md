# Configuración

| Archivo | Contenido |
|---|---|
| `config.yml` | BD, instancias, sesión, grupos, protecciones globales, dificultades, modificadores, progresión, misiones, logros, temporadas, backups, GUI |
| `parties.yml` | permisos de grupo, formato del chat, emparejamiento |
| `keys.yml` | 7 rarezas, llaves (DUNGEON/LOOT), tienda, diaria, crafteo |
| `rewards.yml` | tablas de recompensas (CHANCE/WEIGHTED), `allow-commands` |
| `bosses.yml` | jefes: motor, fases, enfurecimiento, habilidades, recompensas |
| `economy.yml` · `integrations.yml` · `messages.yml` · `permissions.yml` | economía, integraciones, idioma, nodos de permiso |
| `dungeons/*.yml` | una mazmorra por archivo (sobrescribe protecciones y dificultades globales) |
| `languages/*.yml` | textos (MiniMessage) |

## Reglas generales
- Las claves de `protections.*` indican si la acción está **permitida** (`false` = bloqueada).
- Cada mazmorra puede sobrescribir `protections.*` y `difficulties.*`.
- `/dungeon reload`: si un YAML es inválido se conserva la copia anterior y se avisa; las sesiones activas conservan su perfil de protección,
  sus dificultades y su definición de sala (son instantáneas inmutables).
- Migración: si `config-version` de tu archivo es menor que el del JAR, se crea una copia `.bak-vN` y se añaden las claves nuevas sin tocar las tuyas.

## Formato de una mazmorra (`dungeons/<id>.yml`)
```yaml
display-name: "<aqua>Mi mazmorra"      type: NORMAL | INFINITE | WAVE | SURVIVAL | TIMED | BOSS
players: {min: 1, max: 4}               requirements: {key: warden_key, key-mode: EACH, level: 0, cost: 0}
death: {mode: LIVES, lives: 3, respawn-at-checkpoint: true, revive-on-room-clear: true, revive: {enabled: true, item: GOLDEN_APPLE}}
rewards: {completion: tabla, group: tabla, no-death: tabla, wave: tabla, chest-default: tabla}
sequence: {mode: FIXED, fixed: [a, b, boss]}                      # FIXED
sequence: {mode: RANDOM|PROCEDURAL, entrance: a, pool: [b, c], count: 3, final: boss, size-variance: 4}
rooms:
  a:
    type: ENTRANCE|COMBAT|TREASURE|SECRET|PUZZLE|BOSS|CHECKPOINT
    size: [x, y, z]                      # interior; suelo y=0, de pie y=1
    materials: {floor, wall, ceiling, door, light}
    objective: NONE|KILL_ALL|WAVES|ENDLESS|SURVIVE|TRIGGERS|BOSS
    mobs / waves / triggers / chests / decor / spawn / checkpoint / boss / boss-pos / secret
```
Ejemplos completos: las dos plantillas incluidas.

## Tipos de mazmorra
- **INFINITE**: usa una sala con `objective: ENDLESS`; las oleadas escalan; al caer el grupo cuenta como completada con récord de oleadas.
- **SURVIVAL**: `objective: SURVIVE` (tiempo + apariciones periódicas).  **TIMED**: `time-limit-seconds` (barra de tiempo, fallo al agotarse).
- **WAVE**: `objective: WAVES` con `extra-waves` de la dificultad.

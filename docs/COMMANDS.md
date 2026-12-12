# Comandos (`/dungeon`, alias `/dm`, `/dungeons`; `/pc` = chat de grupo)

| Comando | Descripción | Permiso |
|---|---|---|
| `/dungeon` | Abre el navegador de mazmorras | `dungeonmaster.use` |
| `/dungeon list` · `info <id>` | Listar / información | `use` |
| `/dungeon join <id> [dificultad]` | Seleccionar e iniciar (crea grupo si hace falta) | `join` |
| `/dungeon start` · `leave` · `ready` | Iniciar con el grupo / salir / ready check | `join` |
| `/dungeon party create\|invite\|accept\|decline\|leave\|kick\|transfer\|disband\|info\|chat\|ready\|notready\|select\|modifier\|list\|menu` | Grupo | `party` |
| `/dungeon finder [list\|join <líder>]` | Party Finder | `finder` |
| `/dungeon queue join <id> [dif]\|leave` | Emparejamiento | `queue` |
| `/dungeon revive <jugador>` | Revivir (consume el objeto configurado) | — |
| `/dungeon stats [jugador]` · `top [id\|all] [completions\|time\|party]` | Estadísticas y rankings | `stats` |
| `/dungeon quests` · `achievements` | Misiones y logros | `use` |
| `/dungeon keys list\|shop\|buy <llave> [n]\|daily` | Llaves | `keys`, `keys.shop`, `keys.daily` |
| `/dungeon keys give <jugador> <llave> [n]` · `lootchest set <tabla> <llave>\|remove` | Admin de llaves | `admin.keys` |
| `/dungeon editor …` | Editor (ver `/dungeon editor`) | `editor` |
| `/dungeon reload` | Recargar configuración | `admin.reload` |
| `/dungeon admin gui\|instances\|stop <id>\|tp <id>\|backup create\|list\|restore <f>\|rewards <jugador>\|rewards reissue <tx>\|integrations\|season [rollover]\|debug` | Administración | `admin`, `admin.*` |

## Editor
`create <id>` · `duplicate <origen> <destino>` · `enable|disable <id>` · `reset <plantilla>` · `preview <id>` (instancia de edición en creativo, sin enemigos) ·
`refresh` · `leave` · `pos1` · `pos2` · en la vista previa, dentro de una sala: `spawn <entidad> [n]` · `boss <id>` · `checkpoint` · `chest <tabla>` ·
`trigger` · `secret <sala>` · `decor <material>` (entre pos1/pos2) · estructura: `room <mazmorra> <sala> <x> <y> <z> [tipo]` · `order <mazmorra> a,b,c` ·
`set <mazmorra> <ruta> <valor>`. Cada cambio se valida con el cargador real y se revierte si es inválido.

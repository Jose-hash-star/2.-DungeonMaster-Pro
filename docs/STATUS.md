# Estado de la entrega (v1.0.0)

## Qué se ha verificado y qué no
| Comprobación | Resultado |
|---|---|
| Compilación contra Paper API | **NO realizada** (sin red ni Gradle/Maven en el entorno de generación) |
| Análisis sintáctico con `javac` (módulo jdk.compiler) | Sin errores de sintaxis; únicamente símbolos de Bukkit/Adventure sin resolver (esperado sin la API) |
| Lógica pura (`RoomLayout`, `XpCurve`, `AmountRange`) | Ejecutada con un arnés independiente: correcta |
| YAML de configuración, idiomas y plantillas | Parseados correctamente; claves de idioma ES/EN cruzadas con el código |
| Pruebas en servidor Paper | **NO realizadas** |

Hasta compilar y probar, nada de lo siguiente debe darse por "funcionando".

## Funcionalidad implementada (código escrito)
- Núcleo modular, configuración YAML con validación, migración por versión, recarga segura, idiomas ES/EN personalizables.
- Base de datos SQLite (MySQL/MariaDB opcional) en hilo dedicado, migraciones versionadas.
- Mazmorras: NORMAL, INFINITE (oleadas infinitas), WAVE, SURVIVAL, TIMED, BOSS; salas de combate, oleadas, supervivencia, puzzle de placas,
  tesoro, secretas, checkpoints, jefes; secuencia FIXED/RANDOM/PROCEDURAL; dificultades y modificadores.
- Instancias aisladas en un mundo vacío compartido, construcción repartida en ticks, limpieza segura, recuperación del jugador tras caídas.
- Grupos (invitaciones con caducidad, permisos, chat, líder, ready check), Party Finder, emparejamiento.
- Protección de jugador/combate con los eventos de Paper (comandos allow/deny, teleports, modos de juego, portales, bloques, perlas, elytra, vuelo, fuego amigo,
  mascotas, pociones, nubes, empujes).
- Jefes: vanilla + MythicMobs (reflexión), ModelEngine (reflexión), fases por vida, enfurecimiento, 5 tipos de habilidad, barra de vida, recompensas.
- Recompensas con transacciones persistentes (at-most-once), tablas por probabilidad o peso, ItemsAdder validado con fallback.
- Llaves de mazmorra y de botín, 7 rarezas, tienda, diaria, crafteo, caducidad, límite de usos, cofres de botín.
- Muerte/revivir (RESPAWN, SPECTATOR, LIVES, checkpoints, party wipe, objeto de revivir).
- XP/niveles, misiones diarias/semanales/especiales/de temporada, logros (incl. ocultos), estadísticas, rankings (jugadores y grupos), temporadas con histórico.
- Economía opcional (Vault, PlayerPoints), GUI (navegador, dificultad, grupo, tienda de llaves, estadísticas, administración), editor en el juego con validación y rollback,
  backups manuales/automáticos con restauración, API pública versionada + eventos.

## NO implementado en v1.0.0 (a propósito, sin simularlo)
- **Salas basadas en schematics / WorldEdit.** Las salas se definen en YAML y se construyen con bloques por código.
- **PlaceholderAPI, WorldGuard, Citizens, ProtocolLib, LuckPerms (adaptadores):** solo se detectan y se registran en `/dungeon admin integrations`.
  Los permisos funcionan por la API estándar de Bukkit (compatible con LuckPerms).
- **Economía interna propia** (decisión: no se puede mantener de forma segura aquí). Usa Vault o PlayerPoints.
- **Folia:** no compatible; el plugin se desactiva si lo detecta.
- **Reanudar una instancia a mitad tras reiniciar el servidor:** las instancias no sobreviven a un reinicio; los jugadores y su estado se restauran al reconectar.
- **Editores GUI de recompensas, jefes y configuración:** se editan en YAML (con `/dungeon reload`); la GUI cubre navegador, grupo, llaves, estadísticas y administración.
- **Pagos con dinero real:** no existen (por diseño).
- **Registro de eventos de mazmorra por plugins externos** (solo escuchar nuestros eventos, registrar tipos de recompensa e integraciones).
- MySQL/MariaDB: código escrito pero sin probar; requiere que el driver JDBC esté disponible en el servidor. Usa una única conexión.

## Riesgos conocidos a revisar al compilar/probar
1. Versión de `paper-api` en `build.gradle.kts` (por defecto 1.21.4); si compilas contra 26.x ajusta la dependencia y revisa cambios de API.
2. Reflexión de MythicMobs (`BukkitAPIHelper#spawnMythicMob`), ItemsAdder (`CustomStack`), ModelEngine R4: firmas no verificadas.
3. `Material`/nombres de reglas de juego/atributos cambian entre versiones: hay capa `Compat` con alternativas, pero conviene probarlo.
4. Teleport/gamemode internos usan marcas temporales; revisar compatibilidad con plugins de teleport que cancelen eventos.

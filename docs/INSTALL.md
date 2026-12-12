# Instalación

## Requisitos
- Java 21+ (Paper 26.x puede requerir una versión superior de Java: usa la que pida tu servidor).
- Paper 1.21.x o 26.x (Purpur donde sea compatible). **Folia no es compatible.**
- Opcionales: MythicMobs 5.x, ModelEngine R4, ItemsAdder, Vault, PlayerPoints.

## Compilar
```bash
gradle wrapper          # genera gradlew (una sola vez, requiere Gradle instalado)
./gradlew build         # compila, ejecuta tests y crea build/libs/DungeonMasterPro-1.0.0.jar
```
Para otra versión de Paper edita en `build.gradle.kts` la línea `compileOnly("io.papermc.paper:paper-api:…")`.

## Primer arranque
1. Copia el JAR a `plugins/` y arranca. Se crean los YAML, `dungeons/warden_abyss.yml` y `dungeons/dragon_dominion.yml`, e `languages/es.yml|en.yml`.
2. Mensajes en `messages.yml` → `language: es|en`.
3. Da llaves: `/dungeon keys give <jugador> warden_key` · `/dungeon keys give <jugador> dragon_key`.
4. Entra: `/dungeon join warden_abyss normal`.

## ItemsAdder / MythicMobs / ModelEngine (opcional)
- Rellena `itemsadder:` en `keys.yml` y los `type: ITEMSADDER` en `rewards.yml` (ver `docs/examples/itemsadder_example.yml`).
- Para jefes: define el mob en MythicMobs y escribe su id en `bosses.yml` (`mythic:`); ver `docs/examples/mythicmobs_example.yml`.
  Los modelos 3D de MythicMobs los gestiona MythicMobs/ModelEngine; el campo `model:` aplica un modelo a entidades vanilla.
- Si algo falta, el plugin usa el fallback vanilla y lo registra en consola.

## Copias de seguridad
`/dungeon admin backup create|list|restore <archivo>`. Automáticas cada 12 h (configurable). La BD SQLite restaurada se aplica al reiniciar.
Con MySQL, la BD se respalda con `mysqldump` (el plugin solo respalda configuración y mazmorras).

## Compilar sin instalar nada: GitHub Actions
1. Crea un repositorio en GitHub y sube el contenido de esta carpeta (incluida `.github/workflows/build.yml`).
2. Pestaña **Actions** → ejecuta "Build DungeonMasterPro" (se lanza sola con cada push).
3. Descarga el artefacto `DungeonMasterPro-jar` (el `.jar`). Si falla, copia el log de errores y pásamelo para corregirlo.

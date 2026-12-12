# DungeonMaster Pro  ·  by OblivoxDev

Plugin premium de mazmorras para **Minecraft Java (Paper 1.21.x / 26.x)**: instancias aisladas, grupos RPG, jefes con fases,
llaves de 7 rarezas, recompensas transaccionales, progresión, misiones, logros, temporadas, editor en el juego, GUI y API pública.

> **Estado honesto de esta entrega (v1.0.0):** el código está completo pero **no se ha compilado ni probado en un servidor**
> (el entorno donde se generó no tenía red ni la API de Paper). Lee [`docs/STATUS.md`](docs/STATUS.md) antes de publicarlo.

## Instalación rápida
1. Requisitos: Java 21+, Paper 1.21.x (o 26.x), Gradle 8.5+.
2. En la raíz del proyecto: `gradle wrapper` (una vez) y luego `./gradlew build`.
3. El JAR queda en `build/libs/DungeonMasterPro-1.0.0.jar` → cópialo a `plugins/`.
4. Arranca el servidor: se generan `config.yml`, `keys.yml`, `rewards.yml`, `bosses.yml`, `dungeons/…` y `languages/…`.
5. Da una llave de prueba: `/dungeon keys give <jugador> warden_key` y entra con `/dungeon join warden_abyss`.

Más detalle: [`docs/INSTALL.md`](docs/INSTALL.md) · [`docs/CONFIGURATION.md`](docs/CONFIGURATION.md) ·
[`docs/COMMANDS.md`](docs/COMMANDS.md) · [`docs/PERMISSIONS.md`](docs/PERMISSIONS.md) · [`docs/API.md`](docs/API.md) ·
[`docs/TEST_MATRIX.md`](docs/TEST_MATRIX.md) · [`CHANGELOG.md`](CHANGELOG.md)

## Plantillas incluidas (jugables, 100 % vanilla, construidas por código)
| Plantilla | Tema | Contenido |
|---|---|---|
| `warden_abyss` | Ancient City / Deep Dark | 7 salas + 1 sala secreta: combate, oleadas, puzzle de placas, tesoros, checkpoints, jefe Warden |
| `dragon_dominion` | The End | Islas flotantes, reto de supervivencia, puzzle, sala secreta, bóveda legendaria, jefe Soberano |

Se pueden duplicar, editar, desactivar y restablecer (`/dungeon editor …`). MythicMobs/ModelEngine/ItemsAdder son opcionales:
sin ellos se usan los enemigos y objetos vanilla de fallback.

## Estructura del proyecto
```
src/main/java/com/oblivox/dungeonmaster/
  config/ lang/ db/ dungeon/ instance/ party/ protection/ session/ boss/ integration/
  reward/ key/ progress/ economy/ gui/ editor/ command/ api/ backup/ util/
src/main/resources/   plugin.yml, *.yml de configuración, dungeons/, languages/
src/test/java/        pruebas unitarias de la lógica pura
docs/                 documentación y ejemplos
```

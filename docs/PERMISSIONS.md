# Permisos
Los nodos se pueden renombrar en `permissions.yml`. Por defecto:

| Nodo | Por defecto | Descripción |
|---|---|---|
| `dungeonmaster.use` · `join` · `party` · `finder` · `queue` · `stats` · `keys` · `keys.shop` · `keys.daily` | todos | Uso normal |
| `dungeonmaster.admin.reload` · `admin.backup` · `admin.keys` · `admin.rewards` · `admin.season` | op | Administración granular |
| `dungeonmaster.editor` | op | Editor en el juego |
| `dungeonmaster.bypass` | op | Salta restricciones de comandos/teleport/modo de juego dentro de mazmorras |
| `dungeonmaster.admin` | op | Agrupa los `admin.*`, `editor` y `bypass` |
| `dungeonmaster.*` | op | Todo |
Además: permiso por mazmorra (`requirements.permission`) y por llave (`keys.<id>.permission`).

Nota de seguridad: el filtrado de comandos usa `PlayerCommandPreprocessEvent` (resuelve alias y prefijos de espacio de nombres). No puede garantizar
interceptar comandos de plugins que los gestionen fuera de ese evento; para ello restringe sus permisos con tu plugin de permisos.

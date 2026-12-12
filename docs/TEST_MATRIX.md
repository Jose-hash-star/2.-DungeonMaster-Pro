# Matriz de pruebas (pendiente de ejecutar)
Estado: ⬜ sin probar · ✅ correcto · ❌ falla

| Prueba | Paper 1.21.x | Paper 26.x | Purpur |
|---|---|---|---|
| Arranque limpio, YAML generados, sin errores en consola | ⬜ | ⬜ | ⬜ |
| Crear/duplicar/editar mazmorra (`/dungeon editor`) | ⬜ | ⬜ | ⬜ |
| Entrada con llave + cobro; rollback si falla | ⬜ | ⬜ | ⬜ |
| Invitar/aceptar/rechazar/expulsar/transferir/ready check | ⬜ | ⬜ | ⬜ |
| Construcción de instancia (sin lag), 2 instancias simultáneas aisladas | ⬜ | ⬜ | ⬜ |
| Salas: combate, oleadas, supervivencia, puzzle, secreta, tesoro, checkpoint | ⬜ | ⬜ | ⬜ |
| Jefe: aparición, fases, habilidades, enfurecimiento, barra, muerte | ⬜ | ⬜ | ⬜ |
| Recompensas: entrega única, sin duplicado tras kill -9 durante la entrega | ⬜ | ⬜ | ⬜ |
| Protecciones: drop, comandos, teleport, gamemode, portales, perlas, elytra, fuego amigo | ⬜ | ⬜ | ⬜ |
| Sesión: restauración tras salir, tras desconexión, tras reinicio forzado | ⬜ | ⬜ | ⬜ |
| Muerte: LIVES, SPECTATOR, RESPAWN, revivir, party wipe | ⬜ | ⬜ | ⬜ |
| Llaves: rarezas, caducidad, límite de usos, tienda, diaria, cofre de botín | ⬜ | ⬜ | ⬜ |
| Progresión: XP, niveles, dificultades desbloqueables, misiones, logros | ⬜ | ⬜ | ⬜ |
| Temporadas: rollover sin borrar histórico, rankings | ⬜ | ⬜ | ⬜ |
| `/dungeon reload` con YAML roto y con sesiones activas | ⬜ | ⬜ | ⬜ |
| Backups crear/listar/restaurar (BD al reiniciar) | ⬜ | ⬜ | ⬜ |
| Sin MythicMobs/ItemsAdder/Vault (fallback vanilla) | ⬜ | ⬜ | ⬜ |
| Con MythicMobs / ModelEngine / ItemsAdder / Vault / PlayerPoints | ⬜ | ⬜ | ⬜ |
| MySQL/MariaDB | ⬜ | ⬜ | ⬜ |
Tests automáticos incluidos: `./gradlew test` (lógica pura: layout de salas, curva de XP, rangos).

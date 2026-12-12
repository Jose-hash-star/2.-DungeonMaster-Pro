# API pública (versión 1)
```java
DungeonMasterAPI api = DungeonMasterAPI.get();            // ServicesManager
api.getDungeons(); api.getDungeon("warden_abyss");
api.createSession(players, "warden_abyss", "hard")       // CompletableFuture<SessionInfo> (construye e inicia)
   .thenAccept(s -> getLogger().info("Sesión " + s.id()));
api.getSessions(); api.getSessionOf(uuid); api.stopSession(id, "motivo");
api.getParty(uuid); api.getProgress(uuid);
api.registerRewardType("MI_TIPO", (player, item) -> { /* entregar */ return true; });   // línea de recompensa: type: MI_TIPO
api.registerIntegration(new DungeonIntegration() { public String name(){return "Mi";} public void enable(DungeonMasterAPI a){} });
```
Eventos (`DungeonEvents.*`, hilo principal): `PreStart` (cancelable), `Start`, `Complete`, `Fail`, `RoomCleared`, `BossDefeated`, `PartyCreate`, `PartyDisband`.
```java
@EventHandler public void onDone(DungeonEvents.Complete e){ getLogger().info(e.dungeonId + " en " + e.timeMs + " ms"); }
```
Añade `DungeonMasterPro` como `softdepend`/`depend` y compila contra el JAR. `API_VERSION = 1`.

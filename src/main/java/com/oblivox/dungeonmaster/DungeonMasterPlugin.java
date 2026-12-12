package com.oblivox.dungeonmaster;

import com.oblivox.dungeonmaster.api.ApiImpl;
import com.oblivox.dungeonmaster.api.DungeonMasterAPI;
import com.oblivox.dungeonmaster.backup.BackupManager;
import com.oblivox.dungeonmaster.boss.BossService;
import com.oblivox.dungeonmaster.boss.MobService;
import com.oblivox.dungeonmaster.command.DungeonCommand;
import com.oblivox.dungeonmaster.config.ConfigService;
import com.oblivox.dungeonmaster.db.Database;
import com.oblivox.dungeonmaster.dungeon.DungeonRegistry;
import com.oblivox.dungeonmaster.economy.EconomyService;
import com.oblivox.dungeonmaster.editor.EditorService;
import com.oblivox.dungeonmaster.gui.GuiService;
import com.oblivox.dungeonmaster.instance.InstanceManager;
import com.oblivox.dungeonmaster.integration.IntegrationManager;
import com.oblivox.dungeonmaster.key.KeyService;
import com.oblivox.dungeonmaster.lang.Lang;
import com.oblivox.dungeonmaster.party.EntryService;
import com.oblivox.dungeonmaster.party.Matchmaker;
import com.oblivox.dungeonmaster.party.PartyManager;
import com.oblivox.dungeonmaster.progress.ProgressionService;
import com.oblivox.dungeonmaster.progress.SeasonService;
import com.oblivox.dungeonmaster.progress.StatsService;
import com.oblivox.dungeonmaster.protection.GameListener;
import com.oblivox.dungeonmaster.protection.ProtectionService;
import com.oblivox.dungeonmaster.reward.RewardService;
import com.oblivox.dungeonmaster.session.SessionService;
import org.bukkit.Bukkit;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * DungeonMaster Pro by OblivoxDev. Los módulos se crean con inyección manual desde esta clase: cada servicio recibe
 * el plugin y consulta a los demás a través de sus accesores. Las integraciones opcionales nunca bloquean el arranque.
 */
public final class DungeonMasterPlugin extends JavaPlugin {
    private static DungeonMasterPlugin instance;
    private ConfigService config;
    private Lang lang;
    private Database db;
    private IntegrationManager integrations;
    private EconomyService economy;
    private DungeonRegistry registry;
    private SessionService sessions;
    private RewardService rewards;
    private KeyService keys;
    private ProgressionService progression;
    private StatsService stats;
    private SeasonService seasons;
    private PartyManager party;
    private Matchmaker matchmaker;
    private EntryService entry;
    private ProtectionService protection;
    private MobService mobs;
    private BossService bosses;
    private InstanceManager instances;
    private GuiService gui;
    private EditorService editor;
    private BackupManager backups;
    private ApiImpl api;

    public static DungeonMasterPlugin get() { return instance; }

    @Override
    public void onEnable() {
        instance = this;
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            getLogger().severe("Folia detectado: DungeonMaster Pro NO es compatible con Folia (usa el planificador clásico de Paper). Se desactiva.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        } catch (ClassNotFoundException ignored) {}
        getLogger().info("DungeonMaster Pro v" + getDescription().getVersion() + " by OblivoxDev | servidor: " + Bukkit.getVersion() + " | Java " + System.getProperty("java.version"));
        getDataFolder().mkdirs();
        config = new ConfigService(this);
        config.load().forEach(e -> getLogger().warning("[config] " + e));
        lang = new Lang(this);
        lang.reload();
        backups = new BackupManager(this);
        backups.applyPendingRestore();
        db = new Database(this);
        try {
            db.connect();
            db.migrate();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "No se pudo iniciar la base de datos; el plugin se desactiva", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        integrations = new IntegrationManager(this);
        integrations.detect();
        economy = new EconomyService(this);
        economy.init();
        registry = new DungeonRegistry(this);
        registry.reload().forEach(e -> getLogger().warning("[dungeons] " + e));
        getLogger().info(registry.all().size() + " mazmorras cargadas: " + registry.ids());
        sessions = new SessionService(this);
        protection = new ProtectionService(this);
        rewards = new RewardService(this);
        keys = new KeyService(this);
        keys.reload();
        progression = new ProgressionService(this);
        progression.reload();
        stats = new StatsService(this);
        seasons = new SeasonService(this);
        seasons.start();
        party = new PartyManager(this);
        party.start();
        matchmaker = new Matchmaker(this);
        matchmaker.start();
        entry = new EntryService(this);
        mobs = new MobService(this);
        bosses = new BossService(this);
        instances = new InstanceManager(this);
        instances.init();
        gui = new GuiService(this);
        editor = new EditorService(this);
        api = new ApiImpl(this);
        Bukkit.getServicesManager().register(DungeonMasterAPI.class, api, this, ServicePriority.Normal);

        var pm = getServer().getPluginManager();
        pm.registerEvents(new GameListener(this), this);
        pm.registerEvents(gui, this);
        DungeonCommand cmd = new DungeonCommand(this);
        for (String name : new String[]{"dungeon", "pc"}) {
            var c = getCommand(name);
            if (c != null) { c.setExecutor(cmd); c.setTabCompleter(cmd); }
        }
        backups.startAuto();
        for (var p : Bukkit.getOnlinePlayers()) progression.load(p);
        getLogger().info("DungeonMaster Pro activado.");
    }

    @Override
    public void onDisable() {
        if (backups != null) backups.stop();
        if (matchmaker != null) matchmaker.stop();
        if (party != null) party.stop();
        if (seasons != null) seasons.stop();
        if (instances != null) instances.shutdown();
        if (keys != null) keys.shutdown();
        if (integrations != null) integrations.shutdown();
        Bukkit.getServicesManager().unregisterAll(this);
        if (db != null) db.close();
        instance = null;
    }

    /** Recarga segura: se construyen los nuevos datos y se intercambian; las sesiones activas conservan su instantánea. */
    public List<String> reloadAll() {
        List<String> errors = new ArrayList<>(config.load());
        lang.reload();
        progression.reload();
        economy.init();
        integrations.detect();
        errors.addAll(registry.reload());
        keys.reload();
        return errors;
    }

    /** Ejecuta en el hilo principal. */
    public void sync(Runnable r) {
        if (!isEnabled()) return;
        if (Bukkit.isPrimaryThread()) r.run(); else Bukkit.getScheduler().runTask(this, r);
    }

    public String perm(String key) {
        return config.get("permissions.yml").getString("nodes." + key, "dungeonmaster." + key);
    }

    public ConfigService cfg() { return config; }
    public Lang lang() { return lang; }
    public Database db() { return db; }
    public IntegrationManager integrations() { return integrations; }
    public EconomyService economy() { return economy; }
    public DungeonRegistry registry() { return registry; }
    public SessionService sessions() { return sessions; }
    public RewardService rewards() { return rewards; }
    public KeyService keys() { return keys; }
    public ProgressionService progression() { return progression; }
    public StatsService stats() { return stats; }
    public SeasonService seasons() { return seasons; }
    public PartyManager party() { return party; }
    public Matchmaker matchmaker() { return matchmaker; }
    public EntryService entry() { return entry; }
    public ProtectionService protection() { return protection; }
    public MobService mobs() { return mobs; }
    public BossService bosses() { return bosses; }
    public InstanceManager instances() { return instances; }
    public GuiService gui() { return gui; }
    public EditorService editor() { return editor; }
    public BackupManager backups() { return backups; }
    public ApiImpl api() { return api; }
}

package com.oblivox.dungeonmaster.lang;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Mensajes multi-idioma (MiniMessage). Placeholders: pares nombre,valor -> &lt;nombre&gt;. */
public final class Lang {
    private final DungeonMasterPlugin plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();
    private volatile YamlConfiguration cur = new YamlConfiguration(), fallback = new YamlConfiguration();

    public Lang(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        for (String code : new String[]{"es", "en"}) {
            File f = new File(plugin.getDataFolder(), "languages/" + code + ".yml");
            if (!f.exists()) plugin.saveResource("languages/" + code + ".yml", false);
        }
        String code = plugin.cfg().get("messages.yml").getString("language", "es");
        fallback = load("en");
        cur = load(code);
    }

    private YamlConfiguration load(String code) {
        File f = new File(plugin.getDataFolder(), "languages/" + code + ".yml");
        YamlConfiguration y = new YamlConfiguration();
        try {
            if (f.exists()) y.load(f);
            else plugin.getLogger().warning("Idioma '" + code + "' no encontrado, usando en");
        } catch (Exception e) {
            plugin.getLogger().warning("Idioma '" + code + "' inválido: " + e.getMessage());
        }
        if (y.getKeys(false).isEmpty() && plugin.getResource("languages/en.yml") != null) {
            return YamlConfiguration.loadConfiguration(new InputStreamReader(plugin.getResource("languages/en.yml"), StandardCharsets.UTF_8));
        }
        return y;
    }

    public String raw(String key) {
        String s = cur.getString(key);
        if (s == null) s = fallback.getString(key);
        return s == null ? "<red>[" + key + "]" : s;
    }

    public List<String> rawList(String key) {
        List<String> l = cur.getStringList(key);
        return l.isEmpty() ? fallback.getStringList(key) : l;
    }

    private TagResolver resolver(Object... kv) {
        List<TagResolver> list = new ArrayList<>();
        for (int i = 0; i + 1 < kv.length; i += 2) list.add(Placeholder.unparsed(String.valueOf(kv[i]), String.valueOf(kv[i + 1])));
        return TagResolver.resolver(list);
    }

    /** Mensaje sin prefijo. */
    public Component component(String key, Object... kv) {
        return mm.deserialize(raw(key), resolver(kv));
    }

    /** Mensaje con prefijo. */
    public Component prefixed(String key, Object... kv) {
        return mm.deserialize(raw("prefix") + raw(key), resolver(kv));
    }

    public void send(CommandSender to, String key, Object... kv) {
        to.sendMessage(prefixed(key, kv));
    }

    public void sendRaw(CommandSender to, String key, Object... kv) {
        to.sendMessage(component(key, kv));
    }

    public String plain(String key, Object... kv) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(component(key, kv));
    }
}

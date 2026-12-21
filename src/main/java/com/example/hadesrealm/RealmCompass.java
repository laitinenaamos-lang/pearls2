package com.example.hadesrealm;

import java.io.File;
import java.io.IOException;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.entity.Player;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.CompassMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The corrupted compass that lurkers sometimes hold and drop.
 * It is a normal compass item with a custom item model (see the resource pack) that points at a fixed location,
 * set with /sethadescompass and saved in plugins/HadesRealm/compass.yml.
 */
public final class RealmCompass {
    private final JavaPlugin plugin;
    private final File file;
    private Location target;
    private final NamespacedKey key;

    public RealmCompass(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "compass.yml");
        this.key = new NamespacedKey(plugin, "hades_compass");
        this.load();
    }

    private void load() {
        if (!this.file.exists()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(this.file);
        World w = Bukkit.getWorld(y.getString("world", ""));
        if (w == null) {
            this.plugin.getLogger().warning("compass.yml points at a world that is not loaded; the compass has no target until /sethadescompass is used.");
            return;
        }
        this.target = new Location(w, y.getDouble("x"), y.getDouble("y"), y.getDouble("z"));
    }

    public Location target() {
        return this.target == null ? null : this.target.clone();
    }

    public void setTarget(Location loc) {
        this.target = loc.clone();
        YamlConfiguration y = new YamlConfiguration();
        y.set("world", loc.getWorld().getName());
        y.set("x", loc.getX());
        y.set("y", loc.getY());
        y.set("z", loc.getZ());
        try {
            this.plugin.getDataFolder().mkdirs();
            y.save(this.file);
        } catch (IOException ex) {
            this.plugin.getLogger().warning("Could not save compass.yml: " + ex);
        }
    }

    /** A fresh corrupted compass pointing at the current target (spins if no target is set yet). */
    public ItemStack create() {
        return this.create(false);
    }

    /** glint = the enchanted look, which the compass only has while its holder is in Hades (see syncGlint). */
    public ItemStack create(boolean glint) {
        ItemStack it = new ItemStack(Material.COMPASS);
        CompassMeta m = (CompassMeta) it.getItemMeta();
        String name = this.plugin.getConfig().getString("compass.name", "&4&kCorrupted Compass");
        // custom name (not item_name): a compass with a lodestone target is always shown as "Lodestone Compass" otherwise
        m.displayName(LegacyComponentSerializer.legacyAmpersand().deserialize(name).decoration(TextDecoration.ITALIC, false));
        NamespacedKey model = NamespacedKey.fromString(this.plugin.getConfig().getString("compass.item-model", "hades:corrupted_compass"));
        if (model != null) {
            m.setItemModel(model);
        }
        if (this.target != null && this.target.getWorld() != null) {
            m.setLodestone(this.target.clone());
            m.setLodestoneTracked(false);
        }
        m.getPersistentDataContainer().set(this.key, PersistentDataType.BYTE, (byte) 1);
        if (glint) {
            m.setEnchantmentGlintOverride(Boolean.TRUE);
        }
        it.setItemMeta(m);
        return it;
    }

    /** Turns the enchanted look of every Hades compass in the player's inventory on (in Hades) or off (out of Hades). */
    public void syncGlint(Player p, boolean active) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); ++i) {
            ItemStack it = inv.getItem(i);
            if (it == null || it.getType() != Material.COMPASS || !it.hasItemMeta()) continue;
            ItemMeta m = it.getItemMeta();
            if (!m.getPersistentDataContainer().has(this.key, PersistentDataType.BYTE)) continue;
            boolean has = m.hasEnchantmentGlintOverride() && m.getEnchantmentGlintOverride();
            if (has == active) continue;
            m.setEnchantmentGlintOverride(active ? Boolean.TRUE : null);
            it.setItemMeta(m);
            inv.setItem(i, it);
        }
    }
}

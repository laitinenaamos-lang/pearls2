package com.example.hadesrealm;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Light;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Everything you can build that only exists in Hades:
 *  - Hades portals (/givehadesframe): a red portal that is only seen in Hades and teleports you to the Hades tp point
 *    (/sethadestp, any dimension). It never goes to the nether.
 *  - Hades blocks (/hadesblock): the held block becomes a "ghost" block when placed. In the real world it is a Light
 *    block (level 0: invisible, no collision, can't be targeted), and only players in Hades are sent the real block,
 *    so only they see it, collide with it and can break it.
 * Also keeps the Hades compass's enchanted look in sync with being in Hades.
 */
public final class HadesBuild implements Listener, Runnable {
    private final JavaPlugin plugin;
    private final RealmState state;
    private final RealmCompass compass;
    private final File file;
    private final NamespacedKey frameKey;
    private final NamespacedKey blockKey;
    private final Map<String, Map<Long, Ghost>> ghosts = new HashMap<String, Map<Long, Ghost>>();
    private final Map<String, Map<Long, Portal>> portals = new HashMap<String, Map<Long, Portal>>();
    private final Map<UUID, View> views = new HashMap<UUID, View>();
    private String tpWorld;
    private double tpX;
    private double tpY;
    private double tpZ;
    private float tpYaw;
    private float tpPitch;
    private boolean dirty;
    private boolean forceAll;
    private long tick;

    /** Server ticks elapsed (the task runs every 2 ticks). */
    private long ticks() {
        return this.tick * 2L;
    }

    public HadesBuild(JavaPlugin plugin, RealmState state, RealmCompass compass) {
        this.plugin = plugin;
        this.state = state;
        this.compass = compass;
        this.file = new File(plugin.getDataFolder(), "hades-build.yml");
        this.frameKey = new NamespacedKey(plugin, "hades_frame");
        this.blockKey = new NamespacedKey(plugin, "hades_block");
        this.load();
    }

    // ---------------------------------------------------------------- keys

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (long) (y & 0xFFF);
    }

    private static int kx(long k) {
        return (int) (k >> 38);
    }

    private static int kz(long k) {
        return (int) ((k << 26) >> 38);
    }

    private static int ky(long k) {
        return (int) ((k << 52) >> 52);
    }

    // ---------------------------------------------------------------- storage

    private void load() {
        if (!this.file.exists()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(this.file);
        this.tpWorld = y.getString("tp.world");
        this.tpX = y.getDouble("tp.x");
        this.tpY = y.getDouble("tp.y");
        this.tpZ = y.getDouble("tp.z");
        this.tpYaw = (float) y.getDouble("tp.yaw");
        this.tpPitch = (float) y.getDouble("tp.pitch");
        for (String s : y.getStringList("portals")) {
            String[] a = s.split(";");
            if (a.length != 5) continue;
            try {
                int x = Integer.parseInt(a[1]);
                int yy = Integer.parseInt(a[2]);
                int z = Integer.parseInt(a[3]);
                this.portals.computeIfAbsent(a[0], k -> new HashMap<Long, Portal>()).put(key(x, yy, z), new Portal(a[0], x, yy, z, Boolean.parseBoolean(a[4])));
            } catch (NumberFormatException ex) {
                // skip a bad line
            }
        }
        for (String s : y.getStringList("ghosts")) {
            String[] a = s.split(";", 5);
            if (a.length != 5) continue;
            try {
                int x = Integer.parseInt(a[1]);
                int yy = Integer.parseInt(a[2]);
                int z = Integer.parseInt(a[3]);
                BlockData data = Bukkit.createBlockData(a[4]);
                this.ghosts.computeIfAbsent(a[0], k -> new HashMap<Long, Ghost>()).put(key(x, yy, z), new Ghost(a[0], x, yy, z, data));
            } catch (IllegalArgumentException ex) {
                // skip a bad line
            }
        }
    }

    private void save() {
        this.dirty = false;
        YamlConfiguration y = new YamlConfiguration();
        if (this.tpWorld != null) {
            y.set("tp.world", this.tpWorld);
            y.set("tp.x", this.tpX);
            y.set("tp.y", this.tpY);
            y.set("tp.z", this.tpZ);
            y.set("tp.yaw", (double) this.tpYaw);
            y.set("tp.pitch", (double) this.tpPitch);
        }
        List<String> pl = new ArrayList<String>();
        for (Map<Long, Portal> m : this.portals.values()) {
            for (Portal p : m.values()) {
                pl.add(p.world + ";" + p.x + ";" + p.y + ";" + p.z + ";" + p.axisX);
            }
        }
        List<String> gl = new ArrayList<String>();
        for (Map<Long, Ghost> m : this.ghosts.values()) {
            for (Ghost g : m.values()) {
                gl.add(g.world + ";" + g.x + ";" + g.y + ";" + g.z + ";" + g.data.getAsString());
            }
        }
        y.set("portals", pl);
        y.set("ghosts", gl);
        try {
            this.plugin.getDataFolder().mkdirs();
            y.save(this.file);
        } catch (IOException ex) {
            this.plugin.getLogger().warning("Could not save hades-build.yml: " + ex);
        }
    }

    public void shutdown() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            View v = this.views.get(p.getUniqueId());
            if (v != null) {
                this.hideAll(p, v);
            }
        }
        for (Map<Long, Portal> m : this.portals.values()) {
            for (Portal po : m.values()) {
                if (po.display != null && po.display.isValid()) {
                    po.display.remove();
                }
            }
        }
        this.save();
    }

    // ---------------------------------------------------------------- items

    private String cfg(String path, String def) {
        return this.plugin.getConfig().getString(path, def);
    }

    private static Component plain(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    public ItemStack frameItem() {
        ItemStack it = new ItemStack(Material.PHANTOM_MEMBRANE);
        ItemMeta m = it.getItemMeta();
        m.displayName(HadesBuild.plain("Hades Portal", NamedTextColor.RED));
        m.lore(List.of(HadesBuild.plain("Only exists in Hades", NamedTextColor.GRAY)));
        NamespacedKey model = NamespacedKey.fromString(this.cfg("hades-build.portal-item-model", "hades:hades_portal"));
        if (model != null) {
            m.setItemModel(model);
        }
        m.getPersistentDataContainer().set(this.frameKey, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(m);
        return it;
    }

    private ItemStack portalDisplayItem() {
        ItemStack it = new ItemStack(Material.PHANTOM_MEMBRANE);
        ItemMeta m = it.getItemMeta();
        NamespacedKey model = NamespacedKey.fromString(this.cfg("hades-build.portal-block-model", "hades:hades_portal_block"));
        if (model != null) {
            m.setItemModel(model);
        }
        it.setItemMeta(m);
        return it;
    }

    private boolean isFrame(ItemStack it) {
        return it != null && it.getType() == Material.PHANTOM_MEMBRANE && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(this.frameKey, PersistentDataType.BYTE);
    }

    private boolean isHadesBlock(ItemStack it) {
        return it != null && !it.getType().isAir() && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(this.blockKey, PersistentDataType.BYTE);
    }

    private void markBlock(ItemStack it) {
        ItemMeta m = it.getItemMeta();
        m.setEnchantmentGlintOverride(Boolean.TRUE);
        m.lore(List.of(HadesBuild.plain("Hades block - only exists in Hades", NamedTextColor.DARK_RED)));
        m.getPersistentDataContainer().set(this.blockKey, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(m);
    }

    // ---------------------------------------------------------------- commands

    public String giveFrame(Player p) {
        for (ItemStack left : p.getInventory().addItem(new ItemStack[]{this.frameItem()}).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
        return "You got a Hades portal. Right-click a block to place it (it faces you). Only players in Hades can see it, and walking into it teleports you to the Hades tp point (/sethadestp).";
    }

    public String removeFrame(Player p) {
        Map<Long, Portal> pm = this.portals.get(p.getWorld().getName());
        int n = 0;
        if (pm != null) {
            Location l = p.getLocation();
            List<Long> gone = new ArrayList<Long>();
            for (Map.Entry<Long, Portal> e : pm.entrySet()) {
                Portal po = e.getValue();
                double dx = po.x + 0.5 - l.getX();
                double dy = po.y + 0.5 - l.getY();
                double dz = po.z + 0.5 - l.getZ();
                if (dx * dx + dy * dy + dz * dz > 16.0) continue;
                gone.add(e.getKey());
                if (po.display != null && po.display.isValid()) {
                    po.display.remove();
                }
            }
            for (Long k : gone) {
                pm.remove(k);
                ++n;
            }
        }
        if (n > 0) {
            this.dirty = true;
        }
        return n > 0 ? "Removed " + n + " Hades portal(s) within 4 blocks." : "No Hades portal within 4 blocks.";
    }

    public String markHeld(Player p) {
        ItemStack it = p.getInventory().getItemInMainHand();
        if (it.getType().isAir() || !it.getType().isBlock()) {
            return "Hold the block you want to turn into a Hades block.";
        }
        if (this.isHadesBlock(it)) {
            return "That already is a Hades block.";
        }
        this.markBlock(it);
        p.getInventory().setItemInMainHand(it);
        return "The block you hold is now a Hades block: once placed it can only be seen, touched and broken while in Hades (everyone else walks straight through it).";
    }

    public String setTp(Player p, String[] args) {
        List<String> a = new ArrayList<String>(Arrays.asList(args));
        a.removeIf(s -> s.equalsIgnoreCase("tp") || s.equalsIgnoreCase("point"));
        Location loc = p.getLocation();
        if (a.size() >= 3) {
            try {
                World w = a.size() >= 4 ? Bukkit.getWorld(a.get(3)) : p.getWorld();
                if (w == null) {
                    return "Unknown world: " + a.get(3);
                }
                loc = new Location(w, Double.parseDouble(a.get(0)), Double.parseDouble(a.get(1)), Double.parseDouble(a.get(2)), p.getLocation().getYaw(), p.getLocation().getPitch());
            } catch (NumberFormatException ex) {
                return "Usage: /sethadestp   (your position)   or   /sethadestp <x> <y> <z> [world]";
            }
        }
        this.tpWorld = loc.getWorld().getName();
        this.tpX = loc.getX();
        this.tpY = loc.getY();
        this.tpZ = loc.getZ();
        this.tpYaw = loc.getYaw();
        this.tpPitch = loc.getPitch();
        this.save();
        return "Hades tp point set to " + this.tpWorld + " " + Math.round(this.tpX) + " " + Math.round(this.tpY) + " " + Math.round(this.tpZ) + ". Hades portals now send players there (any dimension).";
    }

    private Location tpLocation() {
        if (this.tpWorld == null) {
            return null;
        }
        World w = Bukkit.getWorld(this.tpWorld);
        return w == null ? null : new Location(w, this.tpX, this.tpY, this.tpZ, this.tpYaw, this.tpPitch);
    }

    // ---------------------------------------------------------------- per-player view (every 5 ticks)

    @Override
    public void run() {
        ++this.tick;
        boolean full = this.forceAll || this.tick % 10L == 0L;
        this.forceAll = false;
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                this.tickPlayer(p, full);
            } catch (Exception ex) {
                this.plugin.getLogger().fine("hades build tick failed: " + ex);
            }
        }
        if (this.dirty && this.tick % 10L == 0L) {
            this.save();
        }
    }

    private void tickPlayer(Player p, boolean full) {
        UUID id = p.getUniqueId();
        View v = this.views.computeIfAbsent(id, k -> new View());
        boolean act = this.state.isActive(id) && !p.isDead();
        if (!v.synced || v.active != act || full) {
            this.compass.syncGlint(p, act);
            v.synced = true;
        }
        v.active = act;
        if (!act) {
            if (!v.ghosts.isEmpty() || !v.portals.isEmpty()) {
                this.hideAll(p, v);
            }
            v.inPortal = false;
            v.world = "";
            v.revealing = false;
            v.pending.clear();
            v.queued.clear();
            return;
        }
        this.refresh(p, v, full);
        this.checkPortal(p, v);
    }

    private void restore(Player p, World w, long k) {
        int x = HadesBuild.kx(k);
        int y = HadesBuild.ky(k);
        int z = HadesBuild.kz(k);
        if (!w.isChunkLoaded(x >> 4, z >> 4)) {
            return;
        }
        p.sendBlockChange(new Location(w, x, y, z), w.getBlockAt(x, y, z).getBlockData());
    }

    private void hideAll(Player p, View v) {
        World w = p.getWorld();
        if (v.world.equals(w.getName())) {
            for (long k : v.ghosts) {
                this.restore(p, w, k);
            }
        }
        for (UUID eid : v.portals.values()) {
            Entity e = Bukkit.getEntity(eid);
            if (e != null) {
                p.hideEntity(this.plugin, e);
            }
        }
        v.ghosts = new HashSet<Long>();
        v.portals.clear();
    }

    private ItemDisplay display(World w, Portal po) {
        if (po.display != null && po.display.isValid()) {
            return po.display;
        }
        if (!w.isChunkLoaded(po.x >> 4, po.z >> 4)) {
            return null;
        }
        Location loc = new Location(w, po.x + 0.5, po.y + 0.5, po.z + 0.5);
        ItemStack it = this.portalDisplayItem();
        float yaw = po.axisX ? 0.0f : 90.0f;
        po.display = w.spawn(loc, ItemDisplay.class, d -> {
            d.setVisibleByDefault(false);
            d.setPersistent(false);
            d.setItemStack(it);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setRotation(yaw, 0.0f);
        });
        return po.display;
    }

    private void startReveal(View v, Map<Long, Ghost> gm, Location pl, double r) {
        v.pending.clear();
        v.queued.clear();
        v.revealIndex = 0;
        v.nextReveal = 0L;
        v.revealing = false;
        if (gm == null) {
            return;
        }
        for (Map.Entry<Long, Ghost> e : gm.entrySet()) {
            Ghost g = e.getValue();
            if (Math.abs(g.x - pl.getX()) > r || Math.abs(g.z - pl.getZ()) > r || Math.abs(g.y - pl.getY()) > r) continue;
            v.pending.computeIfAbsent(g.y, k -> new ArrayList<Long>()).add(e.getKey());
            v.queued.add(e.getKey());
        }
        v.revealing = !v.pending.isEmpty();
    }

    private void revealSound(Player p, int index) {
        String snd = this.cfg("hades-build.reveal-sound", "minecraft:entity.warden.nearby_close");
        float vol = (float) this.plugin.getConfig().getDouble("hades-build.reveal-sound-volume", 0.7);
        float pitch = (float) Math.min(1.6, this.plugin.getConfig().getDouble("hades-build.reveal-sound-pitch", 0.6) + 0.02 * (double) index);
        p.playSound(p.getLocation(), snd, SoundCategory.AMBIENT, vol, pitch);
    }

    private void refresh(Player p, View v, boolean full) {
        World w = p.getWorld();
        String wn = w.getName();
        Location pl = p.getLocation();
        double r = this.plugin.getConfig().getDouble("hades-build.view-range", 150.0);
        Map<Long, Ghost> gm = this.ghosts.get(wn);
        boolean fresh = !wn.equals(v.world);
        if (fresh) {
            v.ghosts = new HashSet<Long>();
            v.portals.clear();
            v.world = wn;
            this.startReveal(v, gm, pl, r);
        }
        if (!(full || fresh || v.revealing)) {
            return;
        }
        Set<Long> now = new HashSet<Long>();
        if (gm != null) {
            for (Map.Entry<Long, Ghost> e : gm.entrySet()) {
                Ghost g = e.getValue();
                if (Math.abs(g.x - pl.getX()) > r || Math.abs(g.z - pl.getZ()) > r || Math.abs(g.y - pl.getY()) > r) continue;
                now.add(e.getKey());
            }
        }
        // The first time you see them (entering Hades) they appear one Y level at a time, lowest first.
        Set<Long> justRevealed = new HashSet<Long>();
        if (v.revealing && this.ticks() >= v.nextReveal) {
            Map.Entry<Integer, List<Long>> lvl = v.pending.pollFirstEntry();
            if (lvl != null) {
                for (long k : lvl.getValue()) {
                    v.queued.remove(k);
                    Ghost g = gm == null ? null : gm.get(k);
                    if (g != null && now.contains(k)) {
                        p.sendBlockChange(new Location(w, g.x, g.y, g.z), g.data);
                        justRevealed.add(k);
                    }
                }
                this.revealSound(p, v.revealIndex++);
                long delay = Math.max(1L, Math.round(this.plugin.getConfig().getDouble("hades-build.reveal-delay-seconds", 0.4) * 20.0));
                v.nextReveal = this.ticks() + delay;
            }
            if (v.pending.isEmpty()) {
                v.revealing = false;
            }
        }
        Set<Long> shown = new HashSet<Long>();
        for (long k : now) {
            if (v.queued.contains(k)) continue;
            shown.add(k);
            if (justRevealed.contains(k)) continue;
            if (full || !v.ghosts.contains(k)) {
                Ghost g = gm.get(k);
                p.sendBlockChange(new Location(w, g.x, g.y, g.z), g.data);
            }
        }
        for (long k : v.ghosts) {
            if (!shown.contains(k)) {
                this.restore(p, w, k);
            }
        }
        v.ghosts = shown;
        Map<Long, Portal> pm = this.portals.get(wn);
        Set<Long> nowP = new HashSet<Long>();
        if (pm != null) {
            for (Map.Entry<Long, Portal> e : pm.entrySet()) {
                Portal po = e.getValue();
                if (Math.abs(po.x - pl.getX()) > r || Math.abs(po.z - pl.getZ()) > r || Math.abs(po.y - pl.getY()) > r) continue;
                ItemDisplay d = this.display(w, po);
                if (d == null) continue;
                long k = e.getKey();
                nowP.add(k);
                UUID cur = v.portals.get(k);
                if (cur == null || !cur.equals(d.getUniqueId())) {
                    p.showEntity(this.plugin, d);
                    v.portals.put(k, d.getUniqueId());
                }
            }
        }
        List<Long> out = new ArrayList<Long>();
        for (Long k : v.portals.keySet()) {
            if (!nowP.contains(k)) {
                out.add(k);
            }
        }
        for (Long k : out) {
            Entity e = Bukkit.getEntity(v.portals.remove(k));
            if (e != null) {
                p.hideEntity(this.plugin, e);
            }
        }
    }

    private void checkPortal(Player p, View v) {
        World w = p.getWorld();
        Map<Long, Portal> pm = this.portals.get(w.getName());
        if (pm == null || pm.isEmpty()) {
            v.inPortal = false;
            return;
        }
        Location l = p.getLocation();
        int bx = l.getBlockX();
        int by = l.getBlockY();
        int bz = l.getBlockZ();
        boolean in = pm.containsKey(HadesBuild.key(bx, by, bz)) || pm.containsKey(HadesBuild.key(bx, by + 1, bz));
        if (!in) {
            v.inPortal = false;
            return;
        }
        if (v.inPortal) {
            return;
        }
        v.inPortal = true;
        if (this.tick < v.cooldownUntil) {
            return;
        }
        Location dest = this.tpLocation();
        if (dest == null) {
            if (this.tick - v.lastMsg > 50L) {
                v.lastMsg = this.tick;
                p.sendMessage("\u00a77The portal is silent. (No Hades tp point is set: /sethadestp)");
            }
            return;
        }
        v.cooldownUntil = this.tick + 20L;
        p.playSound(p.getLocation(), Sound.BLOCK_PORTAL_TRAVEL, 0.4f, 1.0f);
        p.teleportAsync(dest);
    }

    // ---------------------------------------------------------------- events

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        Action a = e.getAction();
        if (a == Action.RIGHT_CLICK_BLOCK && e.getHand() == EquipmentSlot.HAND && this.isFrame(e.getItem())) {
            e.setCancelled(true);
            this.placePortal(p, e.getClickedBlock().getRelative(e.getBlockFace()));
            return;
        }
        if (a == Action.LEFT_CLICK_BLOCK && e.getClickedBlock() != null && this.state.isActive(p.getUniqueId())) {
            Block b = e.getClickedBlock();
            Map<Long, Ghost> gm = this.ghosts.get(b.getWorld().getName());
            Ghost g = gm == null ? null : gm.get(HadesBuild.key(b.getX(), b.getY(), b.getZ()));
            if (g != null) {
                e.setCancelled(true);
                this.breakGhost(p, b, gm, g);
            }
        }
    }

    private void placePortal(Player p, Block t) {
        if (!(t.getType().isAir() || t.isReplaceable())) {
            p.sendMessage("\u00a7cThere is no room for the portal there.");
            return;
        }
        String wn = t.getWorld().getName();
        long k = HadesBuild.key(t.getX(), t.getY(), t.getZ());
        Map<Long, Portal> pm = this.portals.computeIfAbsent(wn, x -> new HashMap<Long, Portal>());
        if (pm.containsKey(k)) {
            return;
        }
        double a = ((double) p.getLocation().getYaw() % 360.0 + 360.0) % 360.0;
        boolean facingNS = a < 45.0 || a >= 315.0 || (a >= 135.0 && a < 225.0);
        pm.put(k, new Portal(wn, t.getX(), t.getY(), t.getZ(), facingNS));
        if (p.getGameMode() != GameMode.CREATIVE) {
            ItemStack hand = p.getInventory().getItemInMainHand();
            hand.setAmount(hand.getAmount() - 1);
            p.getInventory().setItemInMainHand(hand);
        }
        this.dirty = true;
        this.forceAll = true;
        p.swingMainHand();
        p.playSound(p.getLocation(), Sound.BLOCK_END_PORTAL_FRAME_FILL, 0.6f, 1.0f);
        if (!this.state.isActive(p.getUniqueId())) {
            p.sendMessage("\u00a77Placed. You can only see it while you are in Hades.");
        }
    }

    private void breakGhost(Player p, Block b, Map<Long, Ghost> gm, Ghost g) {
        gm.remove(HadesBuild.key(g.x, g.y, g.z));
        if (b.getType() == Material.LIGHT) {
            b.setType(Material.AIR, false);
        }
        this.dirty = true;
        this.forceAll = true;
        p.playSound(p.getLocation(), Sound.BLOCK_STONE_BREAK, 0.8f, 0.9f);
        if (p.getGameMode() != GameMode.CREATIVE) {
            ItemStack it = new ItemStack(g.data.getMaterial());
            this.markBlock(it);
            for (ItemStack left : p.getInventory().addItem(new ItemStack[]{it}).values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), left);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!this.isHadesBlock(e.getItemInHand())) {
            return;
        }
        Block b = e.getBlockPlaced();
        World w = b.getWorld();
        int x = b.getX();
        int y = b.getY();
        int z = b.getZ();
        BlockData data = b.getBlockData().clone();
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            Light light = (Light) Bukkit.createBlockData(Material.LIGHT);
            light.setLevel(0);
            w.getBlockAt(x, y, z).setBlockData(light, false);
            this.ghosts.computeIfAbsent(w.getName(), k -> new HashMap<Long, Ghost>()).put(HadesBuild.key(x, y, z), new Ghost(w.getName(), x, y, z, data));
            this.dirty = true;
            this.forceAll = true;
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        this.views.remove(e.getPlayer().getUniqueId());
    }

    // ---------------------------------------------------------------- data

    private static final class Ghost {
        final String world;
        final int x;
        final int y;
        final int z;
        final BlockData data;

        Ghost(String world, int x, int y, int z, BlockData data) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.data = data;
        }
    }

    private static final class Portal {
        final String world;
        final int x;
        final int y;
        final int z;
        final boolean axisX;
        ItemDisplay display;

        Portal(String world, int x, int y, int z, boolean axisX) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.axisX = axisX;
        }
    }

    private static final class View {
        boolean active;
        boolean synced;
        String world = "";
        Set<Long> ghosts = new HashSet<Long>();
        final Map<Long, UUID> portals = new HashMap<Long, UUID>();
        final TreeMap<Integer, List<Long>> pending = new TreeMap<Integer, List<Long>>();
        final Set<Long> queued = new HashSet<Long>();
        boolean revealing;
        long nextReveal;
        int revealIndex;
        boolean inPortal;
        long cooldownUntil;
        long lastMsg;
    }
}

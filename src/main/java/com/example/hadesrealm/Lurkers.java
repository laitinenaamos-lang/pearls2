/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.comphenix.protocol.PacketType$Play$Server
 *  com.comphenix.protocol.ProtocolManager
 *  com.comphenix.protocol.events.PacketContainer
 *  com.comphenix.protocol.wrappers.EnumWrappers$NativeGameMode
 *  com.comphenix.protocol.wrappers.EnumWrappers$PlayerInfoAction
 *  com.comphenix.protocol.wrappers.PlayerInfoData
 *  com.comphenix.protocol.wrappers.WrappedChatComponent
 *  com.comphenix.protocol.wrappers.WrappedGameProfile
 *  org.bukkit.Bukkit
 *  org.bukkit.ChatColor
 *  org.bukkit.FluidCollisionMode
 *  org.bukkit.Location
 *  org.bukkit.Material
 *  org.bukkit.World
 *  org.bukkit.block.Block
 *  org.bukkit.configuration.file.FileConfiguration
 *  org.bukkit.entity.EntityType
 *  org.bukkit.entity.Player
 *  org.bukkit.plugin.java.JavaPlugin
 *  org.bukkit.util.Vector
 */
package com.example.hadesrealm;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.utility.MinecraftReflection;
import com.comphenix.protocol.wrappers.EnumWrappers;
import com.comphenix.protocol.wrappers.Pair;
import com.comphenix.protocol.wrappers.PlayerInfoData;
import com.comphenix.protocol.wrappers.WrappedChatComponent;
import com.comphenix.protocol.wrappers.WrappedDataValue;
import com.comphenix.protocol.wrappers.WrappedDataWatcher;
import com.comphenix.protocol.wrappers.WrappedGameProfile;
import com.example.hadesrealm.LurkPath;
import com.example.hadesrealm.RealmState;
import com.example.hadesrealm.ShadowSkin;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

public final class Lurkers
implements Runnable {
    private static final AtomicInteger IDS = new AtomicInteger(1800000000);
    private static final String TEAM = "hr_lurk";
    private static final double WALK_BPS = 4.317;
    private final JavaPlugin plugin;
    private final RealmState state;
    private final ProtocolManager pm;
    private final NameTags blur;
    private final RealmCompass compass;
    private final double holdChance;
    private final double dropChance;
    private final boolean poofOn;
    private final List<Guard> guards = new ArrayList<Guard>();
    private final File guardFile;
    private final int guardAura;
    private final boolean cloudOn;
    private boolean forceCompass;
    private final Map<UUID, Ctx> ctxs = new HashMap<UUID, Ctx>();
    private long tick;
    private final boolean enabled;
    private final int max;
    private final double dMin;
    private final double dMax;
    private final double vanishDist;
    private final double runDist;
    private final double darkChance;
    private final int darkTicks;
    private final double lookRadius;
    private final double spawnCosMax;
    private final double fleeBps;
    private final double msgChance;
    private final String msgText;
    private final int firstDelay;
    private final int intMin;
    private final int intMax;
    private final int gapTicks;
    private final int maxLurkTicks;
    private final int seenNeeded;

    public Lurkers(JavaPlugin plugin, RealmState state, ProtocolManager pm, NameTags blur, RealmCompass compass) {
        this.plugin = plugin;
        this.state = state;
        this.pm = pm;
        this.blur = blur;
        this.compass = compass;
        FileConfiguration c = plugin.getConfig();
        this.enabled = c.getBoolean("lurkers.enabled", true);
        this.max = Math.max(1, c.getInt("lurkers.max-per-player", 2));
        double a = c.getDouble("lurkers.distance-min", 45.0);
        double b = c.getDouble("lurkers.distance-max", 55.0);
        this.dMin = Math.min(a, b);
        this.dMax = Math.max(a, b);
        this.vanishDist = c.getDouble("lurkers.close-distance", c.getDouble("lurkers.vanish-distance", 25.0));
        this.runDist = Math.max(5.0, c.getDouble("lurkers.run-distance", 20.0));
        this.holdChance = c.getDouble("compass.hold-chance", 0.1);
        this.dropChance = c.getDouble("compass.drop-chance", 0.5);
        this.poofOn = c.getBoolean("lurkers.poof", false);
        this.guardFile = new File(plugin.getDataFolder(), "guards.yml");
        this.guardAura = Math.max(0, c.getInt("particles.aura-count", 5));
        this.loadGuards();
        this.cloudOn = c.getBoolean("compass.cloud", true);
        this.darkChance = c.getDouble("lurkers.darkness-chance", 0.25);
        this.darkTicks = Math.max(20, (int)(c.getDouble("lurkers.darkness-seconds", 8.0) * 20.0));
        this.lookRadius = c.getDouble("lurkers.look-radius-blocks", 6.0);
        this.msgChance = c.getDouble("lurkers.spawn-message-chance", 0.2);
        this.msgText = c.getString("lurkers.spawn-message", "the shadows shift, maybe there is something out there");
        this.spawnCosMax = Math.cos(Math.toRadians(c.getDouble("lurkers.spawn-min-angle-degrees", 50.0)));
        this.fleeBps = 4.317 * c.getDouble("lurkers.flee-speed", 5.0);
        this.firstDelay = (int)(c.getDouble("lurkers.first-delay-seconds", 15.0) * 20.0);
        this.intMin = (int)(c.getDouble("lurkers.interval-min-seconds", 30.0) * 20.0);
        this.intMax = Math.max(this.intMin + 1, (int)(c.getDouble("lurkers.interval-max-seconds", 75.0) * 20.0));
        this.gapTicks = Math.max(20, (int)(c.getDouble("lurkers.spawn-gap-seconds", 10.0) * 20.0));
        this.maxLurkTicks = (int)(c.getDouble("lurkers.max-lurk-seconds", 90.0) * 20.0);
        this.seenNeeded = Math.max(1, (int)Math.round(c.getDouble("lurkers.seen-seconds", 1.0) * 20.0));
    }

    @Override
    public void run() {
        if (!this.enabled) {
            return;
        }
        ++this.tick;
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id2 = p.getUniqueId();
            Ctx c = this.ctxs.get(id2);
            if (!this.state.isActive(id2) || p.isDead()) {
                if (c == null) continue;
                this.clear(p, c);
                this.ctxs.remove(id2);
                continue;
            }
            if (c == null) {
                c = new Ctx();
                c.nextSpawn = this.tick + (long)this.firstDelay;
                this.ctxs.put(id2, c);
            }
            try {
                this.step(p, c);
            }
            catch (Exception ex) {
                this.plugin.getLogger().warning("Lurker error (cleared): " + String.valueOf(ex));
                this.clear(p, c);
                c.nextSpawn = this.tick + 200L;
            }
        }
        this.ctxs.keySet().removeIf(id -> Bukkit.getPlayer((UUID)id) == null);
    }

    private void step(Player p, Ctx c) {
        if (c.darkUntil > this.tick) {
            this.surround(p);
        }
        this.tickDrops(p, c);
        this.tickGuards(p, c);
        Iterator<Lurker> it = c.list.iterator();
        while (it.hasNext()) {
            Lurker l = it.next();
            if (this.tickLurker(p, l)) continue;
            this.destroy(p, l);
            it.remove();
            if (c.list.isEmpty() && c.teamUp) {
                this.send(p, this.blur.team(1, TEAM, Collections.emptyList(), "never", 0, ChatColor.WHITE));
                c.teamUp = false;
            }
            c.nextSpawn = this.tick + (long)this.intMin + (long)ThreadLocalRandom.current().nextInt(this.intMax - this.intMin);
        }
        if (c.list.size() < this.max && this.tick >= c.nextSpawn) {
            this.trySpawn(p, c, false);
        }
    }

    public void reset(Player p) {
        Ctx c = this.ctxs.remove(p.getUniqueId());
        if (c != null) {
            this.clear(p, c);
        }
    }

    public void shutdown() {
        for (Map.Entry<UUID, Ctx> e : this.ctxs.entrySet()) {
            Player p = Bukkit.getPlayer((UUID)e.getKey());
            if (p == null) continue;
            this.clear(p, e.getValue());
        }
        this.ctxs.clear();
    }

    private void clear(Player p, Ctx c) {
        for (Lurker l : c.list) {
            this.destroy(p, l);
        }
        c.list.clear();
        for (Drop d : c.drops) {
            this.destroyDrop(p, d);
        }
        c.drops.clear();
        for (Lurker g : c.shown.values()) {
            this.destroy(p, g);
        }
        c.shown.clear();
        if (c.teamUp) {
            this.send(p, this.blur.team(1, TEAM, Collections.emptyList(), "never", 0, ChatColor.WHITE));
            c.teamUp = false;
        }
    }

    private boolean tickLurker(Player p, Lurker l) {
        if (l.world != p.getWorld()) {
            return false;
        }
        Location eye = p.getEyeLocation();
        double hx = l.x;
        double hy = l.y + 1.62;
        double hz = l.z;
        double dx = hx - eye.getX();
        double dy = hy - eye.getY();
        double dz = hz - eye.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        double dist = Math.sqrt(flat * flat + dy * dy);
        if (dist <= this.vanishDist && l.mode == Mode.LURK) {
            return !this.onClose(p, l, eye, flat);
        }
        byte toYaw = Lurkers.angle(Math.toDegrees(Math.atan2(dx, -dz)));
        byte toPitch = Lurkers.angle(-Math.toDegrees(Math.atan2(-dy, flat)));
        switch (l.mode.ordinal()) {
            case 0: {
                if (dist > this.dMax + 45.0 || this.tick - l.born > (long)this.maxLurkTicks) {
                    return false;
                }
                if (l.seenTicks < 0) {
                    if (this.tick % 2L == 0L && this.seen(p, eye, hx, hy, hz, dist)) {
                        l.seenTicks = 0;
                    }
                } else {
                    ++l.seenTicks;
                }
                if (l.seenTicks >= this.seenNeeded) {
                    this.tryDrop(p, l);
                    this.startFlee(p, l, eye, flat);
                    return true;
                }
                this.face(p, l, toYaw, toPitch, toYaw);
                return true;
            }
            case 1: {
                if (dist > this.dMax + this.runDist + 80.0) {
                    return false;
                }
                boolean alive = this.walk(p, l, toYaw, toPitch);
                if (!alive) {
                    this.poof(p, l);
                }
                return alive;
            }
        }
        ++l.wallTicks;
        if (l.wallTicks > 30) {
            this.poof(p, l);
            return false;
        }
        this.face(p, l, toYaw, toPitch, toYaw);
        return true;
    }

    private boolean seen(Player p, Location eye, double hx, double hy, double hz, double dist) {
        double off;
        if (dist < 0.1) {
            return true;
        }
        Vector look = eye.getDirection();
        double tx = hx - eye.getX();
        double ty = hy - eye.getY();
        double tz = hz - eye.getZ();
        double along = tx * look.getX() + ty * look.getY() + tz * look.getZ();
        if (along <= 0.0) {
            return false;
        }
        double off2 = dist * dist - along * along;
        double d = off = off2 > 0.0 ? Math.sqrt(off2) : 0.0;
        if (off > this.lookRadius) {
            return false;
        }
        return Lurkers.visible(p.getWorld(), eye, hx, hy, hz) || Lurkers.visible(p.getWorld(), eye, hx, hy - 0.8, hz);
    }

    private static boolean visible(World w, Location eye, double tx, double ty, double tz) {
        Vector to = new Vector(tx - eye.getX(), ty - eye.getY(), tz - eye.getZ());
        double len = to.length();
        if (len < 0.1) {
            return true;
        }
        to.multiply(1.0 / len);
        return w.rayTraceBlocks(eye, to, len, FluidCollisionMode.NEVER, true) == null;
    }

    /** You got within close-distance of a lurker that has not noticed you yet: it runs, sometimes with darkness. */
    private boolean onClose(Player p, Lurker l, Location eye, double flat) {
        Ctx c = this.ctxs.get(p.getUniqueId());
        if (c != null && ThreadLocalRandom.current().nextDouble() < this.darkChance) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, this.darkTicks, 0, false, false, false));
            c.darkUntil = this.tick + (long)this.darkTicks;
        }
        this.tryDrop(p, l);
        this.startFlee(p, l, eye, flat);
        return false;
    }

    /** A lurker holding the compass has a dropChance to drop it (floating where it stood) and then walk away. */
    private void tryDrop(Player p, Lurker l) {
        if (!l.holdsCompass || ThreadLocalRandom.current().nextDouble() >= this.dropChance) {
            return;
        }
        this.dropCompass(p, l);
        l.holdsCompass = false;
        this.clearHand(p, l);
    }

    private void clearHand(Player p, Lurker l) {
        PacketContainer eq = new PacketContainer(PacketType.Play.Server.ENTITY_EQUIPMENT);
        eq.getIntegers().write(0, l.id);
        List<Pair<EnumWrappers.ItemSlot, ItemStack>> slots = new ArrayList<Pair<EnumWrappers.ItemSlot, ItemStack>>();
        slots.add(new Pair<EnumWrappers.ItemSlot, ItemStack>(EnumWrappers.ItemSlot.MAINHAND, new ItemStack(Material.AIR)));
        eq.getSlotStackPairLists().write(0, slots);
        this.send(p, eq);
    }

    private void dropCompass(Player p, Lurker l) {
        Ctx c = this.ctxs.get(p.getUniqueId());
        if (c == null) {
            return;
        }
        Drop d = new Drop();
        d.id = IDS.getAndDecrement();
        d.uuid = UUID.randomUUID();
        d.world = l.world;
        d.x = l.x;
        d.y = l.y + 1.5;
        d.z = l.z;
        d.item = this.compass.create(true);
        PacketContainer sp = new PacketContainer(PacketType.Play.Server.SPAWN_ENTITY);
        sp.getIntegers().write(0, d.id);
        sp.getUUIDs().write(0, d.uuid);
        sp.getEntityTypeModifier().write(0, EntityType.ITEM);
        sp.getDoubles().write(0, d.x).write(1, d.y).write(2, d.z);
        this.send(p, sp);
        PacketContainer md = new PacketContainer(PacketType.Play.Server.ENTITY_METADATA);
        md.getIntegers().write(0, d.id);
        List<WrappedDataValue> vals = new ArrayList<WrappedDataValue>();
        vals.add(new WrappedDataValue(5, WrappedDataWatcher.Registry.get(Boolean.class), Boolean.TRUE));
        vals.add(new WrappedDataValue(8, WrappedDataWatcher.Registry.getItemStackSerializer(false), MinecraftReflection.getMinecraftItemStack(d.item)));
        md.getDataValueCollectionModifier().write(0, vals);
        this.send(p, md);
        c.drops.add(d);
    }

    private void destroyDrop(Player p, Drop d) {
        PacketContainer pk = new PacketContainer(PacketType.Play.Server.ENTITY_DESTROY);
        pk.getIntLists().write(0, new ArrayList<Integer>(Collections.singletonList(d.id)));
        this.send(p, pk);
    }

    /** Pick-up check (the item only exists on this player's client) and the little dark cloud under it. */
    private void tickDrops(Player p, Ctx c) {
        if (c.drops.isEmpty()) {
            return;
        }
        Iterator<Drop> it = c.drops.iterator();
        while (it.hasNext()) {
            Drop d = it.next();
            if (d.world != p.getWorld()) {
                continue;
            }
            Location pl = p.getLocation();
            double dx = d.x - pl.getX();
            double dz = d.z - pl.getZ();
            double dy = d.y + 0.125 - pl.getY();
            if (dx * dx + dz * dz <= 1.69 && dy >= -0.6 && dy <= 2.2 && p.getInventory().addItem(new ItemStack[]{d.item.clone()}).isEmpty()) {
                this.destroyDrop(p, d);
                p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.4f, 0.8f);
                it.remove();
                continue;
            }
            if (!this.cloudOn || this.tick % 3L != 0L) continue;
            Particle.DustOptions black = new Particle.DustOptions(Color.BLACK, 1.6f);
            ThreadLocalRandom r = ThreadLocalRandom.current();
            for (int i = 0; i < 6; ++i) {
                p.spawnParticle(Particle.DUST, d.x + (r.nextDouble() - 0.5) * 0.7, d.y - 0.15 + (r.nextDouble() - 0.5) * 0.4, d.z + (r.nextDouble() - 0.5) * 0.7, 1, 0.0, 0.0, 0.0, 0.0, black);
            }
            p.spawnParticle(Particle.LARGE_SMOKE, d.x, d.y - 0.2, d.z, 1, 0.2, 0.1, 0.2, 0.0);
        }
    }

    private void sendHand(Player p, Lurker l) {
        PacketContainer eq = new PacketContainer(PacketType.Play.Server.ENTITY_EQUIPMENT);
        eq.getIntegers().write(0, l.id);
        List<Pair<EnumWrappers.ItemSlot, ItemStack>> slots = new ArrayList<Pair<EnumWrappers.ItemSlot, ItemStack>>();
        slots.add(new Pair<EnumWrappers.ItemSlot, ItemStack>(EnumWrappers.ItemSlot.MAINHAND, this.compass.create(true)));
        eq.getSlotStackPairLists().write(0, slots);
        this.send(p, eq);
    }

    /** Black particles filling the space all around the player (called every tick while darkness is active). */
    private void surround(Player p) {
        Location e = p.getEyeLocation();
        Particle.DustOptions black = new Particle.DustOptions(Color.BLACK, 3.0f);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < 45; ++i) {
            double u = r.nextDouble() * 2.0 - 1.0;
            double th = r.nextDouble() * Math.PI * 2.0;
            double s = Math.sqrt(1.0 - u * u);
            double rad = 0.6 + r.nextDouble() * 2.6;
            p.spawnParticle(Particle.DUST, e.getX() + rad * s * Math.cos(th), e.getY() - 0.5 + rad * u, e.getZ() + rad * s * Math.sin(th), 1, 0.0, 0.0, 0.0, 0.0, black);
        }
    }

    /** Dark cloud where a lurker disappears. */
    private void poof(Player p, Lurker l) {
        if (!this.poofOn) {
            return;
        }
        double x = l.x;
        double y = l.y + 0.9;
        double z = l.z;
        Particle.DustOptions black = new Particle.DustOptions(Color.BLACK, 3.0f);
        p.spawnParticle(Particle.DUST, x, y, z, 90, 0.5, 0.9, 0.5, 0.0, black);
        p.spawnParticle(Particle.LARGE_SMOKE, x, y, z, 40, 0.4, 0.8, 0.4, 0.03);
        p.spawnParticle(Particle.SQUID_INK, x, y, z, 20, 0.4, 0.8, 0.4, 0.05);
    }

    private void startFlee(Player p, Lurker l, Location eye, double flat) {
        WorldGrid grid = new WorldGrid(l.world);
        LurkPath lp = new LurkPath(grid);
        int sx = (int)Math.floor(l.x);
        int sy = (int)Math.round(l.y);
        int sz = (int)Math.floor(l.z);
        List<int[]> cells = lp.find(sx, sy, sz, new FleeGoal(this, l.world, eye, flat, this.runDist), 5000, 110.0);
        if (cells == null || cells.size() < 2) {
            cells = lp.find(sx, sy, sz, new FleeGoal(this, l.world, eye, flat, this.runDist * 0.5), 3000, 110.0);
        }
        if (cells == null || cells.size() < 2) {
            this.startWall(p, l, eye);
            return;
        }
        ArrayList<double[]> pts = new ArrayList<double[]>();
        pts.add(new double[]{l.x, l.y, l.z});
        for (int i = 1; i < cells.size(); ++i) {
            int[] c = cells.get(i);
            pts.add(new double[]{(double)c[0] + 0.5, c[1], (double)c[2] + 0.5});
        }
        l.path = pts;
        l.seg = 0;
        l.segPos = 0.0;
        l.mode = Mode.FLEE;
    }

    private boolean walk(Player p, Lurker l, byte toYaw, byte toPitch) {
        byte bodyYaw;
        double budget = this.fleeBps / 20.0;
        double nx = l.x;
        double ny = l.y;
        double nz = l.z;
        double wdx = 0.0;
        double wdz = 0.0;
        while (budget > 1.0E-6 && l.seg < l.path.size() - 1) {
            double[] a = l.path.get(l.seg);
            double[] b = l.path.get(l.seg + 1);
            double sx = b[0] - a[0];
            double sy = b[1] - a[1];
            double sz = b[2] - a[2];
            double len = Math.sqrt(sx * sx + sy * sy + sz * sz);
            double left = len - l.segPos;
            if (len < 1.0E-6) {
                ++l.seg;
                l.segPos = 0.0;
                continue;
            }
            double use = Math.min(budget, left);
            l.segPos += use;
            budget -= use;
            double t = l.segPos / len;
            nx = a[0] + sx * t;
            ny = a[1] + sy * t;
            nz = a[2] + sz * t;
            wdx = sx;
            wdz = sz;
            if (!(l.segPos >= len - 1.0E-6)) continue;
            ++l.seg;
            l.segPos = 0.0;
        }
        boolean done = l.seg >= l.path.size() - 1 && budget > 1.0E-6;
        byte by = bodyYaw = wdx == 0.0 && wdz == 0.0 ? l.yaw : Lurkers.angle(Math.toDegrees(Math.atan2(wdx, -wdz)) + 180.0);
        if (!this.move(p, l, nx, ny, nz, bodyYaw, toPitch, toYaw)) {
            return false;
        }
        return !done;
    }

    private void startWall(Player p, Lurker l, Location eye) {
        World w = l.world;
        int bx0 = (int)Math.floor(l.x);
        int by0 = (int)Math.floor(l.y);
        int bz0 = (int)Math.floor(l.z);
        double myD = Math.hypot(l.x - eye.getX(), l.z - eye.getZ());
        double bestD = Double.MAX_VALUE;
        int[] best = null;
        for (int dx = -3; dx <= 3; ++dx) {
            for (int dz = -3; dz <= 3; ++dz) {
                for (int dy = -1; dy <= 1; ++dy) {
                    double d;
                    double cd;
                    Material m;
                    int x = bx0 + dx;
                    int y = by0 + dy;
                    int z = bz0 + dz;
                    if (!w.isChunkLoaded(x >> 4, z >> 4) || !(m = w.getBlockAt(x, y, z).getType()).isSolid() || !m.isOccluding() || (cd = Math.hypot((double)x + 0.5 - eye.getX(), (double)z + 0.5 - eye.getZ())) < myD - 0.5 || !((d = (double)(dx * dx + dz * dz + dy * dy)) > 0.5) || !(d < bestD)) continue;
                    bestD = d;
                    best = new int[]{x, y, z};
                }
            }
        }
        if (best == null) {
            l.mode = Mode.WALL;
            l.wallTicks = 1000;
            return;
        }
        l.mode = Mode.WALL;
        l.wallTicks = 0;
        this.move(p, l, (double)best[0] + 0.5, (double)best[1], (double)best[2] + 0.5, l.yaw, l.pitch, l.head);
    }

    private boolean trySpawn(Player p, Ctx c, boolean front) {
        if (ShadowSkin.textures() == null) {
            c.nextSpawn = this.tick + 100L;
            return false;
        }
        World w = p.getWorld();
        Location eye = p.getEyeLocation();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        LurkPath lp = new LurkPath(new WorldGrid(w));
        int py = p.getLocation().getBlockY();
        Vector look = eye.getDirection();
        double lh = Math.sqrt(look.getX() * look.getX() + look.getZ() * look.getZ());
        double lookAng = Math.atan2(look.getZ(), look.getX());
        for (int attempt = 0; attempt < 24; ++attempt) {
            int z;
            int x;
            double ang = front ? lookAng + (r.nextDouble() - 0.5) * Math.toRadians(50.0) : r.nextDouble() * Math.PI * 2.0;
            double d = this.dMin + r.nextDouble() * (this.dMax - this.dMin);
            if (!front && lh > 0.2 && Math.cos(ang - lookAng) > this.spawnCosMax || !w.isChunkLoaded((x = (int)Math.floor(eye.getX() + Math.cos(ang) * d)) >> 4, (z = (int)Math.floor(eye.getZ() + Math.sin(ang) * d)) >> 4)) continue;
            for (int y = py + 12; y >= py - 12; --y) {
                if (!lp.standable(x, y, z) || y < w.getHighestBlockYAt(x, z) || !Lurkers.visible(w, eye, (double)x + 0.5, (double)y + 1.62, (double)z + 0.5)) continue;
                this.spawn(p, c, w, (double)x + 0.5, y, (double)z + 0.5, eye);
                c.nextSpawn = this.tick + (long)this.gapTicks + (long)r.nextInt(this.gapTicks + 1);
                if (!front && !this.msgText.isEmpty() && r.nextDouble() < this.msgChance) {
                    p.sendMessage("\u00a77" + this.msgText);
                }
                return true;
            }
        }
        c.nextSpawn = this.tick + 60L;
        return false;
    }

    public String spawnTest(Player p, boolean withCompass) {
        if (!this.enabled) {
            return "Lurkers are disabled in the config.";
        }
        if (!this.state.isActive(p.getUniqueId())) {
            return "You have to be in Hades first.";
        }
        if (ShadowSkin.textures() == null) {
            return "The shadow skin has not loaded yet.";
        }
        Ctx c = this.ctxs.get(p.getUniqueId());
        if (c == null) {
            c = new Ctx();
            c.nextSpawn = this.tick + (long)this.firstDelay;
            this.ctxs.put(p.getUniqueId(), c);
        }
        this.forceCompass = withCompass;
        try {
            return this.trySpawn(p, c, true) ? (withCompass ? "A compass-holding lurker" : "A lurker") + " appeared about " + Math.round((this.dMin + this.dMax) / 2.0) + " blocks away in front of you. Aim at it: it leaves 1 second later." : "No valid spot in front of you (needs open sky, flat ground and a clear line of sight). Turn towards open ground and try again.";
        }
        catch (Exception ex) {
            this.plugin.getLogger().warning("Lurker test spawn failed: " + String.valueOf(ex));
            return "Spawning failed, see the console.";
        }
        finally {
            this.forceCompass = false;
        }
    }

    // ------------------------------------------------------------ guard lurkers

    private void loadGuards() {
        if (!this.guardFile.exists()) {
            return;
        }
        for (String line : YamlConfiguration.loadConfiguration(this.guardFile).getStringList("guards")) {
            String[] a = line.split(";");
            if (a.length != 4) continue;
            try {
                this.guards.add(new Guard(a[0], Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3])));
            } catch (NumberFormatException ex) {
                // skip a bad line
            }
        }
    }

    private void saveGuards() {
        YamlConfiguration y = new YamlConfiguration();
        List<String> out = new ArrayList<String>();
        for (Guard g : this.guards) {
            out.add(g.world + ";" + g.x + ";" + g.y + ";" + g.z);
        }
        y.set("guards", out);
        try {
            this.plugin.getDataFolder().mkdirs();
            y.save(this.guardFile);
        } catch (IOException ex) {
            this.plugin.getLogger().warning("Could not save guards.yml: " + ex);
        }
    }

    /** /lurker guard: a guard lurker stands in the middle of the block you are on, forever (until /lurker guard remove). */
    public String addGuard(Player p) {
        if (ShadowSkin.textures() == null) {
            return "The shadow skin has not loaded yet.";
        }
        Location l = p.getLocation();
        this.guards.add(new Guard(p.getWorld().getName(), (double) l.getBlockX() + 0.5, l.getY(), (double) l.getBlockZ() + 0.5));
        this.saveGuards();
        return "A guard lurker now stands here. It always looks at whoever is in Hades, cannot be harmed and is invisible to everyone else. (/lurker guard remove deletes the guards within 4 blocks.)";
    }

    public String removeGuards(Player p) {
        Location l = p.getLocation();
        int n = 0;
        Iterator<Guard> it = this.guards.iterator();
        while (it.hasNext()) {
            Guard g = it.next();
            double dx = g.x - l.getX();
            double dy = g.y - l.getY();
            double dz = g.z - l.getZ();
            if (!g.world.equals(p.getWorld().getName()) || dx * dx + dy * dy + dz * dz > 16.0) continue;
            it.remove();
            ++n;
        }
        if (n > 0) {
            this.saveGuards();
        }
        return n > 0 ? "Removed " + n + " guard lurker(s) within 4 blocks." : "No guard lurker within 4 blocks.";
    }

    private void tickGuards(Player p, Ctx c) {
        if (this.guards.isEmpty() && c.shown.isEmpty()) {
            return;
        }
        Location eye = p.getEyeLocation();
        String wn = p.getWorld().getName();
        Iterator<Map.Entry<Guard, Lurker>> it = c.shown.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Guard, Lurker> e = it.next();
            Guard g = e.getKey();
            double dx = g.x - eye.getX();
            double dz = g.z - eye.getZ();
            if (!this.guards.contains(g) || !g.world.equals(wn) || dx * dx + dz * dz > 72.0 * 72.0) {
                this.destroy(p, e.getValue());
                it.remove();
            }
        }
        for (Guard g : this.guards) {
            if (!g.world.equals(wn)) continue;
            double dx = g.x - eye.getX();
            double dz = g.z - eye.getZ();
            Lurker l = c.shown.get(g);
            if (l == null) {
                if (dx * dx + dz * dz > 64.0 * 64.0 || ShadowSkin.textures() == null) continue;
                l = this.build(p, c, p.getWorld(), g.x, g.y, g.z, Lurkers.angle(Math.toDegrees(Math.atan2(dx, -dz))));
                c.shown.put(g, l);
            }
            double dy = g.y + 1.62 - eye.getY();
            double flat = Math.sqrt(dx * dx + dz * dz);
            byte yaw = Lurkers.angle(Math.toDegrees(Math.atan2(dx, -dz)));
            byte pitch = Lurkers.angle(-Math.toDegrees(Math.atan2(-dy, flat)));
            this.face(p, l, yaw, pitch, yaw);
            if (this.guardAura > 0 && this.tick % 2L == 0L) {
                p.spawnParticle(Particle.DUST, g.x, g.y + 0.9, g.z, this.guardAura, 0.55, 0.9, 0.55, 0.0, RealmEffects.BLACK);
            }
        }
    }

    private static final class Guard {
        final String world;
        final double x;
        final double y;
        final double z;

        Guard(String world, double x, double y, double z) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private Lurker build(Player p, Ctx c, World w, double x, double y, double z, byte yaw) {
        Lurker l = new Lurker();
        l.id = IDS.getAndDecrement();
        l.uuid = UUID.randomUUID();
        l.entry = "~L" + Integer.toHexString(l.id & 0xFFFFFF);
        l.world = w;
        l.x = x;
        l.y = y;
        l.z = z;
        l.born = this.tick;
        l.yaw = yaw;
        l.pitch = 0;
        l.head = l.yaw;
        this.send(p, this.blur.team(c.teamUp ? 3 : 0, TEAM, Collections.singletonList(l.entry), "never", 0, ChatColor.WHITE));
        c.teamUp = true;
        WrappedGameProfile gp = new WrappedGameProfile(l.uuid, l.entry);
        gp.getProperties().put("textures", ShadowSkin.textures());
        PacketContainer info = new PacketContainer(PacketType.Play.Server.PLAYER_INFO);
        info.getPlayerInfoActions().write(0, EnumSet.of(EnumWrappers.PlayerInfoAction.ADD_PLAYER));
        info.getPlayerInfoDataLists().write(1, new ArrayList<PlayerInfoData>(Collections.singletonList(new PlayerInfoData(gp, 0, EnumWrappers.NativeGameMode.SURVIVAL, WrappedChatComponent.fromText((String)l.entry)))));
        this.send(p, info);
        PacketContainer sp = new PacketContainer(PacketType.Play.Server.SPAWN_ENTITY);
        sp.getIntegers().write(0, l.id);
        sp.getUUIDs().write(0, l.uuid);
        sp.getEntityTypeModifier().write(0, EntityType.PLAYER);
        sp.getDoubles().write(0, l.x).write(1, l.y).write(2, l.z);
        sp.getBytes().write(0, l.pitch).write(1, l.yaw).write(2, l.yaw);
        this.send(p, sp);
        this.sendHead(p, l, l.head);
        return l;
    }

    private void spawn(Player p, Ctx c, World w, double x, double y, double z, Location eye) {
        double dx = x - eye.getX();
        double dz = z - eye.getZ();
        Lurker l = this.build(p, c, w, x, y, z, Lurkers.angle(Math.toDegrees(Math.atan2(dx, -dz))));
        if (this.forceCompass || ThreadLocalRandom.current().nextDouble() < this.holdChance) {
            l.holdsCompass = true;
            this.sendHand(p, l);
        }
        c.list.add(l);
    }

    private void destroy(Player p, Lurker l) {
        PacketContainer d = new PacketContainer(PacketType.Play.Server.ENTITY_DESTROY);
        d.getIntLists().write(0, new ArrayList<Integer>(Collections.singletonList(l.id)));
        this.send(p, d);
        PacketContainer r = new PacketContainer(PacketType.Play.Server.PLAYER_INFO_REMOVE);
        r.getUUIDLists().write(0, new ArrayList<UUID>(Collections.singletonList(l.uuid)));
        this.send(p, r);
        this.send(p, this.blur.team(4, TEAM, Collections.singletonList(l.entry), "never", 0, ChatColor.WHITE));
    }

    private void face(Player p, Lurker l, byte yaw, byte pitch, byte head) {
        if (yaw == l.yaw && pitch == l.pitch && head == l.head) {
            return;
        }
        this.move(p, l, l.x, l.y, l.z, yaw, pitch, head);
    }

    private boolean move(Player p, Lurker l, double nx, double ny, double nz, byte yaw, byte pitch, byte head) {
        long dx = Math.round((nx - l.x) * 4096.0);
        long dy = Math.round((ny - l.y) * 4096.0);
        long dz = Math.round((nz - l.z) * 4096.0);
        if (Math.abs(dx) > 30000L || Math.abs(dy) > 30000L || Math.abs(dz) > 30000L) {
            return false;
        }
        PacketContainer mv = new PacketContainer(PacketType.Play.Server.REL_ENTITY_MOVE_LOOK);
        mv.getIntegers().write(0, l.id);
        mv.getShorts().write(0, ((short)dx)).write(1, ((short)dy)).write(2, ((short)dz));
        mv.getBytes().write(0, yaw).write(1, pitch);
        mv.getBooleans().write(0, true);
        this.send(p, mv);
        if (head != l.head || yaw != l.yaw) {
            this.sendHead(p, l, head);
        }
        l.x += (double)dx / 4096.0;
        l.y += (double)dy / 4096.0;
        l.z += (double)dz / 4096.0;
        l.yaw = yaw;
        l.pitch = pitch;
        l.head = head;
        return true;
    }

    private void sendHead(Player p, Lurker l, byte head) {
        PacketContainer h = new PacketContainer(PacketType.Play.Server.ENTITY_HEAD_ROTATION);
        h.getIntegers().write(0, l.id);
        h.getBytes().write(0, head);
        this.send(p, h);
    }

    private void send(Player p, PacketContainer pk) {
        try {
            this.pm.sendServerPacket(p, pk, false);
        }
        catch (Exception ex) {
            this.plugin.getLogger().fine("lurker send failed: " + ex.getMessage());
        }
    }

    private static byte angle(double deg) {
        return (byte)(deg * 256.0 / 360.0);
    }

    private static final class Ctx {
        final List<Lurker> list = new ArrayList<Lurker>();
        final List<Drop> drops = new ArrayList<Drop>();
        final Map<Guard, Lurker> shown = new HashMap<Guard, Lurker>();
        boolean teamUp;
        long nextSpawn;
        long darkUntil;

        private Ctx() {
        }
    }

    private static final class Lurker {
        int id;
        UUID uuid;
        String entry;
        World world;
        double x;
        double y;
        double z;
        byte yaw;
        byte pitch;
        byte head;
        Mode mode = Mode.LURK;
        long born;
        int seenTicks = -1;
        List<double[]> path;
        int seg;
        double segPos;
        int wallTicks;
        boolean holdsCompass;

        private Lurker() {
        }
    }

    private static final class Drop {
        int id;
        UUID uuid;
        World world;
        double x;
        double y;
        double z;
        ItemStack item;

        private Drop() {
        }
    }

    private static enum Mode {
        LURK,
        FLEE,
        WALL;

    }

    private static final class WorldGrid
    implements LurkPath.Grid {
        private final World w;
        private final Map<Long, Integer> cache = new HashMap<Long, Integer>();

        WorldGrid(World w) {
            this.w = w;
        }

        private int flags(int x, int y, int z) {
            if (y < this.w.getMinHeight()) {
                return 1;
            }
            if (y >= this.w.getMaxHeight()) {
                return 0;
            }
            if (!this.w.isChunkLoaded(x >> 4, z >> 4)) {
                return 1;
            }
            long k = (long)(x & 0x3FFFFFF) << 38 | (long)(z & 0x3FFFFFF) << 12 | (long)(y + 64 & 0xFFF);
            Integer cached = this.cache.get(k);
            if (cached != null) {
                return cached;
            }
            Block b = this.w.getBlockAt(x, y, z);
            Material t = b.getType();
            int f = 0;
            if (!b.isPassable()) {
                f |= 1;
            }
            if (b.isLiquid() || t == Material.FIRE || t == Material.SOUL_FIRE || t == Material.CACTUS || t == Material.COBWEB || t == Material.SWEET_BERRY_BUSH || t == Material.POWDER_SNOW || t == Material.MAGMA_BLOCK || t == Material.CAMPFIRE || t == Material.SOUL_CAMPFIRE) {
                f |= 2;
            }
            this.cache.put(k, f);
            return f;
        }

        @Override
        public boolean blocked(int x, int y, int z) {
            return (this.flags(x, y, z) & 1) != 0;
        }

        @Override
        public boolean hazard(int x, int y, int z) {
            return (this.flags(x, y, z) & 2) != 0;
        }

        @Override
        public boolean floor(int x, int y, int z) {
            return this.flags(x, y, z) == 1;
        }
    }

    private final class FleeGoal
    implements LurkPath.Goal {
        final World w;
        final Location eye;
        final double startDist;
        final double run;

        FleeGoal(Lurkers lurkers, World w, Location eye, double startDist, double run) {
            this.w = w;
            this.eye = eye;
            this.startDist = startDist;
            this.run = run;
        }

        private double dist(int x, int z) {
            double dx = (double)x + 0.5 - this.eye.getX();
            double dz = (double)z + 0.5 - this.eye.getZ();
            return Math.sqrt(dx * dx + dz * dz);
        }

        @Override
        public boolean reached(int x, int y, int z) {
            return this.dist(x, z) >= this.startDist + this.run;
        }

        @Override
        public double score(int x, int y, int z) {
            return this.dist(x, z);
        }
    }
}


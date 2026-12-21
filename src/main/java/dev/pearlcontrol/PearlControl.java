package dev.pearlcontrol;

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PearlControl extends JavaPlugin implements Listener {

    private static final String BYPASS = "pearlcontrol.bypass";

    /** player -> epoch millis when their pearl cooldown ends */
    private final Map<UUID, Long> cooldownEnd = new HashMap<>();
    /** player -> the exact pearl item they last threw (used for refunds) */
    private final Map<UUID, ItemStack> lastThrown = new HashMap<>();

    private int cooldownSeconds;
    private double velocityMultiplier;
    private int maxStack;
    private boolean antiGlitch;
    private double collisionShrink;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        Bukkit.getPluginManager().registerEvents(this, this);

        // Safety net: keeps pearls in player inventories at the configured stack size
        // (covers villager trades, creative menu, items moved by other plugins, etc.)
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                fixInventory(p.getInventory(), p.getLocation());
            }
            long now = System.currentTimeMillis();
            cooldownEnd.values().removeIf(end -> end <= now);
        }, 20L, 20L);
    }

    private void loadSettings() {
        reloadConfig();
        cooldownSeconds = Math.max(0, getConfig().getInt("cooldown-seconds", 30));
        velocityMultiplier = getConfig().getDouble("velocity-multiplier", 0.7);
        maxStack = Math.max(1, Math.min(99, getConfig().getInt("max-stack-size", 8)));
        antiGlitch = getConfig().getBoolean("anti-glitch.enabled", true);
        collisionShrink = Math.max(0.0, getConfig().getDouble("anti-glitch.collision-shrink", 0.0));
    }

    private Component msg(String key, String def, String... replacements) {
        String text = getConfig().getString("messages." + key, def);
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            text = text.replace(replacements[i], replacements[i + 1]);
        }
        return LegacyComponentSerializer.legacyAmpersand().deserialize(text);
    }

    // ------------------------------------------------------------------
    // Cooldown
    // ------------------------------------------------------------------

    private long remainingMillis(UUID id) {
        Long end = cooldownEnd.get(id);
        if (end == null) return 0;
        long left = end - System.currentTimeMillis();
        if (left <= 0) {
            cooldownEnd.remove(id);
            return 0;
        }
        return left;
    }

    /** Shows the cooldown sweep on the pearl item in the hotbar. */
    private void applyVisualCooldown(Player p) {
        if (!p.isOnline()) return;
        long left = remainingMillis(p.getUniqueId());
        if (left > 0) {
            p.setCooldown(Material.ENDER_PEARL, (int) Math.ceil(left / 50.0));
        }
    }

    /** Blocks the throw while on cooldown (right click is denied, pearl is NOT consumed). */
    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = e.getItem();
        if (item == null || item.getType() != Material.ENDER_PEARL) return;

        Player p = e.getPlayer();
        if (p.hasPermission(BYPASS)) return;

        long left = remainingMillis(p.getUniqueId());
        if (left <= 0) return;

        e.setUseItemInHand(Event.Result.DENY);
        long seconds = (long) Math.ceil(left / 1000.0);
        p.sendActionBar(msg("on-cooldown", "&cYour ender pearl is on cooldown for &e{seconds}s&c.",
                "{seconds}", String.valueOf(seconds)));
    }

    /** Starts the cooldown once a pearl has actually been thrown. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(PlayerLaunchProjectileEvent e) {
        if (!(e.getProjectile() instanceof EnderPearl)) return;
        Player p = e.getPlayer();

        ItemStack thrown = e.getItemStack().clone();
        thrown.setAmount(1);
        lastThrown.put(p.getUniqueId(), thrown);

        if (cooldownSeconds <= 0 || p.hasPermission(BYPASS)) return;
        cooldownEnd.put(p.getUniqueId(), System.currentTimeMillis() + cooldownSeconds * 1000L);
        // Vanilla applies its own short pearl cooldown right after the throw, so apply ours a tick later.
        Bukkit.getScheduler().runTask(this, () -> applyVisualCooldown(p));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        // Vanilla item cooldowns reset on relog; restore ours so logging out doesn't skip it.
        Bukkit.getScheduler().runTask(this, () -> {
            applyVisualCooldown(p);
            fixInventory(p.getInventory(), p.getLocation());
        });
    }

    // ------------------------------------------------------------------
    // Slower pearls
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectile(ProjectileLaunchEvent e) {
        if (!(e.getEntity() instanceof EnderPearl pearl)) return;
        pearl.setVelocity(pearl.getVelocity().multiply(velocityMultiplier));
    }

    // ------------------------------------------------------------------
    // Anti pearl-glitch
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (!antiGlitch) return;
        if (e.getCause() != PlayerTeleportEvent.TeleportCause.ENDER_PEARL) return;

        Player p = e.getPlayer();
        if (p.hasPermission(BYPASS)) return;

        Location to = e.getTo();
        if (to == null || to.getWorld() == null) return;
        if (isSafeLanding(p, to)) return;

        // Cancel the teleport: no teleport, no fall damage, and the pearl is given back unused.
        e.setCancelled(true);
        refundPearl(p);
        p.sendMessage(msg("glitch-blocked", "&cYou cannot pearl into blocks! Your pearl has been returned."));
    }

    /** True if the player's hitbox at the landing spot does not overlap any block collision. */
    private boolean isSafeLanding(Player p, Location to) {
        World world = to.getWorld();
        double half = Math.max(0.0, p.getWidth() / 2.0 - collisionShrink - 0.001);
        double height = p.getHeight();

        BoundingBox box = new BoundingBox(
                to.getX() - half, to.getY() + 0.001, to.getZ() - half,
                to.getX() + half, to.getY() + height - 0.001, to.getZ() + half);

        int minX = (int) Math.floor(box.getMinX());
        int maxX = (int) Math.floor(box.getMaxX());
        int minY = (int) Math.floor(box.getMinY());
        int maxY = (int) Math.floor(box.getMaxY());
        int minZ = (int) Math.floor(box.getMinZ());
        int maxZ = (int) Math.floor(box.getMaxZ());

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (block.isPassable()) continue;
                    for (BoundingBox shape : block.getCollisionShape().getBoundingBoxes()) {
                        if (shape.clone().shift(x, y, z).overlaps(box)) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    private void refundPearl(Player p) {
        UUID id = p.getUniqueId();
        cooldownEnd.remove(id);
        p.setCooldown(Material.ENDER_PEARL, 0);

        if (p.getGameMode() == GameMode.CREATIVE) return; // creative never consumes pearls

        ItemStack back = lastThrown.getOrDefault(id, new ItemStack(Material.ENDER_PEARL)).clone();
        back.setAmount(1);
        normalize(back);
        Map<Integer, ItemStack> leftover = p.getInventory().addItem(back);
        for (ItemStack stack : leftover.values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), stack);
        }
    }

    // ------------------------------------------------------------------
    // Stack size
    // ------------------------------------------------------------------

    /** Applies the configured max stack size to a pearl item. Returns true if it changed. */
    private boolean normalize(ItemStack item) {
        if (item == null || item.getType() != Material.ENDER_PEARL) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;

        boolean has = meta.hasMaxStackSize();
        if (maxStack == Material.ENDER_PEARL.getMaxStackSize()) {
            if (!has) return false;
            meta.setMaxStackSize(null);
        } else {
            if (has && meta.getMaxStackSize() == maxStack) return false;
            meta.setMaxStackSize(maxStack);
        }
        item.setItemMeta(meta);
        return true;
    }

    /** Normalizes every pearl stack in an inventory and splits stacks that are over the limit. */
    private void fixInventory(Inventory inv, Location dropAt) {
        List<ItemStack> extras = new ArrayList<>();
        ItemStack[] contents = inv.getContents();

        for (int i = 0; i < contents.length; i++) {
            ItemStack it = contents[i];
            if (it == null || it.getType() != Material.ENDER_PEARL) continue;

            boolean changed = normalize(it);
            if (it.getAmount() > maxStack) {
                ItemStack extra = it.clone();
                extra.setAmount(it.getAmount() - maxStack);
                it.setAmount(maxStack);
                extras.add(extra);
                changed = true;
            }
            if (changed) inv.setItem(i, it);
        }

        for (ItemStack extra : extras) {
            Map<Integer, ItemStack> leftover = inv.addItem(extra);
            for (ItemStack rest : leftover.values()) {
                dropAt.getWorld().dropItemNaturally(dropAt, rest);
            }
        }
    }

    /** Splits an over-sized pearl item entity into max-size pieces. */
    private void fixItemEntity(Item entity) {
        ItemStack stack = entity.getItemStack();
        if (stack.getType() != Material.ENDER_PEARL) return;

        boolean changed = normalize(stack);
        if (stack.getAmount() > maxStack) {
            ItemStack extra = stack.clone();
            extra.setAmount(stack.getAmount() - maxStack);
            stack.setAmount(maxStack);
            entity.setItemStack(stack);
            Item spawned = entity.getWorld().dropItem(entity.getLocation(), extra);
            spawned.setVelocity(entity.getVelocity());
        } else if (changed) {
            entity.setItemStack(stack);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onItemSpawn(ItemSpawnEvent e) {
        fixItemEntity(e.getEntity());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        fixItemEntity(e.getItem());
    }

    @EventHandler
    public void onInventoryOpen(InventoryOpenEvent e) {
        Inventory top = e.getInventory();
        fixInventory(top, e.getPlayer().getLocation());
    }

    @EventHandler
    public void onLoot(LootGenerateEvent e) {
        List<ItemStack> result = new ArrayList<>();
        for (ItemStack it : e.getLoot()) {
            if (it != null && it.getType() == Material.ENDER_PEARL) {
                normalize(it);
                int remaining = it.getAmount();
                while (remaining > maxStack) {
                    ItemStack part = it.clone();
                    part.setAmount(maxStack);
                    result.add(part);
                    remaining -= maxStack;
                }
                it.setAmount(remaining);
            }
            result.add(it);
        }
        e.setLoot(result);
    }

    // ------------------------------------------------------------------
    // Command
    // ------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            loadSettings();
            sender.sendMessage(msg("reloaded", "&aPearlControl config reloaded."));
            return true;
        }
        sender.sendMessage("Usage: /" + label + " reload");
        return true;
    }
}

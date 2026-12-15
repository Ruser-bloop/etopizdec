package ru.example.legendarycrossbow;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.*;
import org.bukkit.persistence.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import java.util.*;

public class LegendaryCrossbow extends JavaPlugin implements Listener {
    private NamespacedKey key, ammoKey, modeKey;
    private static final double[] SPREAD = {-12.0, -6.0, 6.0, 12.0};
    private final Map<UUID, Long> charging = new HashMap<>();

    @Override
    public void onEnable() {
        key = new NamespacedKey(this, "leg_cb");
        ammoKey = new NamespacedKey(this, "cb_ammo");
        modeKey = new NamespacedKey(this, "cb_mode");
        getServer().getPluginManager().registerEvents(this, this);
        new BukkitRunnable() {
            @Override
            public void run() {
                charging.entrySet().removeIf(e -> {
                    Player p = Bukkit.getPlayer(e.getKey());
                    if (p == null || !p.isOnline() || !p.isHandRaised() || !isLeg(p.getInventory().getItem(p.getHandRaised()))) return true;
                    long ms = System.currentTimeMillis() - e.getValue();
                    double prog = Math.min(1.0, ms / 7000.0);
                    if (prog >= 1.0) {
                        p.sendActionBar(Component.text("✦ МАГАЗИН ЗАРЯЖЕН (5/5) ✦", NamedTextColor.GREEN, TextDecoration.BOLD));
                        return true;
                    }
                    int f = (int) (prog * 20);
                    p.sendActionBar(Component.text(String.format("Зарядка: [%s%s] %.1f с.", "█".repeat(f), "░".repeat(20 - f), (7000.0 - ms) / 1000.0), NamedTextColor.GOLD));
                    return false;
                });
            }
        }.runTaskTimer(this, 0L, 2L);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender s, @NotNull Command c, @NotNull String l, @NotNull String[] a) {
        if (!(s instanceof Player p)) return true;
        ItemStack bow = new ItemStack(Material.CROSSBOW);
        ItemMeta m = bow.getItemMeta();
        m.displayName(Component.text("✦ Арбач ✦", NamedTextColor.GOLD, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
        m.lore(List.of(
                Component.text("ЛЕГЕНДАРНОЕ ОРУЖИЕ", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false),
                Component.text("5 зарядов | Перезарядка 7 сек.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Shift + ЛКМ: Очередь / Залп", NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false)
        ));
        m.addEnchant(Enchantment.QUICK_CHARGE, -23, true);
        m.addEnchant(Enchantment.PIERCING, 4, true);
        m.setUnbreakable(true);
        m.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_UNBREAKABLE);
        PersistentDataContainer pdc = m.getPersistentDataContainer();
        pdc.set(key, PersistentDataType.BYTE, (byte) 1);
        pdc.set(ammoKey, PersistentDataType.INTEGER, 0);
        pdc.set(modeKey, PersistentDataType.STRING, "SINGLE");
        bow.setItemMeta(m);
        p.getInventory().addItem(bow);
        return true;
    }

    private boolean isLeg(ItemStack i) {
        return i != null && i.getType() == Material.CROSSBOW && i.hasItemMeta()
                && Objects.equals(i.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.BYTE), (byte) 1);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        ItemStack item = e.getItem();
        if (!isLeg(item)) return;
        Player p = e.getPlayer();
        Action act = e.getAction();
        if (p.isSneaking() && (act == Action.LEFT_CLICK_AIR || act == Action.LEFT_CLICK_BLOCK)) {
            ItemMeta m = item.getItemMeta();
            PersistentDataContainer pdc = m.getPersistentDataContainer();
            String next = pdc.getOrDefault(modeKey, PersistentDataType.STRING, "SINGLE").equals("SINGLE") ? "BURST" : "SINGLE";
            pdc.set(modeKey, PersistentDataType.STRING, next);
            item.setItemMeta(m);
            p.sendActionBar(Component.text("Режим: " + (next.equals("SINGLE") ? "ОДИНОЧНЫЙ" : "ЗАЛП"), NamedTextColor.AQUA));
            return;
        }
        if ((act == Action.RIGHT_CLICK_AIR || act == Action.RIGHT_CLICK_BLOCK) && item.getItemMeta() instanceof CrossbowMeta cm && !cm.hasChargedProjectiles()) {
            charging.put(p.getUniqueId(), System.currentTimeMillis());
        }
    }

    @EventHandler
    public void onShoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player p) || !isLeg(e.getBow()) || !(e.getBow().getItemMeta() instanceof CrossbowMeta meta)) return;
        charging.remove(p.getUniqueId());
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        int ammo = pdc.getOrDefault(ammoKey, PersistentDataType.INTEGER, 0);
        if (ammo <= 0) ammo = 5;
        String mode = pdc.getOrDefault(modeKey, PersistentDataType.STRING, "SINGLE");
        Entity proj = e.getProjectile();
        Location loc = proj.getLocation();

        if (mode.equals("BURST")) {
            for (int i = 0; i < ammo - 1 && i < SPREAD.length; i++) {
                double rad = Math.toRadians(SPREAD[i]);
                Vector v = proj.getVelocity().clone();
                v.setX(v.getX() * Math.cos(rad) - v.getZ() * Math.sin(rad)).setZ(v.getX() * Math.sin(rad) + v.getZ() * Math.cos(rad));
                spawnExtra(p, proj, loc, v);
            }
            pdc.set(ammoKey, PersistentDataType.INTEGER, 0);
            e.getBow().setItemMeta(meta);
            p.sendActionBar(Component.text("Заряды: 0/5", NamedTextColor.RED));
        } else {
            ammo--;
            pdc.set(ammoKey, PersistentDataType.INTEGER, ammo);
            if (ammo > 0) {
                ItemStack next = proj instanceof SpectralArrow ? new ItemStack(Material.SPECTRAL_ARROW)
                        : proj instanceof Firework fw ? createFw(fw) : new ItemStack(Material.ARROW);
                meta.setChargedProjectiles(List.of(next));
                ItemStack upd = e.getBow().clone();
                upd.setItemMeta(meta);
                int slot = p.getInventory().getHeldItemSlot();
                Bukkit.getScheduler().runTask(this, () -> { if (isLeg(p.getInventory().getItem(slot))) p.getInventory().setItem(slot, upd); });
                p.sendActionBar(Component.text("Заряды: " + ammo + "/5", NamedTextColor.GOLD));
            } else {
                e.getBow().setItemMeta(meta);
                p.sendActionBar(Component.text("Заряды: 0/5", NamedTextColor.RED));
            }
        }
        p.getWorld().spawnParticle(Particle.FLAME, loc, 8, 0.1, 0.1, 0.1, 0.02);
    }

    private ItemStack createFw(Firework fw) {
        ItemStack i = new ItemStack(Material.FIREWORK_ROCKET);
        i.setItemMeta(fw.getFireworkMeta());
        return i;
    }

    private void spawnExtra(Player p, Entity orig, Location loc, Vector v) {
        if (orig instanceof AbstractArrow src) {
            AbstractArrow dst;
            if (orig instanceof SpectralArrow) {
                dst = loc.getWorld().spawn(loc, SpectralArrow.class);
            } else {
                Arrow aDst = loc.getWorld().spawn(loc, Arrow.class);
                if (src instanceof Arrow aSrc) aDst.setBasePotionType(aSrc.getBasePotionType());
                dst = aDst;
            }
            dst.setShooter(p); dst.setVelocity(v); dst.setDamage(src.getDamage()); dst.setCritical(src.isCritical());
            dst.setPierceLevel(src.getPierceLevel()); dst.setFireTicks(src.getFireTicks()); dst.setPickupStatus(AbstractArrow.PickupStatus.CREATIVE_ONLY);
        } else if (orig instanceof Firework src) {
            Firework dst = loc.getWorld().spawn(loc, Firework.class);
            dst.setFireworkMeta(src.getFireworkMeta()); dst.setShotAtAngle(true); dst.setShooter(p); dst.setVelocity(v);
        }
    }
}

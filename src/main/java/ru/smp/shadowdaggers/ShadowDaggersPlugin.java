package ru.smp.shadowdaggers;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.boss.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.*;

public final class ShadowDaggersPlugin extends JavaPlugin implements Listener, CommandExecutor {
    private NamespacedKey daggerKey, sideKey, ownerKey, bossKey, displayKey;
    private WitherSkeleton boss;
    private ItemDisplay bossDisplay;
    private BossBar bossBar;
    private BukkitTask ticker;
    private Location home;
    private long nextRespawnAt;
    private final Map<UUID, Long> activeCooldowns = new HashMap<>();
    private final Map<UUID, Integer> hitCounters = new HashMap<>();
    private int tickCount;

    @Override public void onEnable() {
        saveDefaultConfig();
        daggerKey = new NamespacedKey(this, "shadow_dagger");
        sideKey = new NamespacedKey(this, "dagger_side");
        ownerKey = new NamespacedKey(this, "bound_owner");
        bossKey = new NamespacedKey(this, "void_overlord");
        displayKey = new NamespacedKey(this, "boss_visual");
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("shadowboss")).setExecutor(this);
        Objects.requireNonNull(getCommand("shadowdaggers")).setExecutor(this);
        loadHome();
        nextRespawnAt = getConfig().getLong("boss.next-respawn-at", 0L);
        if (home != null) {
            home.getChunk().load();
            UUID saved = UUID.fromString(getConfig().getString("boss.entity-uuid", "00000000-0000-0000-0000-000000000000"));
            Entity e = Bukkit.getEntity(saved);
            if (e instanceof WitherSkeleton ws && ws.isValid()) boss = ws;
            if (boss == null) {
                boss = home.getWorld().getNearbyEntities(home, 48, 48, 48).stream()
                        .filter(entity -> entity instanceof WitherSkeleton && isBoss(entity))
                        .map(entity -> (WitherSkeleton) entity).findFirst().orElse(null);
            }
            if (boss == null && nextRespawnAt <= System.currentTimeMillis()) spawnBoss();
            else if (boss != null) attachBossDisplay();
        }
        ticker = Bukkit.getScheduler().runTaskTimer(this, this::tickBoss, 1L, 5L);
        getLogger().info("ShadowDaggers enabled for Purpur 1.21.11.");
    }

    @Override public void onDisable() {
        if (ticker != null) ticker.cancel();
        if (bossBar != null) bossBar.removeAll();
        saveBossState();
    }

    private void loadHome() {
        if (!getConfig().getBoolean("boss.spawn.set")) return;
        World w = Bukkit.getWorld(getConfig().getString("boss.spawn.world", "world"));
        if (w != null) home = new Location(w, getConfig().getDouble("boss.spawn.x"), getConfig().getDouble("boss.spawn.y"), getConfig().getDouble("boss.spawn.z"));
    }

    private void saveBossState() {
        if (boss != null && boss.isValid()) getConfig().set("boss.entity-uuid", boss.getUniqueId().toString());
        getConfig().set("boss.next-respawn-at", nextRespawnAt);
        saveConfig();
    }

    private ItemStack dagger(String side, UUID owner) {
        ItemStack item = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName((side.equals("left") ? ChatColor.DARK_PURPLE : ChatColor.LIGHT_PURPLE) + "" + ChatColor.BOLD +
                (side.equals("left") ? "Кинжал Теней I" : "Кинжал Теней II"));
        meta.setLore(List.of(ChatColor.GRAY + "Легендарное оружие", ChatColor.DARK_PURPLE + "Требует пару в обеих руках",
                ChatColor.GRAY + "Активка: " + ChatColor.LIGHT_PURPLE + "Разлом Теней"));
        meta.setUnbreakable(true);
        meta.setCustomModelData(side.equals("left") ? 910001 : 910002);
        meta.getPersistentDataContainer().set(daggerKey, PersistentDataType.BYTE, (byte) 1);
        meta.getPersistentDataContainer().set(sideKey, PersistentDataType.STRING, side);
        if (owner != null) meta.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, owner.toString());
        item.setItemMeta(meta);
        return item;
    }

    private boolean isDagger(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(daggerKey, PersistentDataType.BYTE);
    }

    private boolean isSide(ItemStack item, String side) {
        if (!isDagger(item)) return false;
        return side.equals(item.getItemMeta().getPersistentDataContainer().get(sideKey, PersistentDataType.STRING));
    }

    private boolean paired(Player p) {
        ItemStack main = p.getInventory().getItemInMainHand();
        ItemStack off = p.getInventory().getItemInOffHand();
        if (!isSide(main, "left") || !isSide(off, "right")) return false;
        if (!getConfig().getBoolean("daggers.owner-bound", true)) return true;
        String a = main.getItemMeta().getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        String b = off.getItemMeta().getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        String owner = p.getUniqueId().toString();
        if (a != null && !a.equals(owner)) return false;
        if (b != null && !b.equals(owner)) return false;
        if (a == null) bindOwner(main, owner);
        if (b == null) bindOwner(off, owner);
        return true;
    }

    private void bindOwner(ItemStack item, String owner) {
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, owner);
        item.setItemMeta(meta);
    }

    @EventHandler public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player p)) return;
        if (!isDagger(p.getInventory().getItemInMainHand()) && !isDagger(p.getInventory().getItemInOffHand())) return;
        if (!paired(p)) { event.setCancelled(true); return; }
        event.setDamage(getConfig().getDouble("daggers.hit-damage", 10.0));
        int hits = hitCounters.merge(p.getUniqueId(), 1, Integer::sum);
        if (hits % 4 == 0 && event.getEntity() instanceof LivingEntity target)
            target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 60, 0));
        if (event.getEntity() instanceof LivingEntity target) {
            target.getWorld().spawnParticle(Particle.PORTAL, target.getLocation().add(0, 1, 0), 18, .35, .45, .35, .08);
            target.getWorld().playSound(target.getLocation(), Sound.ENTITY_ENDERMAN_HURT, .8f, .65f);
        }
    }

    @EventHandler public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_AIR &&
            event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) return;
        Player p = event.getPlayer();
        if (!isDagger(p.getInventory().getItemInMainHand()) && !isDagger(p.getInventory().getItemInOffHand())) return;
        event.setCancelled(true);
        if (!paired(p)) { p.sendMessage(ChatColor.DARK_PURPLE + "Для пробуждения силы нужны оба Кинжала Теней."); return; }
        long now = System.currentTimeMillis();
        long ready = activeCooldowns.getOrDefault(p.getUniqueId(), 0L);
        if (now < ready) {
            p.sendMessage(ChatColor.DARK_PURPLE + "Разлом Теней перезаряжается: " + ((ready - now + 999) / 1000) + "с");
            return;
        }
        LivingEntity target = nearestTarget(p, getConfig().getDouble("daggers.active-range", 10.0));
        if (target == null) { p.sendMessage(ChatColor.GRAY + "В радиусе 10 блоков нет цели."); return; }
        Vector behind = target.getLocation().getDirection().multiply(-1).setY(0).normalize();
        Location destination = target.getLocation().add(behind.multiply(1.35));
        destination.setDirection(target.getLocation().toVector().subtract(destination.toVector()));
        p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation().add(0, 1, 0), 45, .5, .8, .5, .25);
        p.teleport(destination);
        target.damage(getConfig().getDouble("daggers.active-damage", 4.0), p);
        p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 40, 0, false, false, true));
        p.getWorld().spawnParticle(Particle.DRAGON_BREATH, target.getLocation().add(0, 1, 0), 30, .45, .6, .45, .04);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, .55f);
        activeCooldowns.put(p.getUniqueId(), now + getConfig().getInt("daggers.active-cooldown-seconds", 35) * 1000L);
    }

    private LivingEntity nearestTarget(Player p, double range) {
        return p.getNearbyEntities(range, range, range).stream()
                .filter(e -> e instanceof LivingEntity && e != p && !(e instanceof ArmorStand))
                .map(e -> (LivingEntity)e).filter(e -> e.getLocation().distanceSquared(p.getLocation()) <= range * range)
                .min(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(p.getLocation()))).orElse(null);
    }

    @EventHandler public void onDrop(PlayerDropItemEvent event) {
        if (isDagger(event.getItemDrop().getItemStack())) event.setCancelled(true);
    }

    @EventHandler public void onDeath(PlayerDeathEvent event) {
        Player p = event.getEntity();
        List<ItemStack> retained = new ArrayList<>();
        for (ItemStack item : event.getDrops()) if (isDagger(item)) retained.add(item.clone());
        event.getDrops().removeIf(this::isDagger);
        if (!retained.isEmpty()) Bukkit.getScheduler().runTask(this, () -> {
            for (ItemStack item : retained) p.getInventory().addItem(item).values().forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
        });
    }

    @EventHandler public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player p && event.getView().getTopInventory() != p.getInventory() &&
            (isDagger(event.getCurrentItem()) || isDagger(event.getCursor()))) event.setCancelled(true);
    }

    @EventHandler public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player p && event.getView().getTopInventory() != p.getInventory() &&
            event.getNewItems().values().stream().anyMatch(this::isDagger)) event.setCancelled(true);
    }

    @EventHandler public void onBossDeath(EntityDeathEvent event) {
        if (!(event.getEntity() instanceof WitherSkeleton ws) || !isBoss(ws)) return;
        event.getDrops().clear();
        if (bossDisplay != null) { bossDisplay.remove(); bossDisplay = null; }
        if (bossBar != null) bossBar.removeAll();
        boss = null;
        Player killer = ws.getKiller();
        UUID owner = killer == null ? null : killer.getUniqueId();
        event.getEntity().getWorld().dropItemNaturally(event.getEntity().getLocation(), dagger("left", owner));
        event.getEntity().getWorld().dropItemNaturally(event.getEntity().getLocation(), dagger("right", owner));
        nextRespawnAt = System.currentTimeMillis() + getConfig().getInt("boss.respawn-minutes", 60) * 60_000L;
        saveBossState();
    }

    private boolean isBoss(Entity e) {
        return e.getPersistentDataContainer().has(bossKey, PersistentDataType.BYTE);
    }

    private void spawnBoss() {
        if (home == null || home.getWorld() == null) return;
        if (boss != null && boss.isValid()) boss.remove();
        if (bossDisplay != null && bossDisplay.isValid()) bossDisplay.remove();
        if (bossBar != null) bossBar.removeAll();
        boss = home.getWorld().spawn(home, WitherSkeleton.class, entity -> {
            entity.setCustomName(ChatColor.DARK_PURPLE + "" + ChatColor.BOLD + "Повелитель Бездны");
            entity.setCustomNameVisible(true);
            entity.setPersistent(true);
            entity.setRemoveWhenFarAway(false);
            entity.setCanPickupItems(false);
            entity.setInvisible(true);
            entity.getPersistentDataContainer().set(bossKey, PersistentDataType.BYTE, (byte)1);
            AttributeInstance hp = entity.getAttribute(Attribute.MAX_HEALTH);
            if (hp != null) hp.setBaseValue(getConfig().getDouble("boss.health", 800.0));
            entity.setHealth(getConfig().getDouble("boss.health", 800.0));
            AttributeInstance speed = entity.getAttribute(Attribute.MOVEMENT_SPEED);
            if (speed != null) speed.setBaseValue(.34);
            AttributeInstance damage = entity.getAttribute(Attribute.ATTACK_DAMAGE);
            if (damage != null) damage.setBaseValue(getConfig().getDouble("boss.damage", 12.0));
            EntityEquipment eq = entity.getEquipment();
            if (eq != null) {
                // The server-side skeleton is an invisible hitbox; the resource-pack ItemDisplay is the visible boss model.
                eq.setHelmet(null); eq.setChestplate(null); eq.setLeggings(null); eq.setBoots(null); eq.setItemInMainHand(null);
            }
        });
        bossBar = Bukkit.createBossBar("Повелитель Бездны", BarColor.PURPLE, BarStyle.SEGMENTED_10);
        bossBar.setProgress(1.0);
        attachBossDisplay();
        saveBossState();
        getLogger().info("Void Overlord spawned at " + home);
    }

    private void attachBossDisplay() {
        if (boss == null || !boss.isValid()) return;
        if (bossBar == null) bossBar = Bukkit.createBossBar("Повелитель Бездны", BarColor.PURPLE, BarStyle.SEGMENTED_10);
        if (bossDisplay != null && bossDisplay.isValid()) bossDisplay.remove();
        for (Entity old : boss.getWorld().getNearbyEntities(boss.getLocation(), 48, 48, 48)) {
            if (old instanceof ItemDisplay && old.getPersistentDataContainer().has(displayKey, PersistentDataType.BYTE)) old.remove();
        }
        ItemStack model = new ItemStack(Material.CARVED_PUMPKIN);
        ItemMeta meta = model.getItemMeta();
        meta.setCustomModelData(910003);
        model.setItemMeta(meta);
        bossDisplay = boss.getWorld().spawn(boss.getLocation(), ItemDisplay.class, display -> {
            display.setItemStack(model);
            display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            display.setPersistent(true);
            display.setBillboard(Display.Billboard.FIXED);
            display.getPersistentDataContainer().set(displayKey, PersistentDataType.BYTE, (byte)1);
        });
    }

    private void tickBoss() {
        tickCount += 5;
        if (boss == null || !boss.isValid() || boss.isDead()) {
            if (home != null && nextRespawnAt > 0 && System.currentTimeMillis() >= nextRespawnAt) spawnBoss();
            return;
        }
        if (bossDisplay == null || !bossDisplay.isValid()) attachBossDisplay();
        if (bossDisplay != null && bossDisplay.isValid()) bossDisplay.teleport(boss.getLocation());
        double max = getConfig().getDouble("boss.health", 800.0);
        if (bossBar != null) {
            bossBar.setProgress(Math.max(0, Math.min(1, boss.getHealth() / max)));
            bossBar.setTitle(ChatColor.DARK_PURPLE + "Повелитель Бездны " + ChatColor.GRAY + Math.ceil(boss.getHealth()) + "/" + (int)max);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getWorld().equals(boss.getWorld()) && p.getLocation().distanceSquared(boss.getLocation()) < 50 * 50) bossBar.addPlayer(p);
                else bossBar.removePlayer(p);
            }
        }
        double leash = getConfig().getDouble("boss.leash-radius", 35.0);
        if (boss.getLocation().distanceSquared(home) > leash * leash) {
            boss.teleport(home);
            boss.setTarget(null);
            boss.getWorld().spawnParticle(Particle.PORTAL, home.clone().add(0, 1, 0), 70, .8, 1, .8, .2);
        } else {
            Player target = Bukkit.getOnlinePlayers().stream().filter(p -> p.getWorld().equals(home.getWorld()) &&
                    p.getLocation().distanceSquared(home) <= leash * leash &&
                    p.getLocation().distanceSquared(boss.getLocation()) <= Math.pow(getConfig().getDouble("boss.target-range", 32.0), 2))
                    .min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(boss.getLocation()))).orElse(null);
            boss.setTarget(target);
        }
        if (tickCount % 100 == 0) boss.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 120, 0, true, false));
        if (tickCount % 160 == 0) shadowRiftAttack();
        if (tickCount % 240 == 0) summonShades();
        if (boss.getHealth() <= max * .25 && tickCount % 80 == 0) {
            boss.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 100, 1));
            boss.getWorld().spawnParticle(Particle.DRAGON_BREATH, boss.getLocation().add(0, 1, 0), 45, .8, 1, .8, .1);
            boss.getWorld().playSound(boss.getLocation(), Sound.ENTITY_WARDEN_ROAR, 1.3f, .6f);
        }
    }

    private void shadowRiftAttack() {
        if (boss == null || boss.getTarget() == null) return;
        Location center = boss.getTarget().getLocation();
        World w = center.getWorld();
        w.spawnParticle(Particle.PORTAL, center, 80, .8, .2, .8, .2);
        w.playSound(center, Sound.ENTITY_WARDEN_SONIC_BOOM, 1f, .65f);
        for (Entity e : center.getWorld().getNearbyEntities(center, 3.5, 2, 3.5)) {
            if (e instanceof Player p) {
                p.damage(6.0, boss);
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 1));
            }
        }
    }

    private void summonShades() {
        if (boss == null || boss.getTarget() == null) return;
        Location at = boss.getTarget().getLocation();
        for (int i=0;i<3;i++) {
            Location loc = at.clone().add((i-1)*1.5, 0, 1.5);
            Skeleton shade = at.getWorld().spawn(loc, Skeleton.class, s -> {
                s.setCustomName(ChatColor.DARK_PURPLE + "Тень Бездны");
                s.setCustomNameVisible(false);
                s.setTarget(boss.getTarget());
                s.setRemoveWhenFarAway(true);
                s.getEquipment().setItemInMainHand(new ItemStack(Material.STONE_SWORD));
                s.getEquipment().setItemInMainHandDropChance(0);
                s.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20*20, 1));
            });
            Bukkit.getScheduler().runTaskLater(this, () -> { if (shade.isValid()) shade.remove(); }, 20L*15);
        }
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("shadowdaggers.admin")) { sender.sendMessage(ChatColor.RED + "Нет прав."); return true; }
        if (command.getName().equalsIgnoreCase("shadowboss")) {
            if (args.length == 0) return false;
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "setspawn" -> {
                    if (!(sender instanceof Player p)) { sender.sendMessage("Команда только для игрока."); return true; }
                    home = p.getLocation().getBlock().getLocation().add(.5, 0, .5);
                    getConfig().set("boss.spawn.set", true);
                    getConfig().set("boss.spawn.world", home.getWorld().getName());
                    getConfig().set("boss.spawn.x", home.getX()); getConfig().set("boss.spawn.y", home.getY()); getConfig().set("boss.spawn.z", home.getZ());
                    saveConfig(); sender.sendMessage(ChatColor.GREEN + "Точка Повелителя Бездны установлена.");
                }
                case "spawn" -> { if (home == null) sender.sendMessage(ChatColor.RED + "Сначала /shadowboss setspawn"); else { spawnBoss(); sender.sendMessage(ChatColor.GREEN + "Повелитель Бездны призван."); } }
                case "remove" -> { if (boss != null) boss.remove(); if (bossDisplay != null) bossDisplay.remove(); if (bossBar != null) bossBar.removeAll(); boss = null; bossDisplay = null; bossBar = null; sender.sendMessage(ChatColor.YELLOW + "Босс удалён."); }
                case "reload" -> { reloadConfig(); loadHome(); sender.sendMessage(ChatColor.GREEN + "Конфигурация перезагружена."); }
                default -> { return false; }
            }
            return true;
        }
        if (command.getName().equalsIgnoreCase("shadowdaggers")) {
            if (args.length == 0) return false;
            if (args[0].equalsIgnoreCase("reload")) { reloadConfig(); sender.sendMessage(ChatColor.GREEN + "Конфигурация перезагружена."); return true; }
            if (args[0].equalsIgnoreCase("give")) {
                if (args.length < 2) return false;
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) { sender.sendMessage(ChatColor.RED + "Игрок не найден."); return true; }
                target.getInventory().addItem(dagger("left", target.getUniqueId()), dagger("right", target.getUniqueId()));
                sender.sendMessage(ChatColor.GREEN + "Пара Кинжалов Теней выдана игроку " + target.getName());
                return true;
            }
        }
        return false;
    }
}

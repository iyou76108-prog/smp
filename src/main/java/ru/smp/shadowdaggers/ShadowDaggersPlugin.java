package ru.smp.shadowdaggers;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.boss.*;
import org.bukkit.command.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.*;

public final class ShadowDaggersPlugin extends JavaPlugin implements Listener, CommandExecutor {
    private NamespacedKey roleKey, ownerKey;
    private final Map<UUID, Integer> hitCounts = new HashMap<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, ItemStack[]> deathCache = new HashMap<>();
    private final Map<UUID, Long> lastBossAbility = new HashMap<>();
    private UUID bossId, displayId;
    private Location bossHome;
    private BossBar bossBar;
    private BukkitTask bossTask;
    private long nextRespawnAt;

    @Override public void onEnable() {
        saveDefaultConfig();
        roleKey = new NamespacedKey(this, "dagger_role");
        ownerKey = new NamespacedKey(this, "bound_owner");
        Objects.requireNonNull(getCommand("shadowdaggers")).setExecutor(this);
        Objects.requireNonNull(getCommand("shadowboss")).setExecutor(this);
        getServer().getPluginManager().registerEvents(this, this);
        loadBossHome();
        nextRespawnAt = getConfig().getLong("boss.next-respawn-at", 0L);
        if (bossHome != null) {
            bossHome.getChunk().load();
            getServer().getScheduler().runTaskLater(this, () -> {
                if (bossHome == null) return;
                Entity existing = bossId == null ? null : Bukkit.getEntity(bossId);
                if (existing instanceof WitherSkeleton boss && boss.isValid() && !boss.isDead()) {
                    attachBoss(boss);
                } else if (nextRespawnAt <= System.currentTimeMillis()) {
                    spawnBoss();
                } else {
                    long remaining = Math.max(1L, nextRespawnAt - System.currentTimeMillis());
                    getServer().getScheduler().runTaskLater(this, this::spawnBoss, remaining / 50L);
                }
            }, 20L);
        }
        getLogger().info("ShadowDaggers enabled for Purpur 1.21.11.");
    }

    @Override public void onDisable() {
        if (bossTask != null) bossTask.cancel();
        if (bossBar != null) bossBar.removeAll();
        removeDisplay();
    }

    private ItemStack makeDagger(String role, UUID owner) {
        ItemStack item = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(role.equals("main") ? ChatColor.DARK_PURPLE + "Кинжал Теней I" : ChatColor.LIGHT_PURPLE + "Кинжал Теней II");
        meta.setLore(List.of(ChatColor.GRAY + "Легендарное парное оружие", ChatColor.DARK_GRAY + "Требует второй кинжал в другой руке", ChatColor.GRAY + "Владелец: " + Bukkit.getOfflinePlayer(owner).getName()));
        meta.setCustomModelData(role.equals("main") ? 1001 : 1002);
        meta.setUnbreakable(true);
        meta.addEnchant(Enchantment.UNBREAKING, 1, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_UNBREAKABLE);
        meta.getPersistentDataContainer().set(roleKey, PersistentDataType.STRING, role);
        meta.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, owner.toString());
        item.setItemMeta(meta);
        return item;
    }

    private String daggerRole(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(roleKey, PersistentDataType.STRING);
    }

    private UUID daggerOwner(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String raw = item.getItemMeta().getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        try { return raw == null ? null : UUID.fromString(raw); } catch (IllegalArgumentException ex) { return null; }
    }

    private boolean hasPair(Player player) {
        ItemStack main = player.getInventory().getItemInMainHand();
        ItemStack off = player.getInventory().getItemInOffHand();
        return "main".equals(daggerRole(main)) && "off".equals(daggerRole(off))
                && player.getUniqueId().equals(daggerOwner(main))
                && player.getUniqueId().equals(daggerOwner(off));
    }

    private boolean isBoundDagger(ItemStack item) { return daggerRole(item) != null; }

    @EventHandler public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) return;
        boolean wieldingShadowDagger = isBoundDagger(player.getInventory().getItemInMainHand())
                || isBoundDagger(player.getInventory().getItemInOffHand());
        if (!wieldingShadowDagger) return;
        // A lone dagger is deliberately inert: both matching items must be held in their assigned hands.
        if (!hasPair(player)) {
            event.setCancelled(true);
            return;
        }
        event.setDamage(getConfig().getDouble("daggers.hit-damage", 10.0));
        int hits = hitCounts.merge(player.getUniqueId(), 1, Integer::sum);
        if (hits % 4 == 0 && event.getEntity() instanceof LivingEntity target) {
            target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS,
                    getConfig().getInt("daggers.fourth-hit-weakness-ticks", 50), 0));
            target.getWorld().spawnParticle(Particle.SOUL, target.getLocation().add(0, 1, 0), 12, .35, .45, .35, .02);
        }
    }

    @EventHandler public void onUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !event.getAction().isRightClick()) return;
        Player player = event.getPlayer();
        if (!isBoundDagger(player.getInventory().getItemInMainHand())) return;
        event.setCancelled(true);
        if (!hasPair(player)) {
            player.sendActionBar(ChatColor.DARK_PURPLE + "Для пробуждения кинжалов нужны оба кинжала.");
            return;
        }
        long now = System.currentTimeMillis();
        long ready = cooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < ready) {
            player.sendActionBar(ChatColor.LIGHT_PURPLE + "Разлом Теней перезаряжается: " + ((ready - now + 999) / 1000) + "с");
            return;
        }
        LivingEntity target = findTarget(player, getConfig().getDouble("daggers.shadow-rift-range", 10.0));
        if (target == null) {
            player.sendActionBar(ChatColor.GRAY + "Поблизости нет цели для Разлома Теней.");
            return;
        }
        Location origin = target.getLocation();
        Vector behind = origin.getDirection().setY(0).normalize().multiply(-1.25);
        Location destination = origin.clone().add(behind);
        destination.setY(origin.getY());
        Vector look = origin.toVector().subtract(destination.toVector()).normalize();
        destination.setDirection(look);
        player.getWorld().spawnParticle(Particle.PORTAL, player.getLocation().add(0, 1, 0), 45, .5, .8, .5, .4);
        player.teleport(destination);
        target.damage(getConfig().getDouble("daggers.shadow-rift-damage", 8.0), player);
        player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,
                getConfig().getInt("daggers.invisibility-ticks", 40), 0, false, false, true));
        target.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, target.getLocation().add(0, 1, 0), 30, .45, .6, .45, .04);
        target.getWorld().playSound(target.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, .65f);
        cooldowns.put(player.getUniqueId(), now + getConfig().getLong("daggers.shadow-rift-cooldown-seconds", 35) * 1000L);
    }

    private LivingEntity findTarget(Player player, double range) {
        return player.getNearbyEntities(range, range, range).stream()
                .filter(e -> e instanceof LivingEntity && !(e instanceof Player p && p.getUniqueId().equals(player.getUniqueId())))
                .map(e -> (LivingEntity)e)
                .filter(e -> e.getLocation().distanceSquared(player.getLocation()) <= range * range)
                .min(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(player.getLocation())))
                .orElse(null);
    }

    @EventHandler public void onDrop(PlayerDropItemEvent event) {
        if (isBoundDagger(event.getItemDrop().getItemStack())) event.setCancelled(true);
    }

    @EventHandler public void onInventoryMove(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        ItemStack current = event.getCurrentItem();
        if (isBoundDagger(current) && !player.getUniqueId().equals(daggerOwner(current))) event.setCancelled(true);
        if (event.getCursor() != null && isBoundDagger(event.getCursor())
                && !player.getUniqueId().equals(daggerOwner(event.getCursor()))) event.setCancelled(true);
    }

    @EventHandler public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (isBoundDagger(event.getOldCursor()) && !player.getUniqueId().equals(daggerOwner(event.getOldCursor()))) {
            event.setCancelled(true);
            return;
        }
        for (ItemStack item : event.getNewItems().values()) {
            if (isBoundDagger(item) && !player.getUniqueId().equals(daggerOwner(item))) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        ItemStack item = event.getItem().getItemStack();
        if (isBoundDagger(item) && !player.getUniqueId().equals(daggerOwner(item))) event.setCancelled(true);
    }

    @EventHandler public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        List<ItemStack> kept = new ArrayList<>();
        for (ItemStack item : event.getDrops()) {
            if (isBoundDagger(item) && player.getUniqueId().equals(daggerOwner(item))) kept.add(item.clone());
        }
        if (!kept.isEmpty()) {
            event.getDrops().removeIf(item -> isBoundDagger(item) && player.getUniqueId().equals(daggerOwner(item)));
            deathCache.put(player.getUniqueId(), kept.toArray(new ItemStack[0]));
        }
    }

    @EventHandler public void onRespawn(PlayerRespawnEvent event) {
        ItemStack[] items = deathCache.remove(event.getPlayer().getUniqueId());
        if (items == null) return;
        Bukkit.getScheduler().runTask(this, () -> {
            for (ItemStack item : items) {
                HashMap<Integer, ItemStack> overflow = event.getPlayer().getInventory().addItem(item);
                overflow.values().forEach(i -> event.getPlayer().getWorld().dropItemNaturally(event.getPlayer().getLocation(), i));
            }
        });
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) { hitCounts.remove(event.getPlayer().getUniqueId()); }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("shadowdaggers")) {
            if (!sender.hasPermission("shadowdaggers.admin")) return noPermission(sender);
            if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) { sender.sendMessage(ChatColor.RED + "Игрок должен быть онлайн."); return true; }
                UUID owner = target.getUniqueId();
                target.getInventory().addItem(makeDagger("main", owner), makeDagger("off", owner));
                sender.sendMessage(ChatColor.GREEN + "Пара Кинжалов Теней выдана " + target.getName());
                return true;
            }
            sender.sendMessage(ChatColor.YELLOW + "Использование: /shadowdaggers give <игрок>");
            return true;
        }
        if (command.getName().equalsIgnoreCase("shadowboss")) {
            if (!sender.hasPermission("shadowboss.admin")) return noPermission(sender);
            if (args.length == 0) { sender.sendMessage(ChatColor.YELLOW + "/shadowboss setspawn|spawn|remove|reload"); return true; }
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "setspawn" -> {
                    if (!(sender instanceof Player p)) { sender.sendMessage("Только игрок может задать точку."); return true; }
                    bossHome = p.getLocation().getBlock().getLocation().add(.5, 0, .5);
                    saveBossHome();
                    sender.sendMessage(ChatColor.GREEN + "Точка Повелителя Бездны сохранена.");
                }
                case "spawn" -> {
                    if (bossHome == null) { sender.sendMessage(ChatColor.RED + "Сначала используй /shadowboss setspawn."); return true; }
                    if (bossId != null && Bukkit.getEntity(bossId) != null) { sender.sendMessage(ChatColor.RED + "Босс уже существует."); return true; }
                    spawnBoss(); sender.sendMessage(ChatColor.GREEN + "Повелитель Бездны призван.");
                }
                case "remove" -> { removeBoss(); sender.sendMessage(ChatColor.GREEN + "Босс удалён."); }
                case "reload" -> { reloadConfig(); sender.sendMessage(ChatColor.GREEN + "Конфигурация перезагружена."); }
                default -> sender.sendMessage(ChatColor.YELLOW + "/shadowboss setspawn|spawn|remove|reload");
            }
            return true;
        }
        return false;
    }

    private boolean noPermission(CommandSender sender) { sender.sendMessage(ChatColor.RED + "Недостаточно прав."); return true; }

    private void loadBossHome() {
        String worldName = getConfig().getString("boss.spawn.world");
        if (worldName == null) return;
        World world = Bukkit.getWorld(worldName);
        if (world == null) return;
        bossHome = new Location(world, getConfig().getDouble("boss.spawn.x"), getConfig().getDouble("boss.spawn.y"),
                getConfig().getDouble("boss.spawn.z"), (float)getConfig().getDouble("boss.spawn.yaw"),
                (float)getConfig().getDouble("boss.spawn.pitch"));
        String id = getConfig().getString("boss.uuid");
        if (id != null) try { bossId = UUID.fromString(id); } catch (IllegalArgumentException ignored) {}
    }

    private void saveBossHome() {
        getConfig().set("boss.spawn.world", bossHome.getWorld().getName());
        getConfig().set("boss.spawn.x", bossHome.getX()); getConfig().set("boss.spawn.y", bossHome.getY());
        getConfig().set("boss.spawn.z", bossHome.getZ()); getConfig().set("boss.spawn.yaw", bossHome.getYaw());
        getConfig().set("boss.spawn.pitch", bossHome.getPitch()); saveConfig();
    }

    private void spawnBoss() {
        if (bossHome == null || bossHome.getWorld() == null) return;
        WitherSkeleton boss = bossHome.getWorld().spawn(bossHome, WitherSkeleton.class, entity -> {
            entity.setCustomName(ChatColor.DARK_PURPLE + "" + ChatColor.BOLD + "Повелитель Бездны");
            entity.setCustomNameVisible(true); entity.setRemoveWhenFarAway(false); entity.setPersistent(true);
            entity.setCanPickupItems(false);
            AttributeInstance max = entity.getAttribute(Attribute.MAX_HEALTH);
            if (max != null) max.setBaseValue(getConfig().getDouble("boss.max-health", 800.0));
            entity.setHealth(Math.min(entity.getAttribute(Attribute.MAX_HEALTH).getBaseValue(), 800.0));
            AttributeInstance attack = entity.getAttribute(Attribute.ATTACK_DAMAGE);
            if (attack != null) attack.setBaseValue(getConfig().getDouble("boss.damage", 12.0));
            AttributeInstance speed = entity.getAttribute(Attribute.MOVEMENT_SPEED);
            if (speed != null) speed.setBaseValue(.31);
            entity.setInvisible(true);
        });
        bossId = boss.getUniqueId();
        getConfig().set("boss.uuid", bossId.toString());
        getConfig().set("boss.next-respawn-at", 0L);
        saveConfig();
        attachBoss(boss);
    }

    private void attachBoss(WitherSkeleton boss) {
        removeDisplay();
        ItemDisplay display = boss.getWorld().spawn(boss.getLocation(), ItemDisplay.class, d -> {
            ItemStack visual = new ItemStack(Material.NETHERITE_SWORD);
            ItemMeta meta = visual.getItemMeta(); meta.setCustomModelData(1003); visual.setItemMeta(meta);
            d.setItemStack(visual); d.setBillboard(Display.Billboard.FIXED); d.setGravity(false);
            d.setInvulnerable(true); d.setPersistent(false); d.setInterpolationDuration(3);
            d.setTransformation(new Transformation(new Vector3f(0, -1.25f, 0), new AxisAngle4f(),
                    new Vector3f(1.65f, 1.65f, 1.65f), new AxisAngle4f()));
        });
        displayId = display.getUniqueId();
        bossBar = Bukkit.createBossBar(ChatColor.DARK_PURPLE + "Повелитель Бездны", BarColor.PURPLE, BarStyle.SEGMENTED_10);
        bossBar.setVisible(true);
        startBossLoop();
    }

    private void startBossLoop() {
        if (bossTask != null) bossTask.cancel();
        bossTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            Entity raw = bossId == null ? null : Bukkit.getEntity(bossId);
            if (!(raw instanceof WitherSkeleton boss) || !boss.isValid() || boss.isDead()) {
                removeDisplay();
                if (bossBar != null) { bossBar.removeAll(); bossBar = null; }
                if (bossHome != null && nextRespawnAt == 0L) scheduleRespawn();
                if (bossTask != null) { bossTask.cancel(); bossTask = null; }
                return;
            }
            Entity visual = displayId == null ? null : Bukkit.getEntity(displayId);
            ItemDisplay display;
            if (visual instanceof ItemDisplay existing && existing.isValid()) {
                display = existing;
            } else {
                display = boss.getWorld().spawn(boss.getLocation(), ItemDisplay.class, d -> {
                    ItemStack item = new ItemStack(Material.NETHERITE_SWORD);
                    ItemMeta meta = item.getItemMeta(); meta.setCustomModelData(1003); item.setItemMeta(meta);
                    d.setItemStack(item); d.setBillboard(Display.Billboard.FIXED); d.setGravity(false); d.setInvulnerable(true); d.setPersistent(false);
                    d.setTransformation(new Transformation(new Vector3f(0, -1.25f, 0), new AxisAngle4f(), new Vector3f(1.65f), new AxisAngle4f()));
                });
                displayId = display.getUniqueId();
            }
            display.teleport(boss.getLocation());
            double health = boss.getHealth(), max = boss.getAttribute(Attribute.MAX_HEALTH).getBaseValue();
            if (bossBar != null) {
                bossBar.setProgress(Math.max(0, Math.min(1, health / max)));
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getWorld().equals(boss.getWorld()) && p.getLocation().distanceSquared(boss.getLocation()) < 48 * 48) bossBar.addPlayer(p);
                    else bossBar.removePlayer(p);
                }
            }
            if (boss.getLocation().distanceSquared(bossHome) > Math.pow(getConfig().getDouble("boss.leash-radius", 35), 2)) {
                boss.teleport(bossHome); boss.setTarget(null);
            }
            if (health <= max * .25 && !boss.hasPotionEffect(PotionEffectType.SPEED)) {
                boss.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 60 * 60, 1));
                boss.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 20 * 60 * 60, 1));
                boss.getWorld().playSound(boss.getLocation(), Sound.ENTITY_WITHER_SPAWN, 2f, .65f);
                boss.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, boss.getLocation().add(0, 1, 0), 90, 1, 1, 1, .08);
            }
            long tick = System.currentTimeMillis();
            if (tick - lastBossAbility.getOrDefault(bossId, 0L) >= 5_000L) {
                lastBossAbility.put(bossId, tick);
                bossAbility(boss);
            }
        }, 1L, 5L);
    }

    private void bossAbility(WitherSkeleton boss) {
        double radius = getConfig().getDouble("boss.ability-radius", 15.0);
        List<Player> players = boss.getWorld().getPlayers().stream()
                .filter(p -> p.getLocation().distanceSquared(boss.getLocation()) <= radius * radius).toList();
        if (players.isEmpty()) return;
        Player target = players.get(new Random().nextInt(players.size()));
        int attack = new Random().nextInt(3);
        if (attack == 0) {
            Location center = target.getLocation();
            center.getWorld().spawnParticle(Particle.DRAGON_BREATH, center, 55, .8, .2, .8, .03);
            center.getWorld().playSound(center, Sound.ENTITY_GENERIC_EXPLODE, .8f, .6f);
            for (Player p : players) if (p.getLocation().distanceSquared(center) <= 3.5 * 3.5) p.damage(7.0, boss);
        } else if (attack == 1) {
            for (Player p : players) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 60, 0));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
            }
            boss.getWorld().spawnParticle(Particle.SOUL, boss.getLocation().add(0, 1, 0), 70, 2, 1, 2, .04);
        } else {
            for (int i = 0; i < 3; i++) {
                Vex minion = boss.getWorld().spawn(boss.getLocation().add((i - 1) * 1.4, 1, 1), Vex.class);
                minion.setTarget(target); minion.setLimitedLifetime(true); minion.setLimitedLifetimeTicks(20 * 12);
                minion.setCustomName(ChatColor.DARK_PURPLE + "Тень Повелителя");
            }
            boss.getWorld().playSound(boss.getLocation(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1f, .7f);
        }
    }

    @EventHandler public void onBossDeath(EntityDeathEvent event) {
        if (bossId == null || !event.getEntity().getUniqueId().equals(bossId)) return;
        removeDisplay();
        if (bossBar != null) { bossBar.removeAll(); bossBar = null; }
        event.getDrops().clear(); event.setDroppedExp(0);
        if (event.getEntity().getKiller() instanceof Player killer) {
            UUID owner = killer.getUniqueId();
            event.getEntity().getWorld().dropItemNaturally(event.getEntity().getLocation(), makeDagger("main", owner));
            event.getEntity().getWorld().dropItemNaturally(event.getEntity().getLocation(), makeDagger("off", owner));
            killer.sendMessage(ChatColor.LIGHT_PURPLE + "Повелитель Бездны повержен. Кинжалы Теней принадлежат тебе.");
        }
        scheduleRespawn();
    }

    private void scheduleRespawn() {
        long delay = getConfig().getLong("boss.respawn-minutes", 60) * 60_000L;
        nextRespawnAt = System.currentTimeMillis() + delay;
        getConfig().set("boss.next-respawn-at", nextRespawnAt); getConfig().set("boss.uuid", null); saveConfig();
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (bossHome != null && (bossId == null || Bukkit.getEntity(bossId) == null)) spawnBoss();
        }, delay / 50L);
        bossId = null;
    }

    private void removeDisplay() {
        if (displayId != null) {
            Entity display = Bukkit.getEntity(displayId);
            if (display != null) display.remove();
            displayId = null;
        }
    }

    private void removeBoss() {
        Entity boss = bossId == null ? null : Bukkit.getEntity(bossId);
        if (boss != null) boss.remove();
        bossId = null; removeDisplay();
        if (bossBar != null) { bossBar.removeAll(); bossBar = null; }
        if (bossTask != null) { bossTask.cancel(); bossTask = null; }
        getConfig().set("boss.uuid", null); getConfig().set("boss.next-respawn-at", 0L); saveConfig();
        nextRespawnAt = 0L;
    }
}

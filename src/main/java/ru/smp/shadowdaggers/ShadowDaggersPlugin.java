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
import org.bukkit.event.block.Action;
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
import org.bukkit.util.RayTraceResult;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.*;

public final class ShadowDaggersPlugin extends JavaPlugin implements Listener, CommandExecutor {
    private NamespacedKey roleKey, ownerKey, chronoWeaponKey, abyssHeartKey, awpKey;
    private final Map<UUID, Long> awpCooldowns = new HashMap<>();
    private final Set<UUID> beastForms = new HashSet<>();
    private final Map<UUID, Long> beastStartedAt = new HashMap<>();
    private final Map<UUID, ItemDisplay> beastDisplays = new HashMap<>();
    private final Map<UUID, ItemStack[]> beastEquipment = new HashMap<>();
    private final Map<UUID, Double> beastOriginalScale = new HashMap<>();
    private final Map<UUID, PotionEffect> beastPreviousInvisibility = new HashMap<>();
    private final Map<UUID, Long> beastAbilityCooldowns = new HashMap<>();
    private BukkitTask beastTask;
    private final Map<UUID, Map<UUID, Integer>> timeMarks = new HashMap<>();
    private final Set<UUID> activeTimeDomes = new HashSet<>();
    private UUID timeBossId, timeDisplayId;
    private Location timeBossHome;
    private BossBar timeBossBar;
    private BukkitTask timeBossTask;
    private final Map<UUID, Integer> hitCounts = new HashMap<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, ItemStack[]> deathCache = new HashMap<>();
    private final Map<UUID, Long> lastBossAbility = new HashMap<>();
    private UUID bossId, displayId;
    private Location bossHome;
    private BossBar bossBar;
    private BukkitTask bossTask;
    private long nextRespawnAt;
    private NamespacedKey abyssBossTag;
    private UUID abyssBossId, abyssBossDisplayId;
    private Location abyssBossHome;
    private BossBar abyssBossBar;
    private BukkitTask abyssBossTask;
    private PuppetBossManager puppetBossManager;
    private long abyssNextAbilityAt;
    private int abyssBossPhase = 1;

    @Override public void onEnable() {
        saveDefaultConfig();
        roleKey = new NamespacedKey(this, "dagger_role");
        ownerKey = new NamespacedKey(this, "bound_owner");
        chronoWeaponKey = new NamespacedKey(this, "chronomancer");
        abyssHeartKey = new NamespacedKey(this, "abyss_heart");
        awpKey = new NamespacedKey(this, "awp");
        abyssBossTag = new NamespacedKey(this, "abyss_progenitor");
        Objects.requireNonNull(getCommand("shadowdaggers")).setExecutor(this);
        Objects.requireNonNull(getCommand("shadowboss")).setExecutor(this);
        Objects.requireNonNull(getCommand("timeboss")).setExecutor(this);
        Objects.requireNonNull(getCommand("abyssheart")).setExecutor(this);
        Objects.requireNonNull(getCommand("abyssboss")).setExecutor(this);
        startBeastTicker();
        getServer().getPluginManager().registerEvents(this, this);
        loadBossHome();
        loadTimeBossHome();
        loadAbyssBossHome();
        puppetBossManager = new PuppetBossManager(this);
        puppetBossManager.register();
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
        if (puppetBossManager != null) puppetBossManager.shutdown();
        if (beastTask != null) beastTask.cancel();
        for (Player player : Bukkit.getOnlinePlayers()) if (isBeastForm(player)) endBeastForm(player, false);
        if (bossTask != null) bossTask.cancel();
        if (bossBar != null) bossBar.removeAll();
        removeDisplay();
        if (timeBossTask != null) timeBossTask.cancel();
        if (abyssBossTask != null) abyssBossTask.cancel();
        if (abyssBossBar != null) abyssBossBar.removeAll();
        removeAbyssBossDisplay();
        if (timeBossBar != null) timeBossBar.removeAll();
        removeTimeDisplay();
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

    private boolean isChronomancer(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(chronoWeaponKey, PersistentDataType.BYTE);
    }

    private boolean hasChronomancer(Player player) {
        return isChronomancer(player.getInventory().getItemInMainHand())
                || isChronomancer(player.getInventory().getItemInOffHand());
    }

    private ItemStack makeChronomancerSword() {
        ItemStack item = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.GOLD + "" + ChatColor.BOLD + "Хрономант");
        meta.setLore(List.of(ChatColor.YELLOW + "Легендарный клинок времени",
                ChatColor.GRAY + "Каждый третий удар замедляет цель",
                ChatColor.GRAY + "ПКМ: Остановка времени",
                ChatColor.DARK_GRAY + "Предвидение: 14% уклонения"));
        meta.setCustomModelData(1004);
        meta.setUnbreakable(true);
        meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
        meta.getPersistentDataContainer().set(chronoWeaponKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isAbyssHeart(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(abyssHeartKey, PersistentDataType.BYTE);
    }

    private ItemStack makeAbyssHeart() {
        ItemStack item = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.DARK_PURPLE + "" + ChatColor.BOLD + "Сердце Бездны");
        meta.setLore(List.of(ChatColor.LIGHT_PURPLE + "Легендарный артефакт превращения",
                ChatColor.GRAY + "ПКМ: принять или использовать Облик Зверя",
                ChatColor.GRAY + "F: выйти из формы",
                ChatColor.DARK_GRAY + "Долгое пребывание истощает носителя"));
        meta.setCustomModelData(1006);
        meta.setUnbreakable(true);
        meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
        meta.getPersistentDataContainer().set(abyssHeartKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isAwp(ItemStack item) {
        return item != null && item.getType() == Material.SPYGLASS && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(awpKey, PersistentDataType.BYTE);
    }

    private ItemStack makeAwp() {
        ItemStack item = new ItemStack(Material.SPYGLASS);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.GOLD + "" + ChatColor.BOLD + "AWP");
        meta.setLore(List.of(ChatColor.GRAY + "Легендарная снайперская винтовка",
                ChatColor.YELLOW + "ПКМ: оптический прицел",
                ChatColor.YELLOW + "ЛКМ: выстрел",
                ChatColor.GRAY + "Урон: 7 сердец | Дальность: 500 блоков",
                ChatColor.DARK_GRAY + "Перезарядка: 3 секунды"));
        meta.setItemModel(new NamespacedKey("smp", "awp"));
        meta.setUnbreakable(true);
        meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
        meta.getPersistentDataContainer().set(awpKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private void shootAwp(Player player) {
        long now = System.currentTimeMillis();
        long ready = awpCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < ready) {
            player.sendActionBar(ChatColor.GOLD + "AWP перезаряжается: " + ((ready - now + 999) / 1000) + "с");
            return;
        }
        awpCooldowns.put(player.getUniqueId(), now + 3000L);
        Location origin = player.getEyeLocation();
        Vector direction = origin.getDirection().normalize();
        RayTraceResult hit = player.getWorld().rayTrace(origin, direction, 500.0,
                FluidCollisionMode.NEVER, true, 0.15,
                entity -> entity instanceof LivingEntity && !entity.getUniqueId().equals(player.getUniqueId()));
        Location impact = hit != null && hit.getHitPosition() != null
                ? hit.getHitPosition().toLocation(player.getWorld())
                : origin.clone().add(direction.clone().multiply(500.0));
        double distance = origin.distance(impact);
        for (double d = 0.0; d < distance; d += 2.0) {
            Location point = origin.clone().add(direction.clone().multiply(d));
            player.getWorld().spawnParticle(Particle.CRIT, point, 1, 0, 0, 0, 0);
        }
        player.getWorld().playSound(player.getLocation(), Sound.ITEM_CROSSBOW_SHOOT, 1.0f, 0.65f);
        player.setVelocity(player.getVelocity().subtract(direction.clone().multiply(0.08)));
        if (hit != null && hit.getHitEntity() instanceof LivingEntity target) {
            target.damage(14.0, player);
            target.getWorld().spawnParticle(Particle.CRIT, impact, 18, 0.18, 0.18, 0.18, 0.08);
            target.getWorld().playSound(impact, Sound.ENTITY_ARROW_HIT_PLAYER, 0.8f, 0.7f);
            player.sendActionBar(ChatColor.GOLD + "Попадание! " + ChatColor.GRAY + target.getName());
        } else {
            player.getWorld().spawnParticle(Particle.SMOKE, impact, 8, 0.12, 0.12, 0.12, 0.01);
            player.sendActionBar(ChatColor.GRAY + "Выстрел AWP");
        }
    }

    private boolean isBeastForm(Player player) {
        return beastForms.contains(player.getUniqueId());
    }

    private void startBeastTicker() {
        beastTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (UUID id : new HashSet<>(beastForms)) {
                Player player = Bukkit.getPlayer(id);
                if (player == null || !player.isOnline() || player.isDead()) {
                    if (player != null) endBeastForm(player, false);
                    continue;
                }
                ItemDisplay display = beastDisplays.get(id);
                if (display == null || !display.isValid()) {
                    spawnBeastDisplay(player);
                    display = beastDisplays.get(id);
                }
                if (display != null) {
                    Location visual = player.getLocation().clone().add(0, 1.0, 0);
                    visual.setYaw(player.getLocation().getYaw());
                    display.teleport(visual);
                    display.setRotation(player.getLocation().getYaw(), 0);
                }
                long elapsed = (System.currentTimeMillis() - beastStartedAt.getOrDefault(id, System.currentTimeMillis())) / 1000L;
                applyBeastFatigue(player, elapsed);
                if (player.getTicksLived() % 10 == 0) {
                    player.getWorld().spawnParticle(Particle.SOUL, player.getLocation().add(0, 1.3, 0), 2, .35, .5, .35, .01);
                    player.getWorld().spawnParticle(Particle.REVERSE_PORTAL, player.getLocation().add(0, 1.4, 0), 1, .2, .35, .2, .01);
                }
            }
        }, 1L, 1L);
    }

    private void applyBeastFatigue(Player player, long seconds) {
        if (seconds >= 30) player.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 80, seconds >= 150 ? 1 : 0, true, false, true));
        if (seconds >= 60) player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, seconds >= 150 ? 1 : 0, true, false, true));
        if (seconds >= 90) player.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 80, 0, true, false, true));
        if (seconds >= 120) player.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 80, 0, true, false, true));
        if (seconds >= 150 && player.getTicksLived() % 40 == 0) {
            player.sendActionBar(ChatColor.DARK_PURPLE + "Сердце Бездны пожирает силы...");
            player.getWorld().spawnParticle(Particle.ASH, player.getLocation().add(0, 1, 0), 18, .45, .6, .45, .02);
        }
    }

    private void startBeastForm(Player player) {
        UUID id = player.getUniqueId();
        if (isBeastForm(player)) return;
        beastForms.add(id);
        beastStartedAt.put(id, System.currentTimeMillis());
        beastEquipment.put(id, new ItemStack[] {
                cloneItem(player.getInventory().getItemInMainHand()),
                cloneItem(player.getInventory().getItemInOffHand()),
                cloneItem(player.getInventory().getHelmet()),
                cloneItem(player.getInventory().getChestplate()),
                cloneItem(player.getInventory().getLeggings()),
                cloneItem(player.getInventory().getBoots())
        });
        PotionEffect invis = player.getPotionEffect(PotionEffectType.INVISIBILITY);
        if (invis != null) beastPreviousInvisibility.put(id, invis);
        AttributeInstance scale = player.getAttribute(Attribute.SCALE);
        if (scale != null) {
            beastOriginalScale.put(id, scale.getBaseValue());
            scale.setBaseValue(1.15);
        }
        player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
        player.getInventory().setItemInOffHand(new ItemStack(Material.AIR));
        player.getInventory().setArmorContents(new ItemStack[] {new ItemStack(Material.AIR), new ItemStack(Material.AIR), new ItemStack(Material.AIR), new ItemStack(Material.AIR)});
        player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 20 * 60 * 10, 0, true, false, false));
        player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 20 * 60 * 10, 0, true, false, true));
        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 60 * 10, 0, true, false, true));
        spawnBeastDisplay(player);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 1.5f, .55f);
        player.getWorld().spawnParticle(Particle.REVERSE_PORTAL, player.getLocation().add(0, 1, 0), 100, .8, 1.1, .8, .08);
        player.sendTitle(ChatColor.DARK_PURPLE + "ОБЛИК ЗВЕРЯ", ChatColor.LIGHT_PURPLE + "Сердце Бездны пробудилось", 5, 35, 10);
        player.sendMessage(ChatColor.GRAY + "Нажми F, чтобы выйти из формы. ПКМ — прыжок, Shift + ПКМ — рёв.");
    }

    private ItemStack cloneItem(ItemStack item) {
        return item == null ? new ItemStack(Material.AIR) : item.clone();
    }

    private void spawnBeastDisplay(Player player) {
        ItemStack model = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = model.getItemMeta();
        meta.setCustomModelData(1007);
        model.setItemMeta(meta);
        Location modelLocation = player.getLocation().clone().add(0, 1.0, 0);
        ItemDisplay display = player.getWorld().spawn(modelLocation, ItemDisplay.class, d -> {
            d.setItemStack(model);
            d.setBillboard(Display.Billboard.FIXED);
            d.setGravity(false);
            d.setInvulnerable(true);
            d.setPersistent(false);
            d.setInterpolationDuration(2);
            d.setTransformation(new Transformation(new Vector3f(0, 0, 0),
                    new AxisAngle4f(), new Vector3f(2.0f, 2.0f, 2.0f), new AxisAngle4f()));
        });
        beastDisplays.put(player.getUniqueId(), display);
    }

    private void endBeastForm(Player player, boolean announce) {
        UUID id = player.getUniqueId();
        if (!beastForms.remove(id)) return;
        ItemDisplay display = beastDisplays.remove(id);
        if (display != null && display.isValid()) display.remove();
        ItemStack[] saved = beastEquipment.remove(id);
        if (saved != null) {
            player.getInventory().setItemInMainHand(saved[0]);
            player.getInventory().setItemInOffHand(saved[1]);
            player.getInventory().setHelmet(saved[2]);
            player.getInventory().setChestplate(saved[3]);
            player.getInventory().setLeggings(saved[4]);
            player.getInventory().setBoots(saved[5]);
        }
        Double oldScale = beastOriginalScale.remove(id);
        AttributeInstance scale = player.getAttribute(Attribute.SCALE);
        if (scale != null && oldScale != null) scale.setBaseValue(oldScale);
        player.removePotionEffect(PotionEffectType.INVISIBILITY);
        player.removePotionEffect(PotionEffectType.RESISTANCE);
        player.removePotionEffect(PotionEffectType.SPEED);
        // Fatigue effects are allowed to fade naturally for up to four seconds after leaving the form.
        PotionEffect previous = beastPreviousInvisibility.remove(id);
        if (previous != null) player.addPotionEffect(previous);
        beastStartedAt.remove(id);
        beastAbilityCooldowns.remove(id);
        if (announce && player.isOnline()) {
            player.getWorld().spawnParticle(Particle.POOF, player.getLocation().add(0, 1, 0), 35, .5, .7, .5, .04);
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, .8f);
            player.sendTitle(ChatColor.GRAY + "ФОРМА РАССЕЯЛАСЬ", ChatColor.DARK_PURPLE + "Сердце Бездны затихло", 5, 25, 10);
        }
    }

    private void useBeastAbility(Player player) {
        long now = System.currentTimeMillis();
        long ready = beastAbilityCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < ready) {
            player.sendActionBar(ChatColor.DARK_PURPLE + "Способность перезаряжается: " + ((ready - now + 999) / 1000) + "с");
            return;
        }
        if (player.isSneaking()) {
            beastAbilityCooldowns.put(player.getUniqueId(), now + 18_000L);
            Location center = player.getLocation();
            player.getWorld().playSound(center, Sound.ENTITY_RAVAGER_ROAR, 1.6f, .55f);
            player.getWorld().spawnParticle(Particle.SONIC_BOOM, center.clone().add(0, 1, 0), 1, 0, 0, 0, 0);
            player.getWorld().spawnParticle(Particle.REVERSE_PORTAL, center.clone().add(0, 1, 0), 100, 4, 1.2, 4, .08);
            for (Entity entity : player.getNearbyEntities(6, 4, 6)) {
                if (!(entity instanceof LivingEntity target) || target.getUniqueId().equals(player.getUniqueId())) continue;
                target.damage(7.0, player);
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 1));
                target.getWorld().spawnParticle(Particle.SWEEP_ATTACK, target.getLocation().add(0, 1, 0), 8, .4, .5, .4, .02);
            }
            player.sendActionBar(ChatColor.DARK_PURPLE + "Рёв Бездны");
        } else {
            beastAbilityCooldowns.put(player.getUniqueId(), now + 12_000L);
            Vector direction = player.getLocation().getDirection().normalize();
            player.setVelocity(direction.multiply(1.35).setY(.7));
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_RAVAGER_STEP, 1.2f, .7f);
            player.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, player.getLocation().add(0, 1, 0), 45, .6, .8, .6, .06);
            player.getWorld().spawnParticle(Particle.SWEEP_ATTACK, player.getLocation().add(0, .7, 0), 12, .5, .5, .5, .02);
            player.sendActionBar(ChatColor.LIGHT_PURPLE + "Прыжок Хищника");
        }
    }

    private void activateTimeDome(Player owner) {
        long cooldown = getConfig().getLong("chronomancer.dome-cooldown-seconds", 90) * 1000L;
        long now = System.currentTimeMillis();
        long ready = cooldowns.getOrDefault(owner.getUniqueId(), 0L);
        if (now < ready) {
            owner.sendActionBar(ChatColor.GOLD + "Остановка времени: " + ((ready - now + 999) / 1000) + "с");
            return;
        }
        cooldowns.put(owner.getUniqueId(), now + cooldown);
        int duration = getConfig().getInt("chronomancer.dome-duration-seconds", 12);
        double radius = 10.0;
        Location center = owner.getLocation().getBlock().getLocation().add(.5, 0, .5);
        Set<UUID> clockDisplays = new HashSet<>();
        for (int i = 0; i < 12; i++) {
            double angle = Math.PI * 2 * i / 12.0;
            Location clockLoc = center.clone().add(Math.cos(angle) * 8.5, 1.1, Math.sin(angle) * 8.5);
            ItemDisplay clock = center.getWorld().spawn(clockLoc, ItemDisplay.class, d -> {
                d.setItemStack(new ItemStack(Material.CLOCK));
                d.setBillboard(Display.Billboard.FIXED);
                d.setInvulnerable(true);
                d.setPersistent(false);
                d.setGravity(false);
                d.setTransformation(new Transformation(new Vector3f(-.35f, -.35f, 0), new AxisAngle4f(), new Vector3f(.7f), new AxisAngle4f()));
            });
            clockDisplays.add(clock.getUniqueId());
        }
        owner.getWorld().playSound(center, Sound.BLOCK_BEACON_ACTIVATE, 1.5f, .65f);
        owner.sendTitle(ChatColor.GOLD + "ОСТАНОВКА ВРЕМЕНИ", ChatColor.YELLOW + "Временной купол создан", 5, 35, 10);
        new org.bukkit.scheduler.BukkitRunnable() {
            int tick = 0;
            @Override public void run() {
                if (!owner.isOnline() || !center.getWorld().equals(owner.getWorld()) || tick >= duration * 20) {
                    for (UUID id : clockDisplays) { Entity e = Bukkit.getEntity(id); if (e != null) e.remove(); }
                    owner.getWorld().playSound(center, Sound.BLOCK_BEACON_DEACTIVATE, 1f, .8f);
                    cancel();
                    return;
                }
                for (int y = 0; y <= 8; y++) {
                    double ring = radius * Math.sqrt(Math.max(0, 1 - Math.pow(y / 8.0, 2)));
                    for (int a = 0; a < 36; a++) {
                        double angle = Math.PI * 2 * a / 36.0;
                        Location point = center.clone().add(Math.cos(angle) * ring, y, Math.sin(angle) * ring);
                        center.getWorld().spawnParticle(Particle.END_ROD, point, 1, 0, 0, 0, 0);
                        if (tick % 10 == 0) center.getWorld().spawnParticle(Particle.WAX_ON, point, 1, 0, 0, 0, 0);
                    }
                }
                for (Entity entity : center.getWorld().getNearbyEntities(center, radius, 8, radius)) {
                    if (!(entity instanceof Player target)) continue;
                    if (target.getUniqueId().equals(owner.getUniqueId())) {
                        target.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 25, 1, true, false, true));
                        target.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 25, 1, true, false, true));
                    } else {
                        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 25, 1, true, false, true));
                        target.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 25, 0, true, false, true));
                    }
                }
                tick += 5;
            }
        }.runTaskTimer(this, 0L, 5L);
    }

    @EventHandler public void onDamage(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player victim && hasChronomancer(victim)
                && Math.random() < getConfig().getDouble("chronomancer.evade-chance", 0.14)) {
            event.setCancelled(true);
            victim.getWorld().spawnParticle(Particle.END_ROD, victim.getLocation().add(0, 1, 0), 18, .45, .55, .45, .03);
            victim.getWorld().playSound(victim.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, .8f, 1.8f);
            victim.sendActionBar(ChatColor.GOLD + "Предвидение: удар уклонён");
            return;
        }
        if (!(event.getDamager() instanceof Player player)) return;
        if (isBeastForm(player)) {
            event.setDamage(event.getDamage() + 4.0);
            player.getWorld().spawnParticle(Particle.SWEEP_ATTACK, event.getEntity().getLocation().add(0, 1, 0), 10, .45, .55, .45, .02);
            player.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, event.getEntity().getLocation().add(0, 1, 0), 14, .3, .45, .3, .025);
        }
        if (isChronomancer(player.getInventory().getItemInMainHand()) && event.getEntity() instanceof LivingEntity target) {
            Map<UUID, Integer> marks = timeMarks.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>());
            int count = marks.merge(target.getUniqueId(), 1, (oldValue, one) -> Math.min(3, oldValue + 1));
            target.getWorld().spawnParticle(Particle.WAX_ON, target.getLocation().add(0, 1, 0), 10, .35, .45, .35, .02);
            if (count >= 3) {
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
                target.getWorld().spawnParticle(Particle.REVERSE_PORTAL, target.getLocation().add(0, 1, 0), 35, .5, .7, .5, .04);
                target.getWorld().playSound(target.getLocation(), Sound.BLOCK_AMETHYST_CLUSTER_BREAK, .9f, .65f);
                marks.remove(target.getUniqueId());
            }
        }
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

    // Fallback input for beast form: an empty-hand right click may be swallowed by client/plugin interaction handling.
    // Arm swing is a reliable alternate trigger while the player has both hands cleared.
    @EventHandler public void onBeastAnimation(PlayerAnimationEvent event) {
        Player player = event.getPlayer();
        if (!isBeastForm(player)) return;
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        useBeastAbility(player);
    }

    @EventHandler public void onUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        // AWP must fire from the actual left-click interaction, not the arm animation packet.
        // This keeps firing available while the player is holding the spyglass right-click scope.
        if (event.getAction() == Action.LEFT_CLICK_AIR || event.getAction() == Action.LEFT_CLICK_BLOCK) {
            if (isAwp(player.getInventory().getItemInMainHand())) {
                event.setCancelled(true);
                shootAwp(player);
            }
            return;
        }
        if (!event.getAction().isRightClick()) return;
        if (isBeastForm(player)) {
            event.setCancelled(true);
            useBeastAbility(player);
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (isAbyssHeart(held)) {
            event.setCancelled(true);
            startBeastForm(player);
            return;
        }
        if (isChronomancer(held)) {
            event.setCancelled(true);
            activateTimeDome(player);
            return;
        }
        if (!isBoundDagger(held)) return;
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
        if (isBeastForm(event.getPlayer()) || isBoundDagger(event.getItemDrop().getItemStack())) event.setCancelled(true);
    }

    @EventHandler public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (!isBeastForm(event.getPlayer())) return;
        event.setCancelled(true);
        endBeastForm(event.getPlayer(), true);
    }

    @EventHandler public void onInventoryMove(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (isBeastForm(player)) { event.setCancelled(true); return; }
        ItemStack current = event.getCurrentItem();
        if (isBoundDagger(current) && !player.getUniqueId().equals(daggerOwner(current))) event.setCancelled(true);
        if (event.getCursor() != null && isBoundDagger(event.getCursor())
                && !player.getUniqueId().equals(daggerOwner(event.getCursor()))) event.setCancelled(true);
    }

    @EventHandler public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (isBeastForm(player)) { event.setCancelled(true); return; }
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
        if (isBeastForm(player)) endBeastForm(player, false);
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

    @EventHandler public void onQuit(PlayerQuitEvent event) {
        if (isBeastForm(event.getPlayer())) endBeastForm(event.getPlayer(), false);
        hitCounts.remove(event.getPlayer().getUniqueId());
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("awp")) {
            if (!sender.hasPermission("shadowdaggers.admin")) return noPermission(sender);
            if ((args.length == 2 || args.length == 3) && args[0].equalsIgnoreCase("give")) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) { sender.sendMessage(ChatColor.RED + "Игрок должен быть онлайн."); return true; }
                int amount = 1;
                if (args.length == 3) {
                    try { amount = Integer.parseInt(args[2]); }
                    catch (NumberFormatException ex) { sender.sendMessage(ChatColor.RED + "Количество должно быть числом от 1 до 64."); return true; }
                }
                if (amount < 1 || amount > 64) { sender.sendMessage(ChatColor.RED + "Количество должно быть от 1 до 64."); return true; }
                ItemStack weapon = makeAwp();
                weapon.setAmount(amount);
                Map<Integer, ItemStack> overflow = target.getInventory().addItem(weapon);
                overflow.values().forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
                sender.sendMessage(ChatColor.GOLD + "AWP выдана игроку " + target.getName() + ".");
                return true;
            }
            sender.sendMessage(ChatColor.YELLOW + "Использование: /awp give <игрок> [количество]");
            return true;
        }
        if (command.getName().equalsIgnoreCase("abyssheart")) {
            if (!sender.hasPermission("shadowdaggers.admin")) return noPermission(sender);
            if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) { sender.sendMessage(ChatColor.RED + "Игрок должен быть онлайн."); return true; }
                target.getInventory().addItem(makeAbyssHeart());
                sender.sendMessage(ChatColor.LIGHT_PURPLE + "Сердце Бездны выдано игроку " + target.getName() + ".");
                return true;
            }
            sender.sendMessage(ChatColor.YELLOW + "/abyssheart give <player>");
            return true;
        }
        if (command.getName().equalsIgnoreCase("abyssboss")) {
            if (!sender.hasPermission("shadowboss.admin")) return noPermission(sender);
            if (args.length == 0) { sender.sendMessage(ChatColor.YELLOW + "/abyssboss setspawn|spawn|remove"); return true; }
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "setspawn" -> {
                    if (!(sender instanceof Player p)) { sender.sendMessage("Только игрок может задать точку."); return true; }
                    abyssBossHome = p.getLocation().getBlock().getLocation().add(.5, 0, .5);
                    abyssBossHome.getChunk().setForceLoaded(true);
                    getConfig().set("abyss-boss.spawn.world", abyssBossHome.getWorld().getName());
                    getConfig().set("abyss-boss.spawn.x", abyssBossHome.getX());
                    getConfig().set("abyss-boss.spawn.y", abyssBossHome.getY());
                    getConfig().set("abyss-boss.spawn.z", abyssBossHome.getZ());
                    saveConfig();
                    sender.sendMessage(ChatColor.DARK_PURPLE + "Точка Прародителя Бездны сохранена.");
                }
                case "spawn" -> {
                    if (abyssBossHome == null) { sender.sendMessage(ChatColor.RED + "Сначала /abyssboss setspawn."); return true; }
                    if (abyssBossId != null && Bukkit.getEntity(abyssBossId) != null) { sender.sendMessage(ChatColor.RED + "Прародитель уже существует."); return true; }
                    spawnAbyssBoss();
                    sender.sendMessage(ChatColor.LIGHT_PURPLE + "Прародитель Бездны пробуждён!");
                }
                case "remove" -> {
                    Entity e = abyssBossId == null ? null : Bukkit.getEntity(abyssBossId);
                    if (e != null) e.remove();
                    abyssBossId = null; removeAbyssBossDisplay();
                    if (abyssBossBar != null) { abyssBossBar.removeAll(); abyssBossBar = null; }
                    if (abyssBossTask != null) { abyssBossTask.cancel(); abyssBossTask = null; }
                    getConfig().set("abyss-boss.uuid", null); saveConfig();
                    sender.sendMessage(ChatColor.GREEN + "Прародитель Бездны удалён.");
                }
                default -> sender.sendMessage(ChatColor.YELLOW + "/abyssboss setspawn|spawn|remove");
            }
            return true;
        }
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
        if (command.getName().equalsIgnoreCase("timeboss")) {
            if (!sender.hasPermission("shadowboss.admin")) return noPermission(sender);
            if (args.length == 0) { sender.sendMessage(ChatColor.YELLOW + "/timeboss setspawn|spawn|remove"); return true; }
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "setspawn" -> {
                    if (!(sender instanceof Player p)) { sender.sendMessage("Только игрок может задать точку."); return true; }
                    timeBossHome = p.getLocation().getBlock().getLocation().add(.5, 0, .5);
                    timeBossHome.getChunk().setForceLoaded(true);
                    saveTimeBossHome(); sender.sendMessage(ChatColor.GOLD + "Точка Архивариуса сохранена.");
                }
                case "spawn" -> { if (timeBossHome == null) sender.sendMessage(ChatColor.RED + "Сначала /timeboss setspawn."); else { spawnTimeBoss(); sender.sendMessage(ChatColor.GREEN + "Архивариус призван."); } }
                case "remove" -> { Entity e = timeBossId == null ? null : Bukkit.getEntity(timeBossId); if (e != null) e.remove(); timeBossId = null; removeTimeDisplay(); if (timeBossBar != null) timeBossBar.removeAll(); if (timeBossTask != null) timeBossTask.cancel(); getConfig().set("time-boss.uuid", null); saveConfig(); }
                default -> sender.sendMessage(ChatColor.YELLOW + "/timeboss setspawn|spawn|remove");
            }
            return true;
        }
        if (command.getName().equalsIgnoreCase("shadowboss")) {
            if (!sender.hasPermission("shadowboss.admin")) return noPermission(sender);
            if (args.length == 0) { sender.sendMessage(ChatColor.YELLOW + "/shadowboss setspawn|spawn|remove|reload"); return true; }
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "setspawn" -> {
                    if (!(sender instanceof Player p)) { sender.sendMessage("Только игрок может задать точку."); return true; }
                    bossHome = p.getLocation().getBlock().getLocation().add(.5, 0, .5);
                    bossHome.getChunk().setForceLoaded(true);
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

    private void loadAbyssBossHome() {
        String worldName = getConfig().getString("abyss-boss.spawn.world");
        if (worldName == null) return;
        World world = Bukkit.getWorld(worldName);
        if (world == null) return;
        abyssBossHome = new Location(world, getConfig().getDouble("abyss-boss.spawn.x"),
                getConfig().getDouble("abyss-boss.spawn.y"), getConfig().getDouble("abyss-boss.spawn.z"));
        abyssBossHome.getChunk().setForceLoaded(true);
        String raw = getConfig().getString("abyss-boss.uuid");
        if (raw != null) try { abyssBossId = UUID.fromString(raw); } catch (IllegalArgumentException ignored) {}
        world.getChunkAt(abyssBossHome).load();
        Bukkit.getScheduler().runTaskLater(this, () -> {
            Entity current = abyssBossId == null ? null : Bukkit.getEntity(abyssBossId);
            if (current instanceof WitherSkeleton skeleton && skeleton.isValid() && !skeleton.isDead()) attachAbyssBoss(skeleton);
        }, 30L);
    }

    private void spawnAbyssBoss() {
        if (abyssBossHome == null || abyssBossHome.getWorld() == null) return;
        abyssBossHome.getChunk().setForceLoaded(true);
        WitherSkeleton boss = abyssBossHome.getWorld().spawn(abyssBossHome, WitherSkeleton.class, e -> {
            e.setCustomName(ChatColor.DARK_PURPLE + "" + ChatColor.BOLD + "Прародитель Бездны");
            e.setCustomNameVisible(true); e.setPersistent(true); e.setRemoveWhenFarAway(false);
            e.setCanPickupItems(false); e.setInvisible(true);
            e.getPersistentDataContainer().set(abyssBossTag, PersistentDataType.BYTE, (byte) 1);
            AttributeInstance hp = e.getAttribute(Attribute.MAX_HEALTH);
            double maxHealth = Math.max(1.0, Math.min(1024.0, getConfig().getDouble("abyss-boss.max-health", 1024.0)));
            if (hp != null) hp.setBaseValue(maxHealth);
            e.setHealth(maxHealth);
            AttributeInstance damage = e.getAttribute(Attribute.ATTACK_DAMAGE);
            if (damage != null) damage.setBaseValue(16.0);
            AttributeInstance speed = e.getAttribute(Attribute.MOVEMENT_SPEED);
            if (speed != null) speed.setBaseValue(.28);
            AttributeInstance scale = e.getAttribute(Attribute.SCALE);
            if (scale != null) scale.setBaseValue(1.5);
        });
        abyssBossId = boss.getUniqueId();
        abyssBossPhase = 1;
        abyssNextAbilityAt = 0L;
        getConfig().set("abyss-boss.uuid", abyssBossId.toString());
        saveConfig();
        attachAbyssBoss(boss);
    }

    private void attachAbyssBoss(WitherSkeleton boss) {
        removeAbyssBossDisplay();
        ItemStack model = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = model.getItemMeta(); meta.setCustomModelData(1008); model.setItemMeta(meta);
        ItemDisplay display = boss.getWorld().spawn(boss.getLocation(), ItemDisplay.class, d -> {
            d.setItemStack(model); d.setBillboard(Display.Billboard.FIXED); d.setGravity(false);
            d.setInvulnerable(true); d.setPersistent(false); d.setInterpolationDuration(3);
            d.setTransformation(new Transformation(new Vector3f(0, 1.25f, 0),
                    new AxisAngle4f(), new Vector3f(2.6f, 2.6f, 2.6f), new AxisAngle4f()));
        });
        abyssBossDisplayId = display.getUniqueId();
        abyssBossBar = Bukkit.createBossBar(ChatColor.DARK_PURPLE + "Прародитель Бездны", BarColor.PURPLE, BarStyle.SEGMENTED_12);
        abyssBossBar.setVisible(true);
        if (abyssBossTask != null) abyssBossTask.cancel();
        abyssBossTask = Bukkit.getScheduler().runTaskTimer(this, () -> tickAbyssBoss(boss), 1L, 5L);
    }

    private void tickAbyssBoss(WitherSkeleton boss) {
        if (!boss.isValid() || boss.isDead()) {
            removeAbyssBossDisplay();
            if (abyssBossBar != null) { abyssBossBar.removeAll(); abyssBossBar = null; }
            if (abyssBossTask != null) { abyssBossTask.cancel(); abyssBossTask = null; }
            return;
        }
        Entity visual = abyssBossDisplayId == null ? null : Bukkit.getEntity(abyssBossDisplayId);
        if (visual instanceof ItemDisplay display && display.isValid()) display.teleport(boss.getLocation());
        else attachAbyssBoss(boss);
        double max = boss.getAttribute(Attribute.MAX_HEALTH).getBaseValue();
        double hp = boss.getHealth();
        if (abyssBossBar != null) {
            abyssBossBar.setProgress(Math.max(0, Math.min(1, hp / max)));
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getWorld().equals(boss.getWorld()) && p.getLocation().distanceSquared(boss.getLocation()) < 64 * 64) abyssBossBar.addPlayer(p);
                else abyssBossBar.removePlayer(p);
            }
        }
        int phase = hp <= max * .25 ? 3 : hp <= max * .60 ? 2 : 1;
        if (phase != abyssBossPhase) {
            abyssBossPhase = phase;
            boss.getWorld().playSound(boss.getLocation(), Sound.ENTITY_WARDEN_ROAR, 2f, phase == 3 ? .5f : .75f);
            boss.getWorld().spawnParticle(Particle.REVERSE_PORTAL, boss.getLocation().add(0, 1, 0), 150, 2, 1.5, 2, .08);
            if (phase == 2) {
                boss.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 60 * 10, 0));
                boss.getWorld().strikeLightningEffect(boss.getLocation());
                boss.setCustomName(ChatColor.DARK_PURPLE + "" + ChatColor.BOLD + "Прародитель Бездны — Пробуждение");
            } else if (phase == 3) {
                boss.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 60 * 10, 1));
                boss.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 20 * 60 * 10, 1));
                boss.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, boss.getLocation().add(0, 1, 0), 180, 2, 1.5, 2, .1);
                boss.setCustomName(ChatColor.LIGHT_PURPLE + "" + ChatColor.BOLD + "Прародитель Бездны — Истинная Форма");
            }
        }
        if (abyssBossHome != null && boss.getLocation().distanceSquared(abyssBossHome) > 75 * 75) {
            boss.teleport(abyssBossHome); boss.setTarget(null);
        }
        if (boss.getTarget() == null || !boss.getTarget().isValid()) {
            Player nearest = boss.getWorld().getPlayers().stream()
                    .filter(p -> p.getLocation().distanceSquared(boss.getLocation()) < 36 * 36)
                    .min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(boss.getLocation()))).orElse(null);
            if (nearest != null) boss.setTarget(nearest);
        }
        if (System.currentTimeMillis() >= abyssNextAbilityAt && boss.getTarget() instanceof Player target) {
            abyssNextAbilityAt = System.currentTimeMillis() + (abyssBossPhase == 3 ? 6500L : 9000L);
            abyssBossAbility(boss, target, abyssBossPhase);
        }
        if (boss.getTicksLived() % 20 == 0) {
            boss.getWorld().spawnParticle(Particle.SOUL, boss.getLocation().add(0, 1, 0), 8, .8, 1, .8, .02);
        }
    }

    private void abyssBossAbility(WitherSkeleton boss, Player target, int phase) {
        int ability = new Random().nextInt(phase == 3 ? 3 : 2);
        if (ability == 0) {
            Location mark = target.getLocation().clone();
            World world = boss.getWorld();
            world.playSound(mark, Sound.ENTITY_WARDEN_SONIC_CHARGE, 1.5f, .55f);
            world.spawnParticle(Particle.DRAGON_BREATH, mark.clone().add(0, .2, 0), 70, 1.1, .15, 1.1, .025);
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (!world.equals(target.getWorld())) return;
                world.spawnParticle(Particle.EXPLOSION, mark.clone().add(0, 1, 0), 2, .3, .3, .3, .02);
                world.spawnParticle(Particle.SONIC_BOOM, mark.clone().add(0, 1, 0), 1, 0, 0, 0, 0);
                world.playSound(mark, Sound.ENTITY_GENERIC_EXPLODE, 1.8f, .6f);
                for (Player p : world.getPlayers()) if (p.getLocation().distanceSquared(mark) <= 4.5 * 4.5) {
                    p.damage(11.0, boss);
                    p.setVelocity(p.getLocation().toVector().subtract(mark.toVector()).normalize().multiply(.8).setY(.45));
                }
            }, 30L);
        } else if (ability == 1) {
            World world = boss.getWorld();
            world.playSound(boss.getLocation(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1.5f, .55f);
            for (int i = 0; i < (phase == 3 ? 5 : 3); i++) {
                Location spawn = boss.getLocation().clone().add(Math.cos(i * Math.PI * 2 / 5) * 2, 0, Math.sin(i * Math.PI * 2 / 5) * 2);
                Vex minion = world.spawn(spawn, Vex.class, v -> {
                    v.setCustomName(ChatColor.DARK_PURPLE + "Осколок Бездны");
                    v.setCustomNameVisible(false); v.setLimitedLifetime(true); v.setLimitedLifetimeTicks(20 * 18);
                    v.setTarget(target);
                    AttributeInstance damage = v.getAttribute(Attribute.ATTACK_DAMAGE);
                    if (damage != null) damage.setBaseValue(5.0);
                });
                minion.getWorld().spawnParticle(Particle.REVERSE_PORTAL, minion.getLocation(), 15, .3, .4, .3, .03);
            }
        } else {
            Location from = boss.getLocation();
            Vector leap = target.getLocation().toVector().subtract(from.toVector()).normalize().multiply(1.15).setY(.85);
            boss.setVelocity(leap);
            boss.getWorld().playSound(from, Sound.ENTITY_RAVAGER_ROAR, 1.6f, .55f);
            boss.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, from.add(0, 1, 0), 90, 1, 1, 1, .06);
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (!boss.isValid() || boss.isDead()) return;
                Location impact = boss.getLocation();
                boss.getWorld().spawnParticle(Particle.SONIC_BOOM, impact.clone().add(0, 1, 0), 1, 0, 0, 0, 0);
                boss.getWorld().spawnParticle(Particle.REVERSE_PORTAL, impact, 100, 4, .8, 4, .08);
                for (Player p : boss.getWorld().getPlayers()) if (p.getLocation().distanceSquared(impact) < 5 * 5) {
                    p.damage(9.0, boss);
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
                }
            }, 12L);
        }
    }

    private void removeAbyssBossDisplay() {
        if (abyssBossDisplayId != null) {
            Entity e = Bukkit.getEntity(abyssBossDisplayId);
            if (e != null) e.remove();
            abyssBossDisplayId = null;
        }
    }

    private void loadTimeBossHome() {
        String worldName = getConfig().getString("time-boss.spawn.world");
        if (worldName == null) return;
        World world = Bukkit.getWorld(worldName);
        if (world == null) return;
        timeBossHome = new Location(world, getConfig().getDouble("time-boss.spawn.x"),
                getConfig().getDouble("time-boss.spawn.y"), getConfig().getDouble("time-boss.spawn.z"));
        timeBossHome.getChunk().setForceLoaded(true);
        String raw = getConfig().getString("time-boss.uuid");
        if (raw != null) try { timeBossId = UUID.fromString(raw); } catch (IllegalArgumentException ignored) {}
        world.getChunkAt(timeBossHome).load();
        Bukkit.getScheduler().runTaskLater(this, () -> {
            Entity current = timeBossId == null ? null : Bukkit.getEntity(timeBossId);
            if (current instanceof WitherSkeleton skeleton && skeleton.isValid() && !skeleton.isDead()) attachTimeBoss(skeleton);
            else if (getConfig().getBoolean("time-boss.autospawn", true)) spawnTimeBoss();
        }, 30L);
    }

    private void spawnTimeBoss() {
        if (timeBossHome == null || timeBossHome.getWorld() == null) return;
        timeBossHome.getChunk().setForceLoaded(true);
        WitherSkeleton boss = timeBossHome.getWorld().spawn(timeBossHome, WitherSkeleton.class, e -> {
            e.setCustomName(ChatColor.GOLD + "" + ChatColor.BOLD + "Архивариус Последней Секунды");
            e.setCustomNameVisible(true);
            e.setPersistent(true);
            e.setRemoveWhenFarAway(false);
            e.setCanPickupItems(false);
            e.setInvisible(true);
            // Bukkit/Purpur rejects health values above 1024.
            double maxHealth = Math.max(1.0, Math.min(1024.0, getConfig().getDouble("time-boss.max-health", 1024.0)));
            AttributeInstance hp = e.getAttribute(Attribute.MAX_HEALTH);
            if (hp != null) hp.setBaseValue(maxHealth);
            e.setHealth(maxHealth);
            AttributeInstance damage = e.getAttribute(Attribute.ATTACK_DAMAGE);
            if (damage != null) damage.setBaseValue(getConfig().getDouble("time-boss.damage", 12.0));
            AttributeInstance speed = e.getAttribute(Attribute.MOVEMENT_SPEED);
            if (speed != null) speed.setBaseValue(.30);
        });
        timeBossId = boss.getUniqueId();
        getConfig().set("time-boss.uuid", timeBossId.toString());
        saveConfig();
        attachTimeBoss(boss);
    }

    private void attachTimeBoss(WitherSkeleton boss) {
        removeTimeDisplay();
        ItemDisplay display = boss.getWorld().spawn(boss.getLocation(), ItemDisplay.class, d -> {
            ItemStack model = new ItemStack(Material.NETHERITE_SWORD);
            ItemMeta meta = model.getItemMeta(); meta.setCustomModelData(1005); model.setItemMeta(meta);
            d.setItemStack(model);
            d.setBillboard(Display.Billboard.CENTER);
            d.setGravity(false);
            d.setInvulnerable(true);
            d.setPersistent(false);
            d.setTransformation(new Transformation(new Vector3f(0, 1.0f, 0),
                    new AxisAngle4f(), new Vector3f(2.0f, 2.0f, 2.0f), new AxisAngle4f()));
        });
        timeDisplayId = display.getUniqueId();
        timeBossBar = Bukkit.createBossBar(ChatColor.GOLD + "Архивариус Последней Секунды", BarColor.YELLOW, BarStyle.SEGMENTED_10);
        timeBossBar.setVisible(true);
        if (timeBossTask != null) timeBossTask.cancel();
        timeBossTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            Entity raw = timeBossId == null ? null : Bukkit.getEntity(timeBossId);
            if (!(raw instanceof WitherSkeleton active) || !active.isValid() || active.isDead()) {
                removeTimeDisplay();
                if (timeBossBar != null) { timeBossBar.removeAll(); timeBossBar = null; }
                if (timeBossTask != null) { timeBossTask.cancel(); timeBossTask = null; }
                return;
            }
            Entity visual = timeDisplayId == null ? null : Bukkit.getEntity(timeDisplayId);
            if (visual instanceof ItemDisplay itemDisplay && itemDisplay.isValid()) itemDisplay.teleport(active.getLocation());
            else attachTimeBoss(active);
            double max = active.getAttribute(Attribute.MAX_HEALTH).getBaseValue();
            timeBossBar.setProgress(Math.max(0, Math.min(1, active.getHealth() / max)));
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getWorld().equals(active.getWorld()) && p.getLocation().distanceSquared(active.getLocation()) < 50 * 50) timeBossBar.addPlayer(p);
                else timeBossBar.removePlayer(p);
            }
            if (active.getHealth() < max * .5 && active.getTicksLived() % 100 < 5) {
                active.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 120, 1));
                active.getWorld().spawnParticle(Particle.WAX_ON, active.getLocation().add(0, 1, 0), 45, 1, 1, 1, .05);
            }
            if (active.getTicksLived() % 100 == 0) {
                for (Player p : active.getWorld().getPlayers()) {
                    if (p.getLocation().distanceSquared(active.getLocation()) < 14 * 14) {
                        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 1));
                        p.getWorld().spawnParticle(Particle.REVERSE_PORTAL, p.getLocation().add(0, 1, 0), 15, .4, .5, .4, .03);
                    }
                }
            }
        }, 1L, 5L);
    }

    private void removeTimeDisplay() {
        if (timeDisplayId != null) { Entity e = Bukkit.getEntity(timeDisplayId); if (e != null) e.remove(); timeDisplayId = null; }
    }

    private void saveTimeBossHome() {
        getConfig().set("time-boss.spawn.world", timeBossHome.getWorld().getName());
        getConfig().set("time-boss.spawn.x", timeBossHome.getX());
        getConfig().set("time-boss.spawn.y", timeBossHome.getY());
        getConfig().set("time-boss.spawn.z", timeBossHome.getZ());
        saveConfig();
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
        bossHome.getChunk().setForceLoaded(true);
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
        bossHome.getChunk().setForceLoaded(true);
        WitherSkeleton boss = bossHome.getWorld().spawn(bossHome, WitherSkeleton.class, entity -> {
            entity.setCustomName(ChatColor.DARK_PURPLE + "" + ChatColor.BOLD + "Повелитель Бездны");
            entity.setCustomNameVisible(true); entity.setRemoveWhenFarAway(false); entity.setPersistent(true);
            entity.setCanPickupItems(false);
            double maxHealth = Math.max(1.0, Math.min(1024.0, getConfig().getDouble("boss.max-health", 800.0)));
            AttributeInstance max = entity.getAttribute(Attribute.MAX_HEALTH);
            if (max != null) max.setBaseValue(maxHealth);
            entity.setHealth(maxHealth);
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
            d.setTransformation(new Transformation(new Vector3f(0, 1.0f, 0), new AxisAngle4f(),
                    new Vector3f(1.9f, 1.9f, 1.9f), new AxisAngle4f()));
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
                    d.setTransformation(new Transformation(new Vector3f(0, 1.0f, 0), new AxisAngle4f(), new Vector3f(1.9f), new AxisAngle4f()));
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
        if (abyssBossId != null && event.getEntity().getUniqueId().equals(abyssBossId)) {
            removeAbyssBossDisplay();
            if (abyssBossBar != null) { abyssBossBar.removeAll(); abyssBossBar = null; }
            if (abyssBossTask != null) { abyssBossTask.cancel(); abyssBossTask = null; }
            event.getDrops().clear(); event.setDroppedExp(0);
            if (event.getEntity().getKiller() instanceof Player killer) {
                event.getEntity().getWorld().dropItemNaturally(event.getEntity().getLocation(), makeAbyssHeart());
                killer.sendMessage(ChatColor.LIGHT_PURPLE + "Прародитель пал! Ты получил Сердце Бездны.");
            } else {
                event.getEntity().getWorld().dropItemNaturally(event.getEntity().getLocation(), makeAbyssHeart());
            }
            event.getEntity().getWorld().playSound(event.getEntity().getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 2f, .55f);
            event.getEntity().getWorld().spawnParticle(Particle.REVERSE_PORTAL, event.getEntity().getLocation().add(0, 1, 0), 180, 2, 2, 2, .1);
            abyssBossId = null; getConfig().set("abyss-boss.uuid", null); saveConfig();
            return;
        }
        if (timeBossId != null && event.getEntity().getUniqueId().equals(timeBossId)) {
            removeTimeDisplay();
            if (timeBossBar != null) { timeBossBar.removeAll(); timeBossBar = null; }
            event.getDrops().clear(); event.setDroppedExp(0);
            event.getEntity().getWorld().dropItemNaturally(event.getEntity().getLocation(), makeChronomancerSword());
            event.getEntity().getWorld().playSound(event.getEntity().getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 2f, .75f);
            event.getEntity().getWorld().spawnParticle(Particle.END_ROD, event.getEntity().getLocation().add(0, 1, 0), 100, 1, 1, 1, .08);
            timeBossId = null; getConfig().set("time-boss.uuid", null); saveConfig();
            return;
        }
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

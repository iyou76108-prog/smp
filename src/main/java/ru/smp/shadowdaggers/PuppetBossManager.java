package ru.smp.shadowdaggers;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.boss.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.*;

public final class PuppetBossManager implements Listener, CommandExecutor {
    private final JavaPlugin plugin;
    private final NamespacedKey bossTag, minionTag, weaponTag;
    private UUID bossId, displayId;
    private Location home;
    private BossBar bar;
    private BukkitTask ticker;
    private long nextAbility;
    private int phase = 1;
    private final Map<UUID, Long> abilityCooldown = new HashMap<>();
    private final Map<UUID, Long> ultimateCooldown = new HashMap<>();
    private final Map<UUID, Long> puppetDuelUntil = new HashMap<>();

    public PuppetBossManager(JavaPlugin plugin) {
        this.plugin = plugin;
        bossTag = new NamespacedKey(plugin, "puppeteer_boss");
        minionTag = new NamespacedKey(plugin, "puppeteer_minion");
        weaponTag = new NamespacedKey(plugin, "puppeteer_threads");
    }

    public void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        PluginCommand command = plugin.getCommand("puppetboss");
        if (command != null) command.setExecutor(this);
        loadHome();
        if (home != null) Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Entity existing = bossId == null ? null : Bukkit.getEntity(bossId);
            if (existing instanceof WitherSkeleton w && w.isValid() && !w.isDead()) attach(w);
            else spawn();
        }, 40L);
    }

    public void shutdown() {
        if (ticker != null) ticker.cancel();
        if (bar != null) bar.removeAll();
        removeDisplay();
    }

    private void loadHome() {
        String world = plugin.getConfig().getString("puppet-boss.world");
        if (world == null) return;
        World w = Bukkit.getWorld(world);
        if (w == null) return;
        home = new Location(w, plugin.getConfig().getDouble("puppet-boss.x"),
                plugin.getConfig().getDouble("puppet-boss.y"), plugin.getConfig().getDouble("puppet-boss.z"),
                (float) plugin.getConfig().getDouble("puppet-boss.yaw"),
                (float) plugin.getConfig().getDouble("puppet-boss.pitch"));
        String raw = plugin.getConfig().getString("puppet-boss.uuid");
        try { bossId = raw == null ? null : UUID.fromString(raw); } catch (IllegalArgumentException ignored) { bossId = null; }
    }

    private void saveHome() {
        if (home == null) return;
        plugin.getConfig().set("puppet-boss.world", home.getWorld().getName());
        plugin.getConfig().set("puppet-boss.x", home.getX());
        plugin.getConfig().set("puppet-boss.y", home.getY());
        plugin.getConfig().set("puppet-boss.z", home.getZ());
        plugin.getConfig().set("puppet-boss.yaw", home.getYaw());
        plugin.getConfig().set("puppet-boss.pitch", home.getPitch());
        plugin.getConfig().set("puppet-boss.uuid", bossId == null ? null : bossId.toString());
        plugin.saveConfig();
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("shadowboss.admin")) { sender.sendMessage(ChatColor.RED + "Нет прав."); return true; }
        if (args.length == 0) {
            sender.sendMessage(ChatColor.LIGHT_PURPLE + "/puppetboss <setspawn|spawn|remove>");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "setspawn" -> {
                if (!(sender instanceof Player p)) { sender.sendMessage("Только игрок может задать точку."); return true; }
                home = p.getLocation().clone(); saveHome();
                sender.sendMessage(ChatColor.LIGHT_PURPLE + "Точка спектакля сохранена.");
            }
            case "spawn" -> {
                if (home == null && sender instanceof Player p) { home = p.getLocation().clone(); saveHome(); }
                if (home == null) { sender.sendMessage(ChatColor.RED + "Сначала /puppetboss setspawn"); return true; }
                spawn(); sender.sendMessage(ChatColor.LIGHT_PURPLE + "Последний спектакль начинается...");
            }
            case "remove" -> { removeBoss(); sender.sendMessage(ChatColor.GRAY + "Кукловод удалён."); }
            default -> sender.sendMessage(ChatColor.RED + "Использование: /puppetboss <setspawn|spawn|remove>");
        }
        return true;
    }

    private void spawn() {
        if (home == null || home.getWorld() == null) return;
        Entity old = bossId == null ? null : Bukkit.getEntity(bossId);
        if (old != null) old.remove();
        removeDisplay();
        WitherSkeleton boss = home.getWorld().spawn(home, WitherSkeleton.class, e -> {
            e.setCustomName(ChatColor.DARK_RED + "" + ChatColor.BOLD + "МАРИОНЕТЧИК");
            e.setCustomNameVisible(true);
            e.setPersistent(true);
            e.setRemoveWhenFarAway(false);
            e.setCanPickupItems(false);
            e.setSilent(false);
            e.getPersistentDataContainer().set(bossTag, PersistentDataType.BYTE, (byte) 1);
            e.getAttribute(Attribute.MAX_HEALTH).setBaseValue(2400.0);
            e.setHealth(2400.0);
            e.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(18.0);
            e.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(.31);
            e.getAttribute(Attribute.KNOCKBACK_RESISTANCE).setBaseValue(.8);
            e.getAttribute(Attribute.SCALE).setBaseValue(1.35);
            e.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, Integer.MAX_VALUE, 0, true, false));
        });
        bossId = boss.getUniqueId();
        phase = 1;
        saveHome();
        attach(boss);
        boss.getWorld().playSound(boss.getLocation(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 2f, .55f);
        boss.getWorld().spawnParticle(Particle.SOUL, boss.getLocation().add(0, 1, 0), 120, 1.5, 1.5, 1.5, .04);
    }

    private void attach(WitherSkeleton boss) {
        if (ticker != null) ticker.cancel();
        removeDisplay();
        spawnDisplay(boss);
        if (bar != null) bar.removeAll();
        bar = Bukkit.createBossBar(ChatColor.DARK_RED + "" + ChatColor.BOLD + "МАРИОНЕТЧИК — ХОЗЯИН ПОСЛЕДНЕГО СПЕКТАКЛЯ",
                BarColor.RED, BarStyle.SEGMENTED_10);
        bar.setVisible(true);
        nextAbility = System.currentTimeMillis() + 3500;
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, () -> tickBoss(), 1L, 5L);
    }

    private void spawnDisplay(WitherSkeleton boss) {
        ItemStack model = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = model.getItemMeta(); meta.setCustomModelData(1009); model.setItemMeta(meta);
        ItemDisplay display = boss.getWorld().spawn(boss.getLocation(), ItemDisplay.class, d -> {
            d.setItemStack(model); d.setBillboard(Display.Billboard.FIXED); d.setGravity(false);
            d.setInvulnerable(true); d.setPersistent(false); d.setInterpolationDuration(3);
            d.setTransformation(new org.bukkit.util.Transformation(
                    new org.joml.Vector3f(-.35f, -.15f, -.35f), new org.joml.AxisAngle4f(),
                    new org.joml.Vector3f(2.4f, 2.4f, 2.4f), new org.joml.AxisAngle4f()));
        });
        displayId = display.getUniqueId();
    }

    private void tickBoss() {
        Entity raw = bossId == null ? null : Bukkit.getEntity(bossId);
        if (!(raw instanceof WitherSkeleton boss) || !boss.isValid() || boss.isDead()) {
            removeDisplay();
            if (bar != null) { bar.removeAll(); bar = null; }
            if (ticker != null) { ticker.cancel(); ticker = null; }
            return;
        }
        Entity visual = displayId == null ? null : Bukkit.getEntity(displayId);
        if (visual instanceof ItemDisplay d && d.isValid()) d.teleport(boss.getLocation().add(0, .35, 0));
        else spawnDisplay(boss);

        double ratio = boss.getHealth() / boss.getAttribute(Attribute.MAX_HEALTH).getBaseValue();
        int newPhase = ratio <= .15 ? 4 : ratio <= .40 ? 3 : ratio <= .70 ? 2 : 1;
        if (newPhase != phase) enterPhase(boss, newPhase);
        if (bar != null) {
            bar.setProgress(Math.max(0, Math.min(1, ratio)));
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getWorld().equals(boss.getWorld()) && p.getLocation().distanceSquared(boss.getLocation()) < 64 * 64) bar.addPlayer(p);
                else bar.removePlayer(p);
            }
        }
        for (Player p : boss.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(boss.getLocation()) <= 18 * 18) {
                drawThread(boss.getLocation().add(0, 1.6, 0), p.getLocation().add(0, 1, 0));
            }
        }
        long now = System.currentTimeMillis();
        if (now >= nextAbility) {
            useBossAbility(boss);
            nextAbility = now + (phase == 4 ? 3800 : phase == 3 ? 4700 : 5600);
        }
        for (UUID id : new HashSet<>(puppetDuelUntil.keySet())) {
            if (puppetDuelUntil.get(id) <= now) puppetDuelUntil.remove(id);
        }
    }

    private void enterPhase(WitherSkeleton boss, int next) {
        phase = next;
        boss.getWorld().playSound(boss.getLocation(), Sound.ENTITY_WITHER_SPAWN, 1.8f, .65f);
        boss.getWorld().spawnParticle(Particle.DRAGON_BREATH, boss.getLocation().add(0, 1, 0), 130, 2, 1.5, 2, .08);
        boss.setCustomName(ChatColor.DARK_RED + "" + ChatColor.BOLD + switch (next) {
            case 2 -> "МАРИОНЕТЧИК — ВТОРОЙ АКТ";
            case 3 -> "МАРИОНЕТЧИК — БЕЗУМИЕ";
            default -> "МАРИОНЕТЧИК — ПОСЛЕДНИЙ СПЕКТАКЛЬ";
        });
        boss.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, Integer.MAX_VALUE, next >= 3 ? 2 : 1, true, false));
        boss.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, Integer.MAX_VALUE, next >= 3 ? 1 : 0, true, false));
        for (Player p : boss.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(boss.getLocation()) < 36 * 36) {
                p.sendTitle(ChatColor.DARK_RED + "АКТ " + next, ChatColor.GRAY + "Кукловод меняет правила спектакля", 5, 35, 10);
            }
        }
        if (next == 4) {
            for (int i = 0; i < 4; i++) summonMarionette(boss, null);
        }
    }

    private void useBossAbility(WitherSkeleton boss) {
        List<Player> players = boss.getWorld().getPlayers().stream()
                .filter(p -> !p.isDead() && p.getGameMode() == GameMode.SURVIVAL && p.getLocation().distanceSquared(boss.getLocation()) <= 24 * 24)
                .toList();
        if (players.isEmpty()) return;
        Player target = players.get(new Random().nextInt(players.size()));
        int attack = new Random().nextInt(phase >= 3 ? 6 : 4);
        Location at = target.getLocation().clone();
        if (attack == 0) {
            target.setVelocity(boss.getLocation().toVector().subtract(target.getLocation().toVector()).normalize().multiply(1.55).setY(.42));
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 2, true, false));
            target.getWorld().playSound(at, Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1.5f, .5f);
            target.sendActionBar(ChatColor.RED + "Нити Кукловода тянут тебя!");
        } else if (attack == 1) {
            target.getWorld().spawnParticle(Particle.DRAGON_BREATH, at, 70, 1.2, .2, 1.2, .03);
            target.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.3f, .65f);
            for (Player p : players) if (p.getLocation().distanceSquared(at) <= 4.5 * 4.5) {
                p.damage(phase == 4 ? 13 : 9, boss);
                p.setVelocity(p.getVelocity().add(new Vector(0, .8, 0)));
            }
        } else if (attack == 2) {
            int count = phase >= 3 ? 4 : 2;
            for (int i = 0; i < count; i++) summonMarionette(boss, target);
            boss.getWorld().playSound(boss.getLocation(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1.4f, .7f);
        } else if (attack == 3) {
            for (Player p : players) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 65, 0, true, false));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 65, 1, true, false));
                p.getWorld().spawnParticle(Particle.CRIT, p.getLocation().add(0, 1, 0), 24, .45, .6, .45, .03);
            }
            target.sendTitle(ChatColor.RED + "ПОДМЕНА", ChatColor.GRAY + "Настоящий Кукловод уже рядом...", 0, 25, 5);
        } else if (attack == 4) {
            List<Player> pair = new ArrayList<>(players);
            if (pair.size() >= 2) {
                Player a = pair.get(0), b = pair.get(1);
                puppetDuelUntil.put(a.getUniqueId(), System.currentTimeMillis() + 4500);
                puppetDuelUntil.put(b.getUniqueId(), System.currentTimeMillis() + 4500);
                a.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 90, 0, true, false));
                b.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 90, 0, true, false));
                a.setVelocity(b.getLocation().toVector().subtract(a.getLocation().toVector()).normalize().multiply(.8));
                b.setVelocity(a.getLocation().toVector().subtract(b.getLocation().toVector()).normalize().multiply(.8));
                a.sendTitle(ChatColor.DARK_RED + "ЧУЖАЯ ВОЛЯ", ChatColor.GRAY + "Нити заставляют вас сражаться!", 0, 35, 5);
                b.sendTitle(ChatColor.DARK_RED + "ЧУЖАЯ ВОЛЯ", ChatColor.GRAY + "Нити заставляют вас сражаться!", 0, 35, 5);
                for (int pulse = 0; pulse < 3; pulse++) {
                    final int delay = 10 + pulse * 20;
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (!a.isOnline() || !b.isOnline()
                                || !Objects.equals(puppetDuelUntil.get(a.getUniqueId()), puppetDuelUntil.get(b.getUniqueId()))) return;
                        a.damage(3.0, b); b.damage(3.0, a);
                        drawThread(a.getLocation().add(0, 1, 0), b.getLocation().add(0, 1, 0));
                    }, delay);
                }
            } else {
                target.damage(phase == 4 ? 12 : 8, boss);
                target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 100, 1));
            }
        } else {
            for (Player p : players) {
                Location mark = p.getLocation().clone();
                p.sendTitle(ChatColor.RED + "КРАСНАЯ СЦЕНА", ChatColor.GRAY + "Уйди с отмеченного места!", 0, 18, 3);
                p.getWorld().spawnParticle(Particle.DUST, mark.clone().add(0, .15, 0), 55, 1.35, .05, 1.35, 0,
                        new Particle.DustOptions(Color.fromRGB(210, 8, 35), 2.2f));
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!p.isOnline() || !p.getWorld().equals(mark.getWorld())) return;
                    p.getWorld().spawnParticle(Particle.EXPLOSION, mark, 2, .5, .2, .5, .02);
                    p.getWorld().playSound(mark, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, .55f);
                    if (p.getLocation().distanceSquared(mark) <= 2.7 * 2.7) {
                        p.damage(phase == 4 ? 15 : 11, boss);
                        p.setVelocity(new Vector(0, .9, 0));
                    }
                }, 24L);
            }
        }
    }

    private void summonMarionette(WitherSkeleton boss, Player target) {
        Location loc = boss.getLocation().clone().add((Math.random() - .5) * 5, 0, (Math.random() - .5) * 5);
        Husk minion = boss.getWorld().spawn(loc, Husk.class, h -> {
            h.setCustomName(ChatColor.RED + "Марионетка");
            h.setCustomNameVisible(true);
            h.setPersistent(false);
            h.setCanPickupItems(false);
            h.getPersistentDataContainer().set(minionTag, PersistentDataType.BYTE, (byte) 1);
            h.getAttribute(Attribute.MAX_HEALTH).setBaseValue(45);
            h.setHealth(45);
            h.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(8);
            h.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 20 * 60, 0));
        });
        if (target != null && target.isOnline()) minion.setTarget(target);
        else {
            Player nearest = boss.getWorld().getPlayers().stream().min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(loc))).orElse(null);
            if (nearest != null) minion.setTarget(nearest);
        }
    }

    private void drawThread(Location from, Location to) {
        if (from.getWorld() == null || !from.getWorld().equals(to.getWorld())) return;
        Vector delta = to.toVector().subtract(from.toVector());
        double length = delta.length();
        if (length < .1) return;
        Vector step = delta.normalize().multiply(.45);
        Location point = from.clone();
        for (double d = 0; d < length; d += .45) {
            from.getWorld().spawnParticle(Particle.DUST, point, 1, 0, 0, 0, 0,
                    new Particle.DustOptions(Color.fromRGB(190, 12, 35), 1.25f));
            point.add(step);
        }
    }

    private ItemStack makeThreads() {
        ItemStack item = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.DARK_RED + "" + ChatColor.BOLD + "Нити Кукловода");
        meta.setLore(List.of(ChatColor.RED + "Легендарный артефакт контроля",
                ChatColor.GRAY + "ПКМ: Нить контроля — притянуть врага",
                ChatColor.GRAY + "Shift + ПКМ: Марионетка — призвать слуг",
                ChatColor.GRAY + "Пассивно: Обратный удар",
                ChatColor.DARK_RED + "Ульта: Кукольный театр"));
        meta.setCustomModelData(1010);
        meta.setUnbreakable(true);
        meta.getPersistentDataContainer().set(weaponTag, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isThreads(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(weaponTag, PersistentDataType.BYTE);
    }

    @EventHandler public void onUltimate(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!isThreads(player.getInventory().getItemInMainHand())) return;
        event.setCancelled(true);
        long now = System.currentTimeMillis();
        long ready = ultimateCooldown.getOrDefault(player.getUniqueId(), 0L);
        if (now < ready) {
            player.sendActionBar(ChatColor.RED + "Кукольный театр восстановится через " + ((ready - now + 999) / 1000) + "с");
            return;
        }
        ultimateCooldown.put(player.getUniqueId(), now + 60_000L);
        List<LivingEntity> caught = player.getNearbyEntities(9, 6, 9).stream()
                .filter(e -> e instanceof LivingEntity && e != player && !e.isDead())
                .map(e -> (LivingEntity) e)
                .filter(e -> !(e instanceof Player p) || p.getGameMode() == GameMode.SURVIVAL)
                .toList();
        player.sendTitle(ChatColor.DARK_RED + "КУКОЛЬНЫЙ ТЕАТР", ChatColor.RED + "Все нити ведут ко мне", 5, 35, 10);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_EVOKER_CAST_SPELL, 2f, .45f);
        player.getWorld().spawnParticle(Particle.DRAGON_BREATH, player.getLocation().add(0, 1, 0), 130, 4, 1.5, 4, .08);
        for (LivingEntity target : caught) {
            target.setVelocity(new Vector(0, 1.05, 0));
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 35, 4, true, false));
            drawThread(player.getLocation().add(0, 1.5, 0), target.getLocation().add(0, 1, 0));
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (LivingEntity target : caught) {
                if (!target.isValid() || target.isDead() || !target.getWorld().equals(player.getWorld())) continue;
                target.damage(14.0, player);
                target.setVelocity(new Vector(0, -1.65, 0));
                target.getWorld().spawnParticle(Particle.EXPLOSION, target.getLocation(), 2, .5, .3, .5, .02);
            }
        }, 22L);
        player.sendActionBar(ChatColor.DARK_RED + "Кукольный театр — 60 сек.");
    }

    @EventHandler public void onUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !isThreads(event.getItem())) return;
        if (event.getAction().isLeftClick()) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        long now = System.currentTimeMillis();
        long ready = abilityCooldown.getOrDefault(player.getUniqueId(), 0L);
        if (now < ready) {
            player.sendActionBar(ChatColor.RED + "Нити восстановятся через " + ((ready - now + 999) / 1000) + "с");
            return;
        }
        if (player.isSneaking()) {
            abilityCooldown.put(player.getUniqueId(), now + 22_000);
            for (int i = 0; i < 3; i++) {
                Husk puppet = player.getWorld().spawn(player.getLocation().add((Math.random() - .5) * 2, 0, (Math.random() - .5) * 2), Husk.class);
                puppet.setCustomName(ChatColor.RED + "Твоя марионетка");
                puppet.setCustomNameVisible(true);
                puppet.setPersistent(false);
                puppet.getAttribute(Attribute.MAX_HEALTH).setBaseValue(55);
                puppet.setHealth(55);
                puppet.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(10);
                LivingEntity target = findTarget(player, 16);
                if (target instanceof Mob mob) mob.setTarget(player);
                else if (target != null) puppet.setTarget(target);
                puppet.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 12, 1));
            }
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_EVOKER_CAST_SPELL, 1.5f, .65f);
            player.sendActionBar(ChatColor.DARK_RED + "Марионетки подчиняются твоей воле");
        } else {
            abilityCooldown.put(player.getUniqueId(), now + 9_000);
            LivingEntity target = findTarget(player, 22);
            if (target == null) { player.sendActionBar(ChatColor.RED + "Нет цели в прицеле"); return; }
            Vector pull = player.getLocation().toVector().subtract(target.getLocation().toVector()).normalize();
            target.setVelocity(pull.multiply(1.7).setY(.35));
            target.damage(7.0, player);
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 1));
            drawThread(player.getEyeLocation(), target.getEyeLocation());
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1.4f, .6f);
            player.sendActionBar(ChatColor.RED + "НИТЬ КОНТРОЛЯ");
        }
    }

    private LivingEntity findTarget(Player player, double range) {
        for (Entity entity : player.getNearbyEntities(range, range, range)) {
            if (!(entity instanceof LivingEntity living) || living == player || living.isDead()) continue;
            if (living instanceof Player other && (other.getGameMode() != GameMode.SURVIVAL || other.equals(player))) continue;
            Vector to = living.getEyeLocation().toVector().subtract(player.getEyeLocation().toVector()).normalize();
            if (to.dot(player.getEyeLocation().getDirection()) > .94) return living;
        }
        return null;
    }

    @EventHandler public void onDamage(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player victim && isThreads(victim.getInventory().getItemInMainHand())
                && victim.getCooldown(Material.NETHERITE_SWORD) == 0) {
            if (Math.random() < .22) {
                event.setDamage(event.getDamage() * .35);
                if (event.getDamager() instanceof LivingEntity attacker) attacker.damage(event.getDamage() * .65, victim);
                victim.getWorld().spawnParticle(Particle.DUST, victim.getLocation().add(0, 1, 0), 45, .5, .7, .5, 0,
                        new Particle.DustOptions(Color.RED, 1.6f));
            }
        }
    }

    @EventHandler public void onBossDeath(EntityDeathEvent event) {
        if (bossId == null || !event.getEntity().getUniqueId().equals(bossId)) return;
        event.getDrops().clear(); event.setDroppedExp(0);
        event.getEntity().getWorld().dropItemNaturally(event.getEntity().getLocation(), makeThreads());
        event.getEntity().getWorld().playSound(event.getEntity().getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 2f, .55f);
        event.getEntity().getWorld().spawnParticle(Particle.DRAGON_BREATH, event.getEntity().getLocation().add(0, 1, 0), 180, 2, 2, 2, .08);
        bossId = null;
        plugin.getConfig().set("puppet-boss.uuid", null); plugin.saveConfig();
        if (bar != null) { bar.removeAll(); bar = null; }
        removeDisplay();
        if (ticker != null) { ticker.cancel(); ticker = null; }
    }

    private void removeDisplay() {
        if (displayId == null) return;
        Entity display = Bukkit.getEntity(displayId);
        if (display != null) display.remove();
        displayId = null;
    }

    private void removeBoss() {
        Entity boss = bossId == null ? null : Bukkit.getEntity(bossId);
        if (boss != null) boss.remove();
        bossId = null;
        plugin.getConfig().set("puppet-boss.uuid", null); plugin.saveConfig();
        removeDisplay();
        if (bar != null) { bar.removeAll(); bar = null; }
        if (ticker != null) { ticker.cancel(); ticker = null; }
    }
}

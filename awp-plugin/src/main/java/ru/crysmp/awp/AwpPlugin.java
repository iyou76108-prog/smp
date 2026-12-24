package ru.crysmp.awp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.bukkit.FluidCollisionMode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class AwpPlugin extends JavaPlugin implements Listener, TabCompleter {
    private NamespacedKey weaponKey;
    private NamespacedKey ammoKey;
    private NamespacedKey modelKey;
    private final Map<UUID, Long> nextShotAt = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> reloadTasks = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        weaponKey = new NamespacedKey(this, "awp");
        ammoKey = new NamespacedKey(this, "ammo");
        modelKey = new NamespacedKey("crysmp", "awp");
        Bukkit.getPluginManager().registerEvents(this, this);
        PluginCommand command = getCommand("awp");
        if (command != null) {
            command.setExecutor(this::onCommand);
            command.setTabCompleter(this);
        }
        prepareResourcePack();
        installModelEngineBlueprint();
        getLogger().info("CrySMP AWP включён. Модель и resource pack подготовлены.");
    }

    @Override
    public void onDisable() {
        for (Integer taskId : reloadTasks.values()) Bukkit.getScheduler().cancelTask(taskId);
        reloadTasks.clear();
    }

    private void prepareResourcePack() {
        try {
            Path root = getDataFolder().toPath().resolve("resourcepack");
            writeResource("resourcepack/pack.mcmeta", root.resolve("pack.mcmeta"));
            writeResource("resourcepack/assets/crysmp/items/awp.json", root.resolve("assets/crysmp/items/awp.json"));
            writeResource("resourcepack/assets/crysmp/models/item/awp.json", root.resolve("assets/crysmp/models/item/awp.json"));
            writeResource("resourcepack/assets/crysmp/textures/item/awp.png", root.resolve("assets/crysmp/textures/item/awp.png"));
            Path zip = getDataFolder().toPath().resolve("AWP-ResourcePack-1.21.11.zip");
            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip));
                 var files = Files.walk(root)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String entry = root.relativize(file).toString().replace('\\', '/');
                    out.putNextEntry(new ZipEntry(entry));
                    Files.copy(file, out);
                    out.closeEntry();
                }
            }
            getLogger().info("Resource pack создан: " + zip.toAbsolutePath());
        } catch (IOException ex) {
            getLogger().severe("Не удалось собрать AWP resource pack: " + ex.getMessage());
        }
    }

    private void writeResource(String resource, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        try (InputStream in = getResource(resource)) {
            if (in == null) throw new IOException("В JAR отсутствует ресурс " + resource);
            Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void installModelEngineBlueprint() {
        if (!Bukkit.getPluginManager().isPluginEnabled("ModelEngine")) {
            getLogger().info("ModelEngine не найден — AWP всё равно работает через собственную item-модель.");
            return;
        }
        Path blueprints = getDataFolder().toPath().getParent().resolve("ModelEngine/blueprints");
        Path target = blueprints.resolve("awp_olive_drab.bbmodel");
        try {
            Files.createDirectories(blueprints);
            try (InputStream in = getResource("awp_olive_drab.bbmodel")) {
                if (in == null) throw new IOException("В JAR отсутствует awp_olive_drab.bbmodel");
                Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            getLogger().info("Модель скопирована в " + target + ". Выполни /meg reload models.");
        } catch (IOException ex) {
            getLogger().warning("Не удалось установить blueprint ModelEngine: " + ex.getMessage());
        }
    }

    private boolean isAwp(ItemStack item) {
        if (item == null || item.getType() != Material.SPYGLASS || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(weaponKey, PersistentDataType.BYTE);
    }

    private int getAmmo(ItemStack item) {
        if (!isAwp(item)) return 0;
        return item.getItemMeta().getPersistentDataContainer().getOrDefault(ammoKey, PersistentDataType.INTEGER, getMagazineSize());
    }

    private void setAmmo(ItemStack item, int ammo) {
        if (!isAwp(item)) return;
        ItemMeta meta = item.getItemMeta();
        int safeAmmo = Math.max(0, Math.min(getMagazineSize(), ammo));
        meta.getPersistentDataContainer().set(ammoKey, PersistentDataType.INTEGER, safeAmmo);
        meta.lore(List.of(
                Component.text("Магазин: ", NamedTextColor.GRAY).append(Component.text(safeAmmo + "/" + getMagazineSize(), NamedTextColor.GREEN)),
                Component.text("ЛКМ — выстрел  •  ПКМ — прицел", NamedTextColor.DARK_GRAY),
                Component.text("Shift + ПКМ — перезарядка", NamedTextColor.DARK_GRAY)
        ));
        item.setItemMeta(meta);
    }

    private int getMagazineSize() {
        return Math.max(1, getConfig().getInt("weapon.magazine-size", 5));
    }

    private ItemStack createAwp() {
        ItemStack item = new ItemStack(Material.SPYGLASS);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("AWP", NamedTextColor.GREEN, TextDecoration.BOLD)
                .append(Component.text(" | Olive Drab", NamedTextColor.GRAY))
                .decoration(TextDecoration.ITALIC, false));
        meta.setItemModel(modelKey);
        meta.getPersistentDataContainer().set(weaponKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        setAmmo(item, getMagazineSize());
        return item;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (!isAwp(item) || event.getHand() == null || event.getHand().name().equals("OFF_HAND")) return;

        Action action = event.getAction();
        if (action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK) {
            event.setCancelled(true);
            shoot(player, item);
            return;
        }
        if ((action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK) && player.isSneaking()) {
            event.setCancelled(true);
            startReload(player);
        }
        // Обычный ПКМ намеренно не отменяем: SPYGLASS даёт нативный оптический зум.
    }

    private void shoot(Player shooter, ItemStack item) {
        long now = System.currentTimeMillis();
        long allowed = nextShotAt.getOrDefault(shooter.getUniqueId(), 0L);
        if (now < allowed) return;
        if (reloadTasks.containsKey(shooter.getUniqueId())) {
            shooter.sendActionBar(Component.text("Перезарядка...", NamedTextColor.YELLOW));
            return;
        }

        int ammo = getAmmo(item);
        if (ammo <= 0) {
            shooter.sendActionBar(Component.text("Нет патронов — Shift + ПКМ для перезарядки", NamedTextColor.RED));
            shooter.playSound(shooter.getLocation(), Sound.BLOCK_DISPENSER_FAIL, 0.7f, 0.8f);
            return;
        }

        nextShotAt.put(shooter.getUniqueId(), now + Math.max(1, getConfig().getInt("weapon.fire-cooldown-ticks", 24)) * 50L);
        setAmmo(item, ammo - 1);
        shooter.swingMainHand();

        Location origin = shooter.getEyeLocation();
        Vector direction = origin.getDirection().normalize();
        Location muzzle = origin.clone().add(direction.clone().multiply(0.65)).add(0, -0.12, 0);
        shooter.getWorld().spawnParticle(Particle.FLAME, muzzle, 4, 0.035, 0.035, 0.035, 0.005);
        shooter.getWorld().spawnParticle(Particle.SMOKE, muzzle, 5, 0.05, 0.05, 0.05, 0.015);
        shooter.playSound(muzzle, Sound.ITEM_TRIDENT_THROW, 0.9f, 0.55f);
        shooter.playSound(muzzle, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.35f, 1.7f);
        shooter.setVelocity(shooter.getVelocity().subtract(direction.clone().multiply(getConfig().getDouble("weapon.recoil", 0.08))));

        double range = Math.max(1.0, getConfig().getDouble("weapon.range-blocks", 500.0));
        World world = shooter.getWorld();
        RayTraceResult blockHit = world.rayTraceBlocks(origin, direction, range, FluidCollisionMode.NEVER, true);
        RayTraceResult entityHit = world.rayTraceEntities(origin, direction, range, 0.25,
                entity -> entity instanceof LivingEntity living && entity != shooter && !living.isDead() && entity.isValid());

        double blockDistance = blockHit == null ? Double.MAX_VALUE : origin.toVector().distance(blockHit.getHitPosition());
        double entityDistance = entityHit == null ? Double.MAX_VALUE : origin.toVector().distance(entityHit.getHitPosition());
        Location end;
        if (entityHit != null && entityDistance < blockDistance) {
            end = entityHit.getHitPosition().toLocation(world);
            if (entityHit.getHitEntity() instanceof LivingEntity target) applyAwpDamage(shooter, target);
            world.spawnParticle(Particle.CRIT, end, 16, 0.15, 0.15, 0.15, 0.18);
            world.spawnParticle(Particle.ELECTRIC_SPARK, end, 8, 0.12, 0.12, 0.12, 0.04);
            world.playSound(end, Sound.BLOCK_ANVIL_LAND, 0.25f, 1.8f);
        } else if (blockHit != null) {
            end = blockHit.getHitPosition().toLocation(world);
            world.spawnParticle(Particle.SMOKE, end, 6, 0.07, 0.07, 0.07, 0.02);
            world.spawnParticle(Particle.CRIT, end, 5, 0.08, 0.08, 0.08, 0.04);
        } else {
            end = origin.clone().add(direction.multiply(range));
        }

        if (getConfig().getBoolean("weapon.show-tracer", true)) drawTracer(world, muzzle, end);
    }

    private void applyAwpDamage(Player shooter, LivingEntity target) {
        double total = Math.max(0.0, getConfig().getDouble("weapon.damage-hearts", 8.5)) * 2.0;
        double piercing = Math.min(total, Math.max(0.0, getConfig().getDouble("weapon.armor-piercing-hearts", 7.0)) * 2.0);
        double regular = Math.max(0.0, total - piercing);
        if (piercing > 0.0) {
            DamageSource magic = DamageSource.builder(DamageType.MAGIC)
                    .withCausingEntity(shooter)
                    .build();
            target.damage(piercing, magic);
        }
        if (regular > 0.0 && target.isValid() && !target.isDead()) {
            target.setNoDamageTicks(0);
            DamageSource normal = DamageSource.builder(DamageType.PLAYER_ATTACK)
                    .withCausingEntity(shooter)
                    .build();
            target.damage(regular, normal);
        }
    }

    private void drawTracer(World world, Location start, Location end) {
        double distance = start.distance(end);
        double step = Math.max(1.0, getConfig().getDouble("weapon.tracer-step-blocks", 3.5));
        Vector direction = end.toVector().subtract(start.toVector()).normalize();
        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(177, 205, 132), 0.75f);
        for (double d = 0.0; d < distance; d += step) {
            Location point = start.clone().add(direction.clone().multiply(d));
            world.spawnParticle(Particle.DUST, point, 1, 0, 0, 0, 0, dust);
        }
    }

    private void startReload(Player player) {
        UUID uuid = player.getUniqueId();
        if (reloadTasks.containsKey(uuid)) {
            player.sendActionBar(Component.text("Уже перезаряжается...", NamedTextColor.YELLOW));
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (!isAwp(held)) return;
        int current = getAmmo(held);
        if (current >= getMagazineSize()) {
            player.sendActionBar(Component.text("Магазин уже полный", NamedTextColor.GREEN));
            return;
        }
        int duration = Math.max(1, (int) Math.round(getConfig().getDouble("weapon.reload-seconds", 3.2) * 20.0));
        player.sendActionBar(Component.text("Перезарядка AWP...", NamedTextColor.YELLOW));
        player.playSound(player.getLocation(), Sound.ITEM_CROSSBOW_LOADING_START, 0.75f, 0.8f);
        int task = Bukkit.getScheduler().runTaskLater(this, () -> {
            reloadTasks.remove(uuid);
            if (!player.isOnline()) return;
            ItemStack currentItem = player.getInventory().getItemInMainHand();
            if (!isAwp(currentItem)) {
                player.sendActionBar(Component.text("Перезарядка отменена: AWP не в основной руке", NamedTextColor.RED));
                return;
            }
            setAmmo(currentItem, getMagazineSize());
            player.playSound(player.getLocation(), Sound.ITEM_CROSSBOW_LOADING_END, 0.8f, 1.0f);
            player.sendActionBar(Component.text("AWP перезаряжена: " + getMagazineSize() + "/" + getMagazineSize(), NamedTextColor.GREEN));
        }, duration).getTaskId();
        reloadTasks.put(uuid, task);
    }

    private boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("info") || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage(Component.text("CrySMP AWP", NamedTextColor.GREEN, TextDecoration.BOLD));
            sender.sendMessage(Component.text("/awp give <ник> — выдать винтовку", NamedTextColor.GRAY));
            sender.sendMessage(Component.text("ЛКМ — выстрел • ПКМ — зум • Shift + ПКМ — перезарядка", NamedTextColor.GRAY));
            sender.sendMessage(Component.text("/awp reload — перезарядить оружие в руке", NamedTextColor.GRAY));
            sender.sendMessage(Component.text("Важно: R нельзя перехватить серверным плагином на ванильном клиенте.", NamedTextColor.YELLOW));
            return true;
        }
        if (args[0].equalsIgnoreCase("give")) {
            if (!sender.hasPermission("crysmp.awp.give")) {
                sender.sendMessage(Component.text("Недостаточно прав.", NamedTextColor.RED));
                return true;
            }
            if (args.length < 2) {
                sender.sendMessage(Component.text("Использование: /awp give <ник>", NamedTextColor.RED));
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("Игрок не найден или не в сети.", NamedTextColor.RED));
                return true;
            }
            var leftovers = target.getInventory().addItem(createAwp());
            leftovers.values().forEach(item -> target.getWorld().dropItemNaturally(target.getLocation(), item));
            sender.sendMessage(Component.text("AWP выдана игроку " + target.getName(), NamedTextColor.GREEN));
            target.sendMessage(Component.text("Ты получил AWP | Olive Drab", NamedTextColor.GREEN));
            return true;
        }
        if (args[0].equalsIgnoreCase("reload")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Эту команду может выполнить только игрок.");
                return true;
            }
            if (!isAwp(player.getInventory().getItemInMainHand())) {
                player.sendMessage(Component.text("Возьми AWP в основную руку.", NamedTextColor.RED));
                return true;
            }
            startReload(player);
            return true;
        }
        sender.sendMessage(Component.text("Неизвестная команда. Используй /awp help", NamedTextColor.RED));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("give", "reload", "info", "help").stream()
                .filter(s -> s.startsWith(args[0].toLowerCase())).collect(Collectors.toList());
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                    .filter(n -> n.toLowerCase().startsWith(args[1].toLowerCase())).collect(Collectors.toList());
        }
        return List.of();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Integer task = reloadTasks.remove(event.getPlayer().getUniqueId());
        if (task != null) Bukkit.getScheduler().cancelTask(task);
        nextShotAt.remove(event.getPlayer().getUniqueId());
    }
}
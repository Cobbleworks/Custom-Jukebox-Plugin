package dev.customjukebox.sign;

import dev.customjukebox.CustomJukeboxPlugin;
import dev.customjukebox.song.SongMetadata;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.data.AnaloguePowerable;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Powerable;
import org.bukkit.block.sign.Side;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Stores sign configuration on blocks and maintains the searchable location index.
 */
public final class SignManager {
    private final CustomJukeboxPlugin plugin;
    private final NamespacedKey markerKey;
    private final NamespacedKey songKey;
    private final NamespacedKey volumeKey;
    private final NamespacedKey loopKey;
    private final NamespacedKey redstoneKey;
    private final File indexFile;
    private final Set<BlockKey> index = new LinkedHashSet<>();
    /** Last observed power per sign; absent until the sign's power was first checked. */
    private final Map<BlockKey, Boolean> powered = new HashMap<>();
    /** Interval of the fallback power check for changes that fired no nearby redstone event. */
    private static final long POWER_CHECK_TICKS = 10L;

    public SignManager(CustomJukeboxPlugin plugin) {
        this.plugin = plugin;
        markerKey = key("jukebox"); songKey = key("song"); volumeKey = key("volume");
        loopKey = key("loop"); redstoneKey = key("redstone");
        indexFile = new File(plugin.getDataFolder(), "signs.yml");
        loadIndex();
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::refreshPower, POWER_CHECK_TICKS, POWER_CHECK_TICKS);
    }

    private NamespacedKey key(String value) { return new NamespacedKey(plugin, value); }

    public Optional<SignConfig> read(Sign sign) {
        PersistentDataContainer pdc = sign.getPersistentDataContainer();
        if (!pdc.has(markerKey, PersistentDataType.BYTE)) return Optional.empty();
        String song = pdc.getOrDefault(songKey, PersistentDataType.STRING, "");
        int volume = plugin.settings().clampVolume(pdc.getOrDefault(volumeKey, PersistentDataType.INTEGER,
                plugin.settings().defaultVolume()));
        boolean loop = pdc.getOrDefault(loopKey, PersistentDataType.BYTE, (byte) 0) != 0;
        String modeName = pdc.getOrDefault(redstoneKey, PersistentDataType.STRING, RedstoneMode.IGNORE.name());
        RedstoneMode mode;
        try { mode = RedstoneMode.valueOf(modeName); }
        catch (IllegalArgumentException ignored) { mode = RedstoneMode.IGNORE; }
        return Optional.of(new SignConfig(song, volume, loop, mode));
    }

    public void write(Sign sign, SignConfig config, boolean rewriteText) {
        // A new redstone mode starts from a fresh power state, so a powered Toggle sign starts playing.
        if (read(sign).map(SignConfig::redstoneMode).orElse(null) != config.redstoneMode()) {
            powered.remove(BlockKey.of(sign.getLocation()));
        }
        PersistentDataContainer pdc = sign.getPersistentDataContainer();
        pdc.set(markerKey, PersistentDataType.BYTE, (byte) 1);
        pdc.set(songKey, PersistentDataType.STRING, config.songId() == null ? "" : config.songId());
        pdc.set(volumeKey, PersistentDataType.INTEGER, plugin.settings().clampVolume(config.volume()));
        pdc.set(loopKey, PersistentDataType.BYTE, config.loop() ? (byte) 1 : (byte) 0);
        pdc.set(redstoneKey, PersistentDataType.STRING, config.redstoneMode().name());
        if (rewriteText) {
            sign.getSide(Side.FRONT).line(0, Component.text("[Jukebox]", NamedTextColor.DARK_BLUE, TextDecoration.BOLD));
            String title = plugin.library().find(config.songId())
                    .map(SongMetadata::displayTitle)
                    .orElse(config.songId() == null || config.songId().isBlank() ? "No song" : config.songId());
            sign.getSide(Side.FRONT).line(1, Component.text(truncate(title, 15)));
            sign.getSide(Side.FRONT).line(2, Component.text(summary(config), NamedTextColor.DARK_GRAY));
        }
        sign.update(true, false);
        index.add(BlockKey.of(sign.getLocation()));
        saveIndex();
    }

    public void remove(Location location) {
        BlockKey key = BlockKey.of(location);
        plugin.playback().stop(key.sourceKey());
        index.remove(key);
        powered.remove(key);
        saveIndex();
    }

    public boolean play(Sign sign) {
        Optional<SignConfig> maybeConfig = read(sign);
        if (maybeConfig.isEmpty()) return false;
        SignConfig config = maybeConfig.get();
        Optional<SongMetadata> song = plugin.library().find(config.songId());
        if (song.isEmpty()) return false;
        BlockKey key = BlockKey.of(sign.getLocation());
        return plugin.playback().playSign(key.sourceKey(), sign.getLocation().toCenterLocation(), song.get(),
                config.volume(), config.loop(), () -> { });
    }

    public void stop(Sign sign) { plugin.playback().stop(BlockKey.of(sign.getLocation()).sourceKey()); }
    public boolean isPlaying(Sign sign) { return plugin.playback().isActive(BlockKey.of(sign.getLocation()).sourceKey()); }

    /**
     * Re-reads the redstone power around {@code sign} and reacts to a change since the last check.
     *
     * <p>Toggle plays when power turns on and stops when it turns off. Pulse starts the song on a
     * rising edge, or stops it when it is already playing. A sign seen for the first time (after
     * a restart, chunk load or mode change) has no previous state: a powered Toggle sign starts,
     * everything else only records the current state.
     */
    public void handlePower(Sign sign) {
        SignConfig config = read(sign).orElse(null);
        BlockKey key = BlockKey.of(sign.getLocation());
        if (config == null || config.redstoneMode() == RedstoneMode.IGNORE) {
            powered.remove(key);
            return;
        }
        boolean now = isPoweredNear(sign.getBlock(), plugin.settings().redstoneRadius());
        Boolean before = powered.put(key, now);
        if (before != null && before == now) return;
        switch (config.redstoneMode()) {
            case TOGGLE -> {
                if (now) { if (!isPlaying(sign)) play(sign); }
                else if (before != null) stop(sign);
            }
            case PULSE -> {
                if (!now || before == null) return;
                if (isPlaying(sign)) stop(sign); else play(sign);
            }
            case IGNORE -> { }
        }
    }

    /**
     * Re-checks every loaded redstone sign. Events only cover power changes near the switch that
     * caused them; this catches the rest, such as pistons moving redstone blocks or delayed
     * repeater chains, so a Toggle sign never keeps playing after its power is gone.
     */
    private void refreshPower() {
        for (BlockKey key : List.copyOf(index)) {
            World world = plugin.getServer().getWorld(key.world());
            if (world == null || !world.isChunkLoaded(key.x() >> 4, key.z() >> 4)) continue;
            if (world.getBlockAt(key.x(), key.y(), key.z()).getState(false) instanceof Sign sign) handlePower(sign);
        }
    }

    /**
     * Returns registered jukebox signs within {@code radius} blocks (cube) of {@code origin}.
     * Only the index is consulted, so no block states are read for empty positions.
     */
    public List<Sign> signsNear(Block origin, int radius) {
        World world = origin.getWorld();
        int side = 2 * radius + 1;
        List<BlockKey> keys = new ArrayList<>();
        if (index.size() < side * side * side) {
            for (BlockKey key : index) {
                if (key.world().equals(world.getName())
                        && Math.abs(key.x() - origin.getX()) <= radius
                        && Math.abs(key.y() - origin.getY()) <= radius
                        && Math.abs(key.z() - origin.getZ()) <= radius) keys.add(key);
            }
        } else {
            for (int dx = -radius; dx <= radius; dx++) for (int dy = -radius; dy <= radius; dy++) for (int dz = -radius; dz <= radius; dz++) {
                BlockKey key = new BlockKey(world.getName(), origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                if (index.contains(key)) keys.add(key);
            }
        }
        List<Sign> signs = new ArrayList<>();
        for (BlockKey key : keys) {
            if (!world.isChunkLoaded(key.x() >> 4, key.z() >> 4)) continue;
            if (world.getBlockAt(key.x(), key.y(), key.z()).getState() instanceof Sign sign && read(sign).isPresent()) {
                signs.add(sign);
            }
        }
        return signs;
    }

    /**
     * True when any block in the cube around {@code center} carries redstone power: powered or
     * indirectly powered blocks, active levers/buttons/plates/repeaters, or lit redstone dust.
     * Blocks in unloaded chunks are skipped instead of being loaded.
     */
    static boolean isPoweredNear(Block center, int radius) {
        World world = center.getWorld();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int x = center.getX() + dx, z = center.getZ() + dz;
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int dy = -radius; dy <= radius; dy++) {
                    int y = center.getY() + dy;
                    if (y < world.getMinHeight() || y >= world.getMaxHeight()) continue;
                    Block block = world.getBlockAt(x, y, z);
                    if (block.isBlockPowered() || block.isBlockIndirectlyPowered()) return true;
                    BlockData data = block.getBlockData();
                    if (data instanceof Powerable powerable && powerable.isPowered()) return true;
                    if (data instanceof AnaloguePowerable analogue && analogue.getPower() > 0) return true;
                }
            }
        }
        return false;
    }

    /** Re-registers a configured sign that is missing from the index (e.g. after signs.yml was lost). */
    public void track(Sign sign) {
        if (index.add(BlockKey.of(sign.getLocation()))) saveIndex();
    }

    public List<BlockKey> validateAndList() {
        boolean changed = index.removeIf(key -> {
            World world = plugin.getServer().getWorld(key.world());
            if (world == null || !world.isChunkLoaded(key.x() >> 4, key.z() >> 4)) return false;
            return !(world.getBlockAt(key.x(), key.y(), key.z()).getState() instanceof Sign sign) || read(sign).isEmpty();
        });
        if (changed) saveIndex();
        return new ArrayList<>(index);
    }

    public void activateLoadedSigns() {
        for (BlockKey key : validateAndList()) {
            World world = plugin.getServer().getWorld(key.world());
            if (world == null || !world.isChunkLoaded(key.x() >> 4, key.z() >> 4)) continue;
            if (world.getBlockAt(key.x(), key.y(), key.z()).getState() instanceof Sign sign) handlePower(sign);
        }
    }

    private void loadIndex() {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(indexFile);
        for (String encoded : yaml.getStringList("signs")) {
            BlockKey.parse(encoded).ifPresent(index::add);
        }
    }

    private void saveIndex() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("signs", index.stream().map(BlockKey::encode).toList());
        try { yaml.save(indexFile); }
        catch (IOException exception) { plugin.getLogger().warning("Could not save signs.yml: " + exception.getMessage()); }
    }

    private static String summary(SignConfig config) {
        List<String> parts = new ArrayList<>();
        if (config.loop()) parts.add("Loop");
        if (config.redstoneMode() != RedstoneMode.IGNORE) parts.add(config.redstoneMode().display());
        return String.join(" · ", parts);
    }

    private static String truncate(String value, int maxCodePoints) {
        if (value.codePointCount(0, value.length()) <= maxCodePoints) return value;
        int end = value.offsetByCodePoints(0, maxCodePoints - 1);
        return value.substring(0, end) + "…";
    }

    public record BlockKey(String world, int x, int y, int z) {
        public static BlockKey of(Location location) {
            return new BlockKey(location.getWorld().getName(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
        }
        public String sourceKey() { return "sign:" + encode(); }
        public String encode() { return world + ";" + x + ";" + y + ";" + z; }
        public static Optional<BlockKey> parse(String encoded) {
            String[] parts = encoded.split(";", -1);
            if (parts.length != 4) return Optional.empty();
            try { return Optional.of(new BlockKey(parts[0], Integer.parseInt(parts[1]),
                    Integer.parseInt(parts[2]), Integer.parseInt(parts[3]))); }
            catch (NumberFormatException ignored) { return Optional.empty(); }
        }
    }
}

package dev.customjukebox.sign;

import dev.customjukebox.CustomJukeboxPlugin;
import dev.customjukebox.song.SongMetadata;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Jukebox;
import org.bukkit.block.Sign;
import org.bukkit.block.TileState;
import org.bukkit.block.data.AnaloguePowerable;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.Powerable;
import org.bukkit.block.data.type.Comparator;
import org.bukkit.block.data.type.Lectern;
import org.bukkit.block.data.type.LightningRod;
import org.bukkit.block.data.type.Observer;
import org.bukkit.block.data.type.Repeater;
import org.bukkit.block.data.type.Switch;
import org.bukkit.block.data.type.TripwireHook;
import org.bukkit.block.sign.Side;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Stores jukebox configuration on blocks and maintains the searchable location index.
 *
 * <p>Two kinds of blocks carry a configuration: jukebox signs, which react to redstone power
 * reaching them by vanilla rules (see {@link #isPowered}), and physical jukeboxes, which ignore redstone and are played by right-clicking.
 * A jukebox that holds a record plays the record instead; its configured song waits until the
 * record is removed.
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
    /** Looping songs stopped by a chunk unload; they start again when the chunk loads. */
    private final Set<BlockKey> suspended = new HashSet<>();
    private final JukeboxLabels labels;
    /** Interval of the fallback power check for changes that fired no nearby redstone event. */
    private static final long POWER_CHECK_TICKS = 10L;

    public SignManager(CustomJukeboxPlugin plugin) {
        this.plugin = plugin;
        markerKey = key("jukebox"); songKey = key("song"); volumeKey = key("volume");
        loopKey = key("loop"); redstoneKey = key("redstone");
        indexFile = new File(plugin.getDataFolder(), "signs.yml");
        labels = new JukeboxLabels(plugin);
        loadIndex();
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::refreshPower, POWER_CHECK_TICKS, POWER_CHECK_TICKS);
    }

    private NamespacedKey key(String value) { return new NamespacedKey(plugin, value); }

    /** True for block states that can hold a configuration. */
    public static boolean isConfigurable(BlockState state) {
        return state instanceof Sign || state instanceof Jukebox;
    }

    /** Settings for a block that was never configured. */
    public SignConfig defaultConfig(TileState state) {
        return new SignConfig("", plugin.settings().defaultVolume(), false, RedstoneMode.IGNORE);
    }

    public Optional<SignConfig> read(TileState state) {
        if (!isConfigurable(state)) return Optional.empty();
        PersistentDataContainer pdc = state.getPersistentDataContainer();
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

    public void write(TileState state, SignConfig config, boolean rewriteText) {
        // A new redstone mode starts from a fresh power state, so a powered Toggle block starts playing.
        if (read(state).map(SignConfig::redstoneMode).orElse(null) != config.redstoneMode()) {
            powered.remove(BlockKey.of(state.getLocation()));
        }
        // Jukeboxes are played by clicking, never by redstone.
        if (state instanceof Jukebox) config = config.withRedstone(RedstoneMode.IGNORE);
        PersistentDataContainer pdc = state.getPersistentDataContainer();
        pdc.set(markerKey, PersistentDataType.BYTE, (byte) 1);
        pdc.set(songKey, PersistentDataType.STRING, config.songId() == null ? "" : config.songId());
        pdc.set(volumeKey, PersistentDataType.INTEGER, plugin.settings().clampVolume(config.volume()));
        pdc.set(loopKey, PersistentDataType.BYTE, config.loop() ? (byte) 1 : (byte) 0);
        pdc.set(redstoneKey, PersistentDataType.STRING, config.redstoneMode().name());
        if (rewriteText && state instanceof Sign sign) {
            sign.getSide(Side.FRONT).line(0, Component.text("[Jukebox]", NamedTextColor.DARK_BLUE, TextDecoration.BOLD));
            String title = plugin.library().find(config.songId())
                    .map(SongMetadata::displayTitle)
                    .orElse(config.songId() == null || config.songId().isBlank() ? "No song" : config.songId());
            sign.getSide(Side.FRONT).line(1, Component.text(truncate(title, 15)));
            sign.getSide(Side.FRONT).line(2, Component.text(summary(config), NamedTextColor.DARK_GRAY));
        }
        state.update(true, false);
        index.add(BlockKey.of(state.getLocation()));
        saveIndex();
        updateLabel(state);
    }

    /** Shows or refreshes the song label above a configured jukebox. Signs carry their own text. */
    private void updateLabel(TileState state) {
        if (!(state instanceof Jukebox jukebox)) return;
        read(state).ifPresent(config -> labels.sync(jukebox, config, isPlaying(state)));
    }

    /** Removes every jukebox label; they are recreated from the index after the next start. */
    public void shutdown() { labels.removeAll(); }

    public void remove(Location location) {
        BlockKey key = BlockKey.of(location);
        plugin.playback().stop(key.sourceKey());
        index.remove(key);
        powered.remove(key);
        suspended.remove(key);
        labels.remove(key);
        saveIndex();
    }

    public boolean play(TileState state) {
        if (holdsRecord(state)) return false;
        Optional<SignConfig> maybeConfig = read(state);
        if (maybeConfig.isEmpty()) return false;
        SignConfig config = maybeConfig.get();
        Optional<SongMetadata> song = plugin.library().find(config.songId());
        if (song.isEmpty()) return false;
        BlockKey key = BlockKey.of(state.getLocation());
        boolean started = plugin.playback().playSign(key.sourceKey(), state.getLocation().toCenterLocation(), song.get(),
                config.volume(), config.loop(), () -> { });
        updateLabel(state);
        return started;
    }

    public void stop(TileState state) {
        stop(state.getLocation());
        updateLabel(state);
    }
    /** Stops the configured song at {@code location}, for example when a record takes over a jukebox. */
    public void stop(Location location) { plugin.playback().stop(BlockKey.of(location).sourceKey()); }
    public boolean isPlaying(TileState state) { return plugin.playback().isActive(BlockKey.of(state.getLocation()).sourceKey()); }

    /** A record in a jukebox has priority over the jukebox's configured song. */
    public boolean holdsRecord(TileState state) {
        return state instanceof Jukebox jukebox && jukebox.hasRecord();
    }

    /**
     * Re-reads the redstone power of {@code state} and reacts to a change since the last check.
     *
     * <p>Toggle plays when power turns on and stops when it turns off. Pulse starts the song on a
     * rising edge, or stops it when it is already playing. A block seen for the first time (after
     * a restart, chunk load or mode change) has no previous state: a powered Toggle block starts,
     * everything else only records the current state. Jukeboxes ignore redstone; a jukebox that
     * received a record (for example a vanilla disc) only has its configured song stopped.
     */
    public void handlePower(TileState state) {
        SignConfig config = read(state).orElse(null);
        BlockKey key = BlockKey.of(state.getLocation());
        if (config != null && holdsRecord(state) && isPlaying(state)) stop(state);
        if (config == null || state instanceof Jukebox || config.redstoneMode() == RedstoneMode.IGNORE) {
            powered.remove(key);
            return;
        }
        boolean now = isPowered(state);
        Boolean before = powered.put(key, now);
        if (before != null && before == now) return;
        switch (config.redstoneMode()) {
            case TOGGLE -> {
                if (now) { if (!isPlaying(state)) play(state); }
                else if (before != null) stop(state);
            }
            case PULSE -> {
                if (!now || before == null) return;
                if (isPlaying(state)) stop(state); else play(state);
            }
            case IGNORE -> { }
        }
    }

    /**
     * Re-checks every loaded redstone sign. Events only cover power changes near the switch that
     * caused them; this catches the rest, such as pistons moving redstone blocks or delayed
     * repeater chains, so a Toggle block never keeps playing after its power is gone. Blocks that
     * disappeared without an event (explosions, commands) are dropped and their song stopped.
     */
    private void refreshPower() {
        for (BlockKey key : List.copyOf(index)) {
            World world = plugin.getServer().getWorld(key.world());
            if (world == null || !world.isChunkLoaded(key.x() >> 4, key.z() >> 4)) continue;
            Block block = world.getBlockAt(key.x(), key.y(), key.z());
            if (block.getState(false) instanceof TileState state && read(state).isPresent()) {
                handlePower(state);
                // Also restores labels lost to a chunk unload and shows songs that ended on their own.
                updateLabel(state);
            } else {
                remove(block.getLocation());
            }
        }
    }

    /**
     * Returns registered jukebox signs and jukeboxes within {@code radius} blocks (cube) of
     * {@code origin}. Only the index is consulted, so no block states are read for empty positions.
     */
    public List<TileState> configuredNear(Block origin, int radius) {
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
        List<TileState> states = new ArrayList<>();
        for (BlockKey key : keys) {
            if (!world.isChunkLoaded(key.x() >> 4, key.z() >> 4)) continue;
            if (world.getBlockAt(key.x(), key.y(), key.z()).getState() instanceof TileState state && read(state).isPresent()) {
                states.add(state);
            }
        }
        return states;
    }

    /**
     * Whether {@code state} receives redstone power by vanilla rules: the sign position is treated
     * like a redstone lamp, so it is powered by an adjacent power source (lever, button, plate,
     * torch, dust or repeater pointing into it, redstone block) or by an adjacent powered solid
     * block, such as the block it hangs on with a button on its far side. Power consumers nearby
     * (rails, doors, lamps) and wiring that merely passes by do not count.
     */
    public boolean isPowered(TileState state) {
        Block block = state.getBlock();
        return block.isBlockPowered() || block.isBlockIndirectlyPowered();
    }

    /**
     * Returns the neighbouring block that most likely powers {@code state}, or null when it is
     * unpowered or no neighbour can be identified. Only used to show players where a sign's power
     * comes from; {@link #isPowered} decides whether the sign is powered.
     *
     * <p>A powered solid neighbour (such as the block the sign hangs on) is preferred because it
     * always powers the sign. Active power sources next to the sign come second; for directional
     * ones (dust, repeaters) the direction is not checked, so they are a best guess.
     */
    public Block powerSource(TileState state) {
        if (!isPowered(state)) return null;
        Block block = state.getBlock();
        Block emitter = null;
        for (BlockFace face : NEIGHBOURS) {
            Block neighbour = block.getRelative(face);
            if (neighbour.getType().isOccluding() && neighbour.isBlockPowered()) return neighbour;
            if (emitter == null && emitsPower(neighbour)) emitter = neighbour;
        }
        return emitter;
    }

    private static final BlockFace[] NEIGHBOURS = {
            BlockFace.DOWN, BlockFace.UP, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST };

    /** Whether {@code block} is an active redstone power source; consumers such as rails or doors are not. */
    private static boolean emitsPower(Block block) {
        Material type = block.getType();
        BlockData data = block.getBlockData();
        if (type == Material.REDSTONE_BLOCK) return true;
        if (type == Material.REDSTONE_TORCH || type == Material.REDSTONE_WALL_TORCH) {
            return data instanceof Lightable torch && torch.isLit();
        }
        // Dust, weighted plates, daylight detectors, sculk sensors, target blocks.
        if (data instanceof AnaloguePowerable analogue) return analogue.getPower() > 0;
        boolean source = data instanceof Switch || data instanceof Repeater || data instanceof Comparator
                || data instanceof Observer || data instanceof TripwireHook || data instanceof Lectern
                || data instanceof LightningRod || type.name().endsWith("_PRESSURE_PLATE");
        return source && data instanceof Powerable powerable && powerable.isPowered();
    }

    /**
     * Stops every configured song in an unloading chunk, so nothing keeps playing where no block
     * is loaded. Looping songs are remembered and restarted by {@link #chunkLoaded}. Power is
     * forgotten, so a still-powered Toggle sign starts again when its chunk loads.
     */
    public void chunkUnloaded(World world, int chunkX, int chunkZ) {
        for (BlockKey key : index) {
            if (!key.world().equals(world.getName()) || key.x() >> 4 != chunkX || key.z() >> 4 != chunkZ) continue;
            powered.remove(key);
            if (!plugin.playback().isActive(key.sourceKey())) continue;
            plugin.playback().stop(key.sourceKey());
            if (world.getBlockAt(key.x(), key.y(), key.z()).getState(false) instanceof TileState state && read(state)
                    .filter(config -> config.loop() && config.redstoneMode() != RedstoneMode.TOGGLE).isPresent()) {
                suspended.add(key);
            }
        }
    }

    /** Re-checks a configured block in a chunk that just loaded, resuming a song stopped by its unload. */
    public void chunkLoaded(TileState state) {
        track(state);
        handlePower(state);
        if (suspended.remove(BlockKey.of(state.getLocation())) && !isPlaying(state)
                && read(state).filter(SignConfig::loop).isPresent()) {
            play(state);
        }
    }

    /** Re-registers a configured block that is missing from the index (e.g. after signs.yml was lost). */
    public void track(TileState state) {
        if (index.add(BlockKey.of(state.getLocation()))) saveIndex();
    }

    public List<BlockKey> validateAndList() {
        boolean changed = index.removeIf(key -> {
            World world = plugin.getServer().getWorld(key.world());
            if (world == null || !world.isChunkLoaded(key.x() >> 4, key.z() >> 4)) return false;
            return !(world.getBlockAt(key.x(), key.y(), key.z()).getState() instanceof TileState state) || read(state).isEmpty();
        });
        if (changed) saveIndex();
        return new ArrayList<>(index);
    }

    public void activateLoadedSigns() {
        for (BlockKey key : validateAndList()) {
            World world = plugin.getServer().getWorld(key.world());
            if (world == null || !world.isChunkLoaded(key.x() >> 4, key.z() >> 4)) continue;
            if (world.getBlockAt(key.x(), key.y(), key.z()).getState() instanceof TileState state) handlePower(state);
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

    static String truncate(String value, int maxCodePoints) {
        if (value.codePointCount(0, value.length()) <= maxCodePoints) return value;
        int end = value.offsetByCodePoints(0, maxCodePoints - 1);
        return value.substring(0, end) + "…";
    }

    public record BlockKey(String world, int x, int y, int z) {
        public static BlockKey of(Location location) {
            return new BlockKey(location.getWorld().getName(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
        }
        public String sourceKey() { return "block:" + encode(); }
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

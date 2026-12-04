package dev.customjukebox.playback;

import com.xxmicloxx.NoteBlockAPI.model.Layer;
import com.xxmicloxx.NoteBlockAPI.model.Note;
import com.xxmicloxx.NoteBlockAPI.model.Song;
import dev.customjukebox.CustomJukeboxPlugin;
import dev.customjukebox.song.SongMetadata;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitRunnable;

import dev.customjukebox.ui.Text;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Enforces the source limit and owns personal and sign-backed NoteBlockAPI players.
 *
 * <p>Clients load note block sounds the first time they are played, so the first notes of an
 * instrument would arrive late and sound choppy. Every listener is therefore sent each instrument
 * once at an inaudible volume ahead of time, and an instrument is only played to a listener once
 * the client had time to load it.
 */
public final class PlaybackManager implements Listener {
    private static final Sound[] VANILLA_INSTRUMENTS = {
            Sound.BLOCK_NOTE_BLOCK_HARP, Sound.BLOCK_NOTE_BLOCK_BASS,
            Sound.BLOCK_NOTE_BLOCK_BASEDRUM, Sound.BLOCK_NOTE_BLOCK_SNARE,
            Sound.BLOCK_NOTE_BLOCK_HAT, Sound.BLOCK_NOTE_BLOCK_GUITAR,
            Sound.BLOCK_NOTE_BLOCK_FLUTE, Sound.BLOCK_NOTE_BLOCK_BELL,
            Sound.BLOCK_NOTE_BLOCK_CHIME, Sound.BLOCK_NOTE_BLOCK_XYLOPHONE,
            Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, Sound.BLOCK_NOTE_BLOCK_COW_BELL,
            Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, Sound.BLOCK_NOTE_BLOCK_BIT,
            Sound.BLOCK_NOTE_BLOCK_BANJO, Sound.BLOCK_NOTE_BLOCK_PLING
    };

    /** Ticks a client gets to load an instrument after its warm-up sound. */
    private static final int WARMUP_TICKS = 10;
    /** Inaudible warm-up volume; the client skips sounds at exactly zero without loading them. */
    private static final float WARMUP_VOLUME = 0.001f;
    /** Distance beyond the audible range in which approaching players are warmed up. */
    private static final double WARMUP_MARGIN = 16.0;
    /**
     * Notes this far behind the real-time position are skipped instead of played in one burst,
     * for example after the server stalled.
     */
    private static final double MAX_CATCH_UP_SECONDS = 0.25;

    private final CustomJukeboxPlugin plugin;
    private final Map<String, Playback> active = new HashMap<>();
    private final Map<UUID, PersonalState> personal = new HashMap<>();
    /** Instruments each online player's client has been asked to load. */
    private final Map<UUID, Warmth> warmth = new HashMap<>();

    public PlaybackManager(CustomJukeboxPlugin plugin) { this.plugin = plugin; }

    public boolean playSign(String key, Location location, SongMetadata metadata, int volume,
                            boolean loop, Runnable onEnd) {
        return playWorldSource(key, location, metadata, volume, loop, onEnd);
    }

    public boolean playJukebox(String key, Location location, SongMetadata metadata, int volume,
                               Runnable onEnd) {
        return playWorldSource(key, location, metadata, volume, false, onEnd);
    }

    private boolean playWorldSource(String key, Location location, SongMetadata metadata, int volume,
                                    boolean loop, Runnable onEnd) {
        stop(key);
        if (!hasCapacity()) return false;
        try {
            Playback playback = new Playback(key, plugin.library().load(metadata), volume, loop,
                    new WorldAudience(location.clone()), onEnd, () -> { });
            active.put(key, playback);
            playback.runTaskTimer(plugin, 0L, 1L);
            return true;
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not play " + metadata.id() + ": " + exception.getMessage());
            return false;
        }
    }

    public boolean playPersonal(Player player, SongMetadata metadata) {
        PersonalState state = state(player.getUniqueId());
        state.queue.clear();
        return startPersonal(player, metadata, state);
    }

    /** Replaces the queue with {@code songs} (optionally shuffled) and starts the first one. */
    public boolean playAll(Player player, List<SongMetadata> songs, boolean shuffle) {
        if (songs.isEmpty()) return false;
        List<SongMetadata> order = new ArrayList<>(songs);
        if (shuffle) Collections.shuffle(order);
        PersonalState state = state(player.getUniqueId());
        state.queue.clear();
        state.queue.addAll(order);
        return startPersonal(player, state.queue.removeFirst(), state);
    }

    private boolean startPersonal(Player player, SongMetadata metadata, PersonalState state) {
        String key = personalKey(player.getUniqueId());
        stop(key);
        if (!hasCapacity()) return false;
        state.current = metadata;
        try {
            Playback playback = new Playback(key, plugin.library().load(metadata), state.volume, state.loop,
                    new PersonalAudience(player.getUniqueId()), () -> advance(player.getUniqueId()),
                    () -> showPersonalStatus(player.getUniqueId()));
            active.put(key, playback);
            playback.runTaskTimer(plugin, 0L, 1L);
            return true;
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not play " + metadata.id() + ": " + exception.getMessage());
            return false;
        }
    }

    public void enqueue(UUID player, SongMetadata song) {
        state(player).queue.addLast(song);
    }

    public void skip(UUID player) {
        stop(personalKey(player));
        advance(player);
    }

    private void advance(UUID playerId) {
        PersonalState state = personal.get(playerId);
        Player player = plugin.getServer().getPlayer(playerId);
        if (state == null || player == null || state.queue.isEmpty()) return;
        SongMetadata next = state.queue.removeFirst();
        startPersonal(player, next, state);
    }

    public boolean togglePause(UUID player) {
        Playback playback = active.get(personalKey(player));
        if (playback == null) return false;
        playback.paused = !playback.paused;
        return playback.paused;
    }

    public boolean togglePersonalLoop(UUID player) {
        PersonalState state = state(player);
        state.loop = !state.loop;
        Playback playback = active.get(personalKey(player));
        if (playback != null) playback.loop = state.loop;
        return state.loop;
    }

    public void setPersonalLoop(UUID player, boolean loop) {
        PersonalState state = state(player);
        state.loop = loop;
        Playback playback = active.get(personalKey(player));
        if (playback != null) playback.loop = loop;
    }

    public boolean personalLoop(UUID player) {
        PersonalState state = personal.get(player);
        return state != null && state.loop;
    }

    public int personalVolume(UUID player) {
        PersonalState state = personal.get(player);
        return state == null ? plugin.settings().personalVolume() : state.volume;
    }

    /** Sets the player's personal volume (clamped to the configured range) and applies it immediately. */
    public int setPersonalVolume(UUID player, int volume) {
        PersonalState state = state(player);
        state.volume = plugin.settings().clampVolume(volume);
        Playback playback = active.get(personalKey(player));
        if (playback != null) playback.sourceVolume = state.volume;
        return state.volume;
    }

    public int queuedCount(UUID player) {
        PersonalState state = personal.get(player);
        return state == null ? 0 : state.queue.size();
    }

    public Optional<NowPlaying> nowPlaying(UUID player) {
        PersonalState state = personal.get(player);
        Playback playback = active.get(personalKey(player));
        if (state == null || playback == null || state.current == null) return Optional.empty();
        return Optional.of(new NowPlaying(state.current, playback.elapsed(), playback.paused, playback.loop,
                state.queue.size()));
    }

    public boolean isPaused(UUID player) {
        Playback playback = active.get(personalKey(player));
        return playback != null && playback.paused;
    }

    public boolean isPersonalActive(UUID player) {
        return active.containsKey(personalKey(player));
    }

    public void stopPersonal(UUID player) {
        stop(personalKey(player));
        PersonalState state = personal.get(player);
        if (state != null) state.queue.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        stopPersonal(event.getPlayer().getUniqueId());
        personal.remove(event.getPlayer().getUniqueId());
        warmth.remove(event.getPlayer().getUniqueId());
    }

    public void stop(String key) {
        Playback playback = active.remove(key);
        if (playback != null) playback.cancelSilently();
    }

    public boolean isActive(String key) { return active.containsKey(key); }
    public int activeCount() { return active.size(); }
    public void stopAll() { active.values().forEach(Playback::cancelSilently); active.clear(); }

    private boolean hasCapacity() { return active.size() < plugin.settings().maxActiveSources(); }
    private static String personalKey(UUID id) { return "player:" + id; }

    private PersonalState state(UUID player) {
        return personal.computeIfAbsent(player, ignored -> new PersonalState(plugin.settings().personalVolume()));
    }

    /** Sends every instrument in {@code instruments} the player's client was not yet asked to load. */
    private void warm(Player player, int instruments, int now) {
        Warmth state = warmth.computeIfAbsent(player.getUniqueId(), ignored -> new Warmth());
        int missing = instruments & ~state.requested;
        if (missing == 0) return;
        Location at = player.getLocation();
        for (int i = 0; i < VANILLA_INSTRUMENTS.length; i++) {
            if ((missing & (1 << i)) == 0) continue;
            player.playSound(at, VANILLA_INSTRUMENTS[i], SoundCategory.RECORDS, WARMUP_VOLUME, 1.0f);
            state.readyAt[i] = now + WARMUP_TICKS;
        }
        state.requested |= missing;
    }

    /** Instruments the player's client has had time to load. */
    private int readyMask(Player player, int now) {
        Warmth state = warmth.get(player.getUniqueId());
        if (state == null) return 0;
        int loading = state.requested & ~state.ready;
        for (int i = 0; loading != 0 && i < VANILLA_INSTRUMENTS.length; i++) {
            int bit = 1 << i;
            if ((loading & bit) != 0 && state.readyAt[i] <= now) {
                state.ready |= bit;
                loading &= ~bit;
            }
        }
        return state.ready;
    }

    /** Vanilla instruments used by {@code song}, one bit per {@link #VANILLA_INSTRUMENTS} index. */
    private static int instrumentMask(Song song) {
        int mask = 0;
        for (Layer layer : song.getLayerHashMap().values()) {
            for (Note note : layer.getNotesAtTicks().values()) {
                int instrument = Byte.toUnsignedInt(note.getInstrument());
                if (instrument < VANILLA_INSTRUMENTS.length) mask |= 1 << instrument;
            }
        }
        return mask;
    }

    /** Distance at which the client still hears a sound of {@code volume}, as vanilla computes it. */
    private static double hearingRange(int volume) {
        return Math.max(volume, 1) * 16.0;
    }

    private void showPersonalStatus(UUID playerId) {
        Player player = plugin.getServer().getPlayer(playerId);
        NowPlaying now = nowPlaying(playerId).orElse(null);
        if (player == null || now == null) return;
        Component status = Component.text(now.paused() ? "⏸ " : "♪ ", now.paused() ? NamedTextColor.YELLOW : NamedTextColor.GOLD)
                .append(Component.text(now.song().displayTitle(), now.paused() ? NamedTextColor.GRAY : NamedTextColor.GOLD))
                .append(Component.text("  " + Text.duration(now.elapsed()) + " / " + Text.duration(now.song().duration()),
                        NamedTextColor.DARK_GRAY));
        if (now.paused()) status = status.append(Component.text("  paused", NamedTextColor.YELLOW));
        player.sendActionBar(status);
    }

    private final class Playback extends BukkitRunnable {
        private final String key;
        private final Song song;
        private final int instruments;
        private int sourceVolume;
        private final Audience audience;
        private final Runnable onEnd;
        private final Runnable status;
        private final List<Player> nearby = new ArrayList<>();
        private final List<Player> hearing = new ArrayList<>();
        private int[] readyMasks = new int[8];
        private double songTickAccumulator;
        /** Clock reading of the previous run; songs advance by real time, not server ticks. */
        private long lastNanos;
        private int songTick = -1;
        private int statusTick;
        private int warmupWaited;
        private boolean warmingUp = true;
        private boolean loop;
        private boolean paused;

        private Playback(String key, Song song, int sourceVolume, boolean loop,
                         Audience audience, Runnable onEnd, Runnable status) {
            this.key = key;
            this.song = song;
            this.instruments = instrumentMask(song);
            this.sourceVolume = sourceVolume;
            this.loop = loop;
            this.audience = audience;
            this.onEnd = onEnd;
            this.status = status;
        }

        @Override public void run() {
            if (statusTick++ % 20 == 0) status.run();
            int now = Bukkit.getCurrentTick();
            nearby.clear();
            hearing.clear();
            audience.collect(hearingRange(sourceVolume), nearby, hearing);
            for (Player player : nearby) warm(player, instruments, now);
            long nanos = System.nanoTime();
            long passed = nanos - lastNanos;
            lastNanos = nanos;
            if (paused) return;
            if (readyMasks.length < hearing.size()) readyMasks = new int[hearing.size() * 2];
            boolean allReady = true;
            for (int i = 0; i < hearing.size(); i++) {
                readyMasks[i] = readyMask(hearing.get(i), now);
                if ((readyMasks[i] & instruments) != instruments) allReady = false;
            }
            // The song starts once every listener has loaded its instruments, or after the
            // warm-up time at most. Clients that heard these instruments before start at once.
            if (warmingUp) {
                if (!allReady && ++warmupWaited < WARMUP_TICKS) return;
                warmingUp = false;
                passed = 0;
            }
            // Advancing by measured time keeps the song's tempo when the server runs below
            // 20 ticks per second; notes still land on the next tick after they are due.
            songTickAccumulator += passed * (double) song.getSpeed() / 1_000_000_000L;
            int due = (int) songTickAccumulator;
            songTickAccumulator -= due;
            int silent = due - (int) Math.ceil(song.getSpeed() * MAX_CATCH_UP_SECONDS);
            for (int step = 0; step < due; step++) {
                songTick++;
                if (songTick > song.getLength()) {
                    if (loop) songTick = 0;
                    else {
                        active.remove(key, this);
                        cancel();
                        onEnd.run();
                        return;
                    }
                }
                if (step >= silent) emit(songTick);
            }
        }

        /** Plays the notes of {@code tick} to listeners in range whose client has loaded the instrument. */
        private void emit(int tick) {
            if (sourceVolume <= 0 || hearing.isEmpty()) return;
            for (Layer layer : song.getLayerHashMap().values()) {
                Note note = layer.getNote(tick);
                if (note == null) continue;
                int instrument = Byte.toUnsignedInt(note.getInstrument());
                if (instrument >= VANILLA_INSTRUMENTS.length) continue;
                int bit = 1 << instrument;
                float velocity = Byte.toUnsignedInt(note.getVelocity()) / 100.0f;
                float layerVolume = Byte.toUnsignedInt(layer.getVolume()) / 100.0f;
                float volume = sourceVolume * velocity * layerVolume;
                float pitch = (float) Math.pow(2.0, (Byte.toUnsignedInt(note.getKey()) - 45) / 12.0);
                Sound sound = VANILLA_INSTRUMENTS[instrument];
                for (int i = 0; i < hearing.size(); i++) {
                    if ((readyMasks[i] & bit) == 0) continue;
                    Player player = hearing.get(i);
                    player.playSound(audience.soundAt(player), sound, SoundCategory.RECORDS, volume, pitch);
                }
            }
        }

        private Duration elapsed() {
            float speed = song.getSpeed();
            if (speed <= 0 || songTick <= 0) return Duration.ZERO;
            return Duration.ofMillis(Math.round(songTick * 1000.0 / speed));
        }

        private void cancelSilently() {
            cancel();
        }
    }

    /** Who hears a source, and where the sound comes from for each of them. */
    private sealed interface Audience permits WorldAudience, PersonalAudience {
        /**
         * Adds players within {@code hearingRange} to {@code hearing}, and those plus players
         * close to that range, who should load the song's instruments ahead of time, to {@code nearby}.
         */
        void collect(double hearingRange, List<Player> nearby, List<Player> hearing);

        Location soundAt(Player listener);
    }

    /** A block source, heard by players in its world within vanilla hearing range. */
    private record WorldAudience(Location source) implements Audience {
        @Override public void collect(double hearingRange, List<Player> nearby, List<Player> hearing) {
            World world = source.getWorld();
            if (world == null) return;
            double hear = hearingRange * hearingRange;
            double warm = (hearingRange + WARMUP_MARGIN) * (hearingRange + WARMUP_MARGIN);
            for (Player player : world.getPlayers()) {
                double distance = player.getLocation().distanceSquared(source);
                if (distance > warm) continue;
                nearby.add(player);
                if (distance <= hear) hearing.add(player);
            }
        }

        @Override public Location soundAt(Player listener) { return source; }
    }

    /** Personal playback, heard only by its player, at the player's position. */
    private record PersonalAudience(UUID owner) implements Audience {
        @Override public void collect(double hearingRange, List<Player> nearby, List<Player> hearing) {
            Player player = Bukkit.getPlayer(owner);
            if (player == null) return;
            nearby.add(player);
            hearing.add(player);
        }

        @Override public Location soundAt(Player listener) { return listener.getLocation(); }
    }

    /** Warm-up progress of one client, one bit per {@link #VANILLA_INSTRUMENTS} index. */
    private static final class Warmth {
        private int requested;
        private int ready;
        private final int[] readyAt = new int[VANILLA_INSTRUMENTS.length];
    }

    /** Snapshot of a player's personal playback for status displays. */
    public record NowPlaying(SongMetadata song, Duration elapsed, boolean paused, boolean loop, int queued) { }

    private static final class PersonalState {
        private final Deque<SongMetadata> queue = new ArrayDeque<>();
        private SongMetadata current;
        private boolean loop;
        private int volume;

        private PersonalState(int volume) { this.volume = volume; }
    }
}

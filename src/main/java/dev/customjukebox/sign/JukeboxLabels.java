package dev.customjukebox.sign;

import dev.customjukebox.CustomJukeboxPlugin;
import dev.customjukebox.song.SongMetadata;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.block.Jukebox;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;

import java.util.HashMap;
import java.util.Map;

/**
 * Floats the song name above configured jukeboxes so they can be told apart from plain ones.
 *
 * <p>Labels are text displays that are never saved with the world: they vanish when their chunk
 * unloads or the server stops, and {@link #sync} recreates them while the chunk is loaded. Their
 * short view range keeps them visible only to players close to the jukebox.
 */
final class JukeboxLabels {
    /** Fraction of the 64-block display range: about 12 blocks at default entity distance. */
    private static final float VIEW_RANGE = 0.19f;
    private static final int MAX_TITLE = 24;

    private final CustomJukeboxPlugin plugin;
    private final Map<SignManager.BlockKey, TextDisplay> labels = new HashMap<>();

    JukeboxLabels(CustomJukeboxPlugin plugin) { this.plugin = plugin; }

    /** Creates or updates the label of a configured jukebox; the note turns green while it plays. */
    void sync(Jukebox jukebox, SignConfig config, boolean playing) {
        SignManager.BlockKey key = SignManager.BlockKey.of(jukebox.getLocation());
        Component text = text(config, playing);
        TextDisplay label = labels.get(key);
        if (label == null || !label.isValid()) {
            Location at = jukebox.getLocation().toCenterLocation().add(0, 0.85, 0);
            label = at.getWorld().spawn(at, TextDisplay.class, display -> {
                display.setPersistent(false);
                display.setBillboard(Display.Billboard.CENTER);
                display.setViewRange(VIEW_RANGE);
                display.setShadowed(true);
                display.setBrightness(new Display.Brightness(15, 15));
                display.text(text);
            });
            labels.put(key, label);
        } else if (!text.equals(label.text())) {
            label.text(text);
        }
    }

    void remove(SignManager.BlockKey key) {
        TextDisplay label = labels.remove(key);
        if (label != null) label.remove();
    }

    void removeAll() {
        labels.values().forEach(TextDisplay::remove);
        labels.clear();
    }

    private Component text(SignConfig config, boolean playing) {
        String title = plugin.library().find(config.songId()).map(SongMetadata::displayTitle).orElse(null);
        Component note = Component.text("♪ ", playing ? NamedTextColor.GREEN : NamedTextColor.GRAY);
        if (title == null) return note.append(Component.text("No song", NamedTextColor.GRAY));
        return note.append(Component.text(SignManager.truncate(title, MAX_TITLE), NamedTextColor.GOLD));
    }
}

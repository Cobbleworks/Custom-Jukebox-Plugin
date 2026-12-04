# Changelog

Notable changes to Custom Jukebox are documented in GitHub release notes.

## [Unreleased]

### Added

- `/jukebox playfor <player|selector> <song> [--loop]` and `/jukebox stopfor <player|selector>` (`customjukebox.play.others`, op by default) play and stop background music for other players, for example from the console, command blocks, or NPCs in scenes. Vanilla selectors such as `@a[tag=scene]` work.
- Configured jukeboxes: sneak-right-click a jukebox with an empty hand (`customjukebox.jukebox.configure`) to choose a song, volume, and loop. An empty-handed right-click plays or stops the song (`customjukebox.jukebox.use`); jukeboxes ignore redstone, and a record inside takes priority.
- Configured jukebox songs show as a floating label above the jukebox to nearby players, with a green note while playing.
- The sign editor's redstone button shows whether the sign is powered right now and which block supplies the power.
- Added `/jukebox disc <player> <song>` for creating persistent song-bound records.
- Added randomized intact music-disc artwork while excluding the cracked `11` record and disc fragments.
- Added physical jukebox playback for custom records, including player interaction and hopper transfers.
- Added playback restoration when loaded jukebox chunks return or the server restarts.
- Added cleanup when a custom-record jukebox is broken or destroyed by an explosion.
- Added `redstone.trigger-radius` (default `2`): jukebox signs react to redstone activity near them, not only when the sign itself is powered. One switch can trigger several signs.
- Redstone blocks placed or broken near a sign now update it.
- Added a live now-playing control with a progress bar, pause/resume, per-player volume, shuffle, and shift-click queueing to the song browser.
- Added page indicators, a separate back button, folder titles, song counts on folders, an empty-library hint, and click sounds to the browser.
- Added unsaved-change hints, redstone mode descriptions, and right-click to cycle backwards to the sign editor.
- Players with `customjukebox.disc.create` can take a custom record of any song in the browser or sign editor by middle-clicking it (creative) or pressing the drop key over it.

### Changed

- Jukebox signs follow vanilla redstone rules: a sign is powered when a redstone lamp in its place would be, by a switch, torch, or dust next to it or through the block it is mounted on. Previously any powered block within a 5×5×5 cube counted, including powered rails, doors, and unrelated wiring, which triggered signs unintentionally. `redstone.trigger-radius` is no longer used; a warning is logged while it is still in `config.yml`.
- Shared world-source playback now supports signs and physical jukebox blocks through the same source limit.
- Plugin messages share a coloured prefix; `/jukebox help` and `/jukebox list-signs` entries are clickable.
- GUI items use non-italic coloured names and no longer show vanilla disc track names.
- Jukebox signs show `[Jukebox]` in bold and summarize loop and redstone mode on the third line.
- The sign editor opens in the folder of the sign's current song.
- Songs no longer sound choppy the first time a player hears them: each player's client loads the song's instruments with an inaudible note first, and a song starts once nearby players are ready (at most half a second later).
- Loading chunks no longer copies every block entity in them (chests, skulls, banners and so on) to look for jukeboxes and signs. This was a major source of server lag.
- Songs keep their real tempo when the server runs below 20 ticks per second; they used to slow down with the server. After a stall, missed notes are skipped instead of played in a burst.
- Note sounds are sent only to players within hearing range of a sign or jukebox instead of to everyone in the world.
- Sign and configured-jukebox songs stop when their chunk unloads; looping songs start again when it loads.
- Pulse signs now toggle: each rising redstone edge starts the song, or stops it if it is already playing.
- Toggle signs start once when power turns on instead of restarting a finished song on any nearby redstone activity.
- Players without sign permission see which song a sign plays instead of an error.

### Fixed

- Configured signs and jukeboxes that disappear without an event, for example in an explosion, stop playing and leave the index.
- Toggle signs reliably stop when their power is removed. Power changes from switches up to two blocks outside the trigger radius, or that fire no redstone event near the sign, were missed, so the song kept playing.
- Saving a sign applies its redstone mode immediately, so a sign switched to Toggle while powered starts playing.

- Personal playback stops when a player quits; looping songs previously kept a playback slot.
- The action bar keeps showing the song while playback is paused.
- Left-clicking a configured sign no longer opens the editor or prevents breaking it.
- Players without `customjukebox.sign.place` can no longer change a jukebox sign's text or settings.
- Sign physics checks no longer read a block state for every physics update.
- Configured signs missing from `signs.yml` are registered again when their chunk loads.
- Custom records no longer start the vanilla disc song alongside their NBS song. Vanilla songs that kept playing after the jukebox was broken or the record ejected, and that stacked up on repeated insertion, are gone. Records created earlier are converted when they are inserted or their jukebox loads.
- Custom records inserted from the off hand play their NBS song instead of the vanilla disc.
- Custom record playback stops when its jukebox disappears or loses its record without an event, for example through commands or other plugins.

### Security

- Custom record identity and song paths are stored in persistent item data instead of trusting display names or disc materials.

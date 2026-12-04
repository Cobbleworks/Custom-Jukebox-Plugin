<p align="center">
  <img src="images/plugin-banner.png" alt="Cobbleworks - Custom Jukebox Plugin banner" width="818" />
</p>
<h1 align="center">Cobbleworks - Custom Jukebox Plugin</h1>
<p align="center">
  <b>Play Note Block Studio songs through signs, redstone, or a personal music browser.</b><br>
  <b>Organize large song libraries into folders and control playback without leaving the game.</b>
</p>
<p align="center">
  <a href="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/releases"><img src="https://img.shields.io/github/v/release/Cobbleworks/Custom-Jukebox-Plugin?include_prereleases&style=flat-square&color=4CAF50" alt="Latest Release"></a>&nbsp;&nbsp;<a href="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/blob/main/LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" alt="License"></a>&nbsp;&nbsp;<img src="https://img.shields.io/badge/Java-25+-orange?style=flat-square" alt="Java Version">&nbsp;&nbsp;<img src="https://img.shields.io/badge/Minecraft-26.2-green?style=flat-square" alt="Minecraft Version">&nbsp;&nbsp;<img src="https://img.shields.io/badge/Platform-Paper-yellow?style=flat-square" alt="Platform">&nbsp;&nbsp;<img src="https://img.shields.io/badge/Status-Active-brightgreen?style=flat-square" alt="Status">
</p>

Custom Jukebox indexes `.nbs` songs only when needed and presents them through an inventory-based browser. Players can listen privately, administrators can create world signs, and songs can be bound to persistent custom records that play in ordinary jukebox blocks. Folder navigation keeps even large song collections manageable.

## **Core Features**

- **Folder-aware song browser:** Subdirectories become navigable folders in the in-game GUI
- **Personal playback:** Play or stop a song without creating a world jukebox
- **Jukebox signs:** Store the selected song, volume, looping, and redstone mode directly on a sign
- **Redstone jukeboxes:** Sneak-right-click a jukebox to give it a song that plays when the jukebox is powered
- **Three redstone modes:** Toggle, pulse, or ignore external redstone power
- **Area redstone triggers:** Levers, buttons, plates, and dust near a sign trigger it, so one switch can drive several signs
- **Now-playing controls:** Progress bar, pause/resume, queue, shuffle, loop, and per-player volume in the browser
- **Registered-sign index:** List configured signs and their locations with an admin command
- **Lazy song loading:** Scan metadata without keeping every complete song in memory
- **Action-bar status:** Show the active personal song while it is playing
- **Live reload:** Rescan the song library without restarting the server
- **Persistent custom records:** Create a physical record for any indexed song and play it in a vanilla jukebox
- **Random intact disc artwork:** Each created record uses a randomly selected full music-disc icon; the cracked `11` disc and disc fragments are excluded
- **Block lifecycle support:** Custom record playback resumes after a restart or chunk reload and follows player or hopper insertion and removal

## **Supported Platforms**

- **Server Software:** Paper
- **Minecraft Version:** 26.2
- **Java Requirement:** Java 25+
- **Required Plugin:** NoteBlockAPI 1.7.0

## **Table of Contents**

1. [Core Features](#core-features)
2. [Supported Platforms](#supported-platforms)
3. [Getting Started](#getting-started)
    - [Prerequisites](#prerequisites)
    - [Installation Steps](#installation-steps)
    - [Verifying Installation](#verifying-installation)
4. [Third-Party Plugins](#third-party-plugins)
    - [NoteBlockAPI](#noteblockapi)
5. [Configuration](#configuration)
6. [How It Works](#how-it-works)
    - [Song Library](#song-library)
    - [Jukebox Signs](#jukebox-signs)
    - [Redstone Jukeboxes](#redstone-jukeboxes)
    - [Redstone Modes](#redstone-modes)
    - [Custom Records](#custom-records)
7. [Commands](#commands)
8. [Permissions](#permissions)
9. [Building from Source](#building-from-source)
10. [License](#license)
11. [Screenshots](#screenshots)

## **Getting Started**

### **Prerequisites**

- A **Paper 26.2** server
- **Java 25** or newer
- [NoteBlockAPI 1.7.0](https://www.spigotmc.org/resources/noteblockapi.19287/)

### **Installation Steps**

1. Download the latest Custom Jukebox jar from [Releases](https://github.com/Cobbleworks/Custom-Jukebox-Plugin/releases)
2. Download `NoteBlockAPI-1.7.0.jar` from the official NoteBlockAPI release page
3. Stop the server and copy both jars into its `plugins/` directory
4. Start the server once, then add `.nbs` files under `plugins/CustomJukebox/songs/`
5. Use `/jukebox play` to browse the library or create a `[jukebox]` sign
6. Use `/jukebox disc <player> <song>` as an operator to create a physical custom record

Song subfolders are shown as folders in the browser, so the directory structure can be used to group albums, areas, or event music.

### **Verifying Installation**

- Run `/plugins` and confirm that both `NoteBlockAPI` and `CustomJukebox` are green
- Run `/jukebox play` and confirm that the song browser opens
- Run `/jukebox reload` after adding a test `.nbs` file and confirm that it appears

## **Third-Party Plugins**

### NoteBlockAPI

[NoteBlockAPI](https://github.com/koca2000/NoteBlockAPI) reads and plays Note Block Studio files. It is a required server plugin and is not included in the Custom Jukebox release artifact. Version 1.7.0 or a compatible newer release must be installed separately.

NoteBlockAPI is maintained by its own contributors and distributed under the GNU Lesser General Public License v3.0. Questions about song parsing or sound playback should first be checked against its [project documentation](https://github.com/koca2000/NoteBlockAPI).

## **Configuration**

The generated `config.yml` controls playback volume and source limits.

| Setting | Description | Default |
|---------|-------------|---------|
| `volume.min` | Lowest value accepted by signs and the GUI | `0` |
| `volume.max` | Highest value accepted by signs and the GUI | `10` |
| `volume.default` | Initial volume for a new jukebox sign | `3` |
| `personal-default-volume` | Initial personal playback volume | `3` |
| `max-active-sources` | Combined limit for sign, record, and personal playback sources | `20` |
| `redstone.trigger-radius` | Blocks around a sign in which redstone activity triggers it (`0`-`8`) | `2` |
| `log-invalid-songs` | Log malformed or unreadable `.nbs` files during scans | `true` |

Values above `1` use Minecraft's extended audible radius behavior. A volume of `0` is silent.

## **How It Works**

### **Song Library**

Songs are stored below `plugins/CustomJukebox/songs/`. The plugin indexes the library and opens folders as inventory screens. `/jukebox reload` refreshes the index after files are added, replaced, or removed.

The browser shows the current folder in its title. The bottom row holds the controls:

| Control | Action |
|---------|--------|
| Back | Left-click goes up one folder, right-click returns to all songs |
| Volume | Left-click is louder, right-click is quieter; applies immediately |
| Play this folder | Left-click plays the folder and its subfolders in order, right-click shuffles |
| Now playing | Shows title, progress and state; click to pause or resume |
| Next song | Skips to the next queued song |
| Loop / Stop | Repeats the current song / stops playback and clears the queue |

Clicking a song plays it, shift-clicking adds it to the queue, and clicking the playing song pauses it. Players with `customjukebox.disc.create` can middle-click a song (creative mode) or press the drop key (`Q`) over it to take a custom record of it; this works in the sign editor too.

### **Jukebox Signs**

Write `[jukebox]` on the first line of a sign. The configuration screen opens after the sign editor closes, allowing the creator to select a song, volume, looping option, and redstone mode. Changes are applied with **Save & close**; **Test playback** saves and plays the song at the sign. Right-clicking a configured sign opens its controls and starts in the folder of its current song; sneak-right-click uses normal sign editing. Players without `customjukebox.sign.place` see which song the sign plays instead.

The sign stores its own configuration using Paper's persistent data container. `signs.yml` maintains a separate location index used by `/jukebox list-signs`.

### **Redstone Jukeboxes**

Sneak-right-click a jukebox with an empty main hand to open the same editor for the jukebox block: song, volume, looping, and redstone mode. A jukebox's redstone mode starts as `Toggle`, so after **Save & close** it plays its song whenever the jukebox is powered. Unlike signs, a jukebox reacts only to power that reaches the jukebox block itself, such as a lever or button on it, dust leading into it, or a repeater facing it; `redstone.trigger-radius` does not apply. Normal right-clicks still insert and eject records.

A configured jukebox shows its song name floating above it to players within about 12 blocks; the note turns green while it plays. The label is not saved with the world and is recreated whenever the chunk is loaded.

Set the redstone mode to `Ignore` to make it a play button instead: an empty-handed right-click plays the song, or stops it if it is playing (`customjukebox.jukebox.use`, granted to everyone by default). In `Toggle` and `Pulse` mode redstone stays in charge, and a right-click only shows the song in the action bar.

A record in the jukebox has priority: inserting one stops the configured song, and redstone and clicks are ignored until the record is removed. Breaking the jukebox removes its configuration. Configuring a jukebox needs `customjukebox.jukebox.configure`; without it, sneak-right-clicks behave as in vanilla.

### **Redstone Modes**

| Mode | Behavior |
|------|----------|
| `Toggle` | Starts playing when the sign or jukebox becomes powered and stops when power is removed |
| `Pulse` | Each rising redstone edge (power off → on) starts the song, or stops it if it is already playing |
| `Ignore` | Ignores redstone and responds only through the GUI |

A sign counts as powered when any block within `redstone.trigger-radius` blocks of it (a cube around the sign) is powered or is an active redstone component, such as a flipped lever, a pressed button or plate, or lit dust. With the default radius of `2`, a lever beside the sign, dust ending next to it, or a button on the far side of the wall it hangs on all work. Every sign in range of the same switch reacts, so one lever can start several signs. Set the radius to `0` to react only when the sign block itself is powered. Signs react to redstone events immediately and also re-check their power twice per second, so changes that fire no event nearby (pistons moving redstone blocks, long repeater chains) are still picked up.

Because any powered block in the cube counts, an unrelated circuit nearby (another sign's lever, a redstone torch, a powered door or copper bulb, a daylight detector) keeps a sign powered: a `Toggle` sign then starts as soon as it is saved and does not react to its own lever. The redstone button in the editor shows whether the sign is powered right now and which block supplies the power. Move the other circuit away, lower `redstone.trigger-radius`, or use a redstone jukebox, which only reacts to its own block.

### **Custom Records**

`/jukebox disc <player> <song>` creates a music disc whose persistent item data stores the song's relative library path. Its material is selected randomly from Minecraft's intact music discs; `MUSIC_DISC_11` and all disc fragments are deliberately excluded. The title and author shown on the item come from the indexed NBS metadata.

Insert the record into an ordinary jukebox to play the bound NBS song at the configured default volume. The record remains inside the block like a vanilla disc and can be ejected normally. Its song binding survives inventory transfers, dropped items, chunk unloads, hopper movement, and server restarts. If the corresponding `.nbs` file is renamed or removed, the record remains intact but cannot play until that song path is restored and `/jukebox reload` is run.

## **Commands**

| Command | Description |
|---------|-------------|
| `/jukebox play` | Open the personal song browser and playback controls |
| `/jukebox play <path or title>` | Start a song directly |
| `/jukebox stop` | Stop personal playback |
| `/jukebox disc <player> <path or title>` | Create a persistent physical record for an indexed song |
| `/jukebox reload` | Rescan the song library |
| `/jukebox list-signs` | List jukebox signs and redstone jukeboxes with their song; click an entry to prepare a teleport command |

## **Permissions**

| Permission | Description | Default |
|------------|-------------|---------|
| `customjukebox.play` | Use personal playback | `true` |
| `customjukebox.sign.place` | Create and configure jukebox signs | `op` |
| `customjukebox.jukebox.configure` | Set the song a jukebox plays when powered | `op` |
| `customjukebox.jukebox.use` | Play and stop a configured jukebox in `Ignore` mode by right-clicking it | `true` |
| `customjukebox.disc.create` | Create song-bound custom records | `op` |
| `customjukebox.disc.use` | Insert and play custom records in jukebox blocks | `true` |
| `customjukebox.admin` | Reload songs and list registered signs | `op` |

## **Building from Source**

**Requirements:** Java 25 and Maven 3.9+

```bash
git clone https://github.com/Cobbleworks/Custom-Jukebox-Plugin.git
cd Custom-Jukebox-Plugin
mvn clean verify
```

The plugin jar is written to `target/custom-jukebox-x.x.x.jar`. NoteBlockAPI is resolved from CodeMC for compilation and remains a separate runtime plugin.

## **License**

This project is licensed under the **MIT License**. See [LICENSE](LICENSE) for details.

## **Screenshots**

<table>
  <tr>
    <th>Custom Jukebox - Management GUI</th>
    <th>Custom Jukebox - Adventure Playback</th>
  </tr>
  <tr>
    <td><a href="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/raw/main/images/screenshot-management-gui.png"><img src="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/raw/main/images/screenshot-management-gui.png" alt="Custom Jukebox management GUI" width="450"></a></td>
    <td><a href="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/raw/main/images/screenshot-adventure-playback.png"><img src="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/raw/main/images/screenshot-adventure-playback.png" alt="A song playing during an adventure" width="450"></a></td>
  </tr>
  <tr>
    <th>Custom Jukebox - Sign Creation</th>
    <th>Custom Jukebox - Redstone Sign Setup</th>
  </tr>
  <tr>
    <td><a href="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/raw/main/images/screenshot-sign-creation.png"><img src="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/raw/main/images/screenshot-sign-creation.png" alt="Creating a jukebox sign" width="450"></a></td>
    <td><a href="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/raw/main/images/screenshot-redstone-sign-setup.png"><img src="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/raw/main/images/screenshot-redstone-sign-setup.png" alt="A jukebox sign connected to a redstone lever" width="450"></a></td>
  </tr>
  <tr>
    <th>Custom Jukebox - Registered Signs</th>
    <th>Custom Jukebox - Reload Command</th>
  </tr>
  <tr>
    <td><a href="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/raw/main/images/screenshot-registered-signs.png"><img src="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/raw/main/images/screenshot-registered-signs.png" alt="Listing registered jukebox signs" width="450"></a></td>
    <td><a href="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/raw/main/images/screenshot-reload-command.png"><img src="https://github.com/Cobbleworks/Custom-Jukebox-Plugin/raw/main/images/screenshot-reload-command.png" alt="Reloading the Custom Jukebox song library" width="450"></a></td>
  </tr>
</table>

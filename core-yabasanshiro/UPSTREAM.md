# YabaSanshiro libretro core

* Upstream: https://github.com/libretro/yabause, branch `yabasanshiro`
* Commit: `848ad362e946dee15ff6f9fa66a61366913eda8e`
* Licence: GNU GPL, version 2 or later (`src/main/cpp/ys/COPYING`, and the header of each source file)

`src/main/cpp/ys/` holds only the upstream files this build needs, with our changes already applied.
`den-changes.patch` is the complete list of those changes (`git apply` it to the commit above to get the same source).

## What we changed

* Boots with the built-in replacement BIOS when no console BIOS is present.
* Cartridge slot: automatic choice per disc (product codes from the Kronos project, GPLv2+), none, 1 MB / 4 MB RAM,
  4M / 32M save memory, and a user-supplied 16M ROM cartridge.
* Region choice; PAL games run at 50 Hz.
* `.m3u` playlists and disc swapping without restarting.
* Raw images without their description file (.img, .mdf, .bin) are recognised by content.
* `.chd` discs with a single track start, and the last track of any .chd is read reliably.
* `.ccd` images start (upstream computed a negative file size).
* Save states no longer depend on temporary files, and have a constant size.
* A busy-wait that kept one CPU core at 100% was removed; the app does the frame pacing.
* Shader programs are forgotten between games (the second game of a session drew nothing).
* A failed start reports an error instead of crashing, and several games can run one after another in one process.
* Analog triggers of the 3D pad start at zero instead of jumping to half on the first touch.
* `retro_den_chd_header`: reads a .chd disc's header (product code and title) without starting it.
* A full path in a player's own playlist is looked for next to the playlist; memory for save states is freed when a game closes.
* Live changes of resolution and frame skip; a call that writes save memory to disk at once.

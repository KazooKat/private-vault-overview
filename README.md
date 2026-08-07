# Private Vault Overview

A client-side [Fabric](https://fabricmc.net/) mod for Minecraft 26.2 that remembers what is inside
your vaults, so you can see all of them at once without opening each one.

Servers that sell "private vaults" hand them out as commands — `/pv 1`, `/pv 2`, and so on — and the
only way to find out what is in one is to open it. This mod watches you open them and keeps a
picture: a gallery of tiles, one per vault, each showing the contents as they were the last time you
looked.

Everything is client side. The server is never sent anything it would not have received anyway, and
nothing here works by asking it questions.

## Using it

![The gallery, with one captured vault](docs/screenshots/gallery-captured.png)

Press <kbd>`</kbd> (grave/tilde) in game to open the gallery. The key is rebindable under
**Options → Controls → Private Vault Overview**. The same key, or <kbd>Esc</kbd>, closes it.

- **"+"** creates a vault. New vaults are named `Vault N` and given the command `/pv N`.
- **Clicking a tile** sends that vault's command, which is how you open the vault — and how the mod
  gets a look inside it.
- **The pencil** in a tile's top-right corner opens the editor: name, command, icon, bookmark, and a
  two-click delete.
- **Bookmarked** vaults are pulled into a **★ Bookmarked** section at the top.
- A vault nobody has opened yet shows a **NO DATA** watermark instead of a grid.

![A vault that has never been opened](docs/screenshots/gallery-nodata.png)

### Commands, and the leading slash

The editor's command field shows the command **as you would type it into chat**, including the
leading slash. What gets stored is one slash shorter — the form that actually goes on the wire, which
is what vanilla's own chat screen sends.

That distinction matters for commands that genuinely begin with a slash. WorldEdit's `//set stone` is
typed with two slashes and stored as `/set stone`, and both halves of the round trip preserve it, so
opening and closing the editor without typing anything never changes what you have configured.

## The two capture paths

Capture arms whenever a command you have configured is sent — and it does not matter which way you
sent it. Both of these work, and both run the same code:

1. **You click the vault's tile** and the mod sends the command on your behalf.
2. **You type the command into chat yourself.**

Either way the sequence is the same: the outgoing command is matched against your configured vaults;
if one matches, the next container screen the server opens within five seconds is attributed to that
vault. While it is open its contents are re-read every tick — the server sends them in a packet of
its own that lands a tick or more after the screen appears — and the last good reading is written to
your profile when you close it.

Nothing else is claimed. Pressing <kbd>E</kbd> while a vault command is still in flight cannot
overwrite a vault with your crafting grid — but it is worth being precise about *why*, because the
obvious answer is wrong. Slots belonging to your inventory are skipped when a container is read, and
that alone would not save you: the 2×2 crafting grid and its result slot are not part of your
inventory container, so they would sail through that filter as five perfectly good "container"
slots. What actually protects you is that the player's own menus are the only ones numbered zero —
every menu a server opens is numbered from one — and a menu numbered zero is refused before it can
be claimed at all.

An armed capture that never gets a container gives up silently after five seconds.

## Where it is stored

Profiles live under your game directory, one file per destination:

```
config/private-vault-overview/<destination>.json
```

`<destination>` is `sp_<save folder>` in singleplayer and the server address in multiplayer, with
anything outside `[A-Za-z0-9._-]` replaced by `_` — so a singleplayer world in the folder
`New World` becomes `sp_New_World.json`. It is the folder, not the name you see in the world list,
precisely because two worlds can share a name but never a folder: a second `New World` lives in
`New World (1)` and gets `sp_New_World__1_.json`. Vaults configured on one server therefore never
show up on another.

Writes go to a temporary file and are moved into place. A profile that cannot be parsed is moved
aside as `.bak` when possible; if that backup cannot be made, the mod refuses to save over the file
at all for the rest of the session and says so, since a file it could not parse may still be one
missing brace away from everything you had.

Each profile carries a `formatVersion`; this release writes version 1, and a file without the field
is read as version 1.

## Building

```
gradlew build
```

The mod jar is written to `build/libs/private-vault-overview-1.0.0.jar`. Java 25 is required.

## Testing

```
gradlew test                # 62 unit tests, no game required
gradlew runClientGameTest   # drives a real client through the whole mod
```

`runClientGameTest` launches an actual Minecraft client, creates a world, and clicks through the
gallery, the editor, the icon picker, a full container capture, the delete flow and a quit-and-rejoin
that proves the profile is read back off disk. Screenshots go to
`build/run/clientGameTest/screenshots`; the set in [`docs/screenshots/`](docs/screenshots) is a copy
of one such run, kept so the rendering can be reviewed without running the game.

It is deliberately **not** wired into `gradlew build`, which never opens a window.

The test registers two throwaway server commands, `/pvtest` and `/pvtestempty`, to stand in for a
vault plugin. They live in the `gametest` source set, whose output is on the classpath of
`runClientGameTest` **and nothing else** — not `runClient`, not `runServer`, and not the published
jar. Nothing about them ships.

## Known limitations

- **Capture has never been run against a real vault plugin.** The automated test proves the pipeline
  end to end, but the server half of it is a stand-in command registered by the test that answers by
  opening a chest. A real plugin decides *which* container to open; the packets it sends to do so are
  the same ones the test produces, so the client-side path is identical — but that last claim is
  reasoned, not measured.
- **The one-second settling margin is a guess.** An all-empty snapshot is only believed after the
  container has been watched for 20 ticks (`CommitPolicy.EMPTY_CAPTURE_MIN_TICKS`). That figure is a
  deliberately generous margin over a server round trip, not a measured one. On a very laggy server
  an emptied vault could read stale until it is opened again — which is the safe direction to be
  wrong in, since the alternative is erasing a real capture.
- **Commands that differ only by a leading slash collide.** Matching strips one leading slash before
  comparing, so a vault opened by `/set stone` and one opened by `//set stone` look identical to the
  matcher. The first one in the profile wins.
- **The five-second arm window is not adjustable.** If a server takes longer than that to open the
  container, or you leave your inventory open through the window, the capture is quietly abandoned
  and the tile keeps its previous contents.
- **Deep containers are drawn truncated.** A tile's mini grid is six rows; anything taller is stored
  in full but only the first six rows are drawn.
- **Stored contents are not portable across Minecraft versions.** Captured stacks are written in the
  item format of the version that captured them, so a profile carried to a game version that no
  longer understands them decodes those slots as "Unknown item" barriers. It is cosmetic and it
  heals itself: the next time you open that vault, the capture is rewritten in the current format.
  Names, commands, icons and bookmarks are plain strings and are unaffected either way.

## License

MIT — see [LICENSE](LICENSE).

# Private Vault Overview

A client-side [Fabric](https://fabricmc.net/) mod for Minecraft 26.4.1 that remembers what is inside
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

- **"+"** creates a vault. It is named `Vault N` and given the command `/pv N`, where `N` is the
  lowest vault number no tile already opens — so deleting the tile for vault 3 and then adding one
  gets vault 3 back, rather than a number nothing on the server answers to. (`pv` is a setting; see
  [Settings](#settings).)
- **Clicking a tile** sends that vault's command, which is how you open the vault — and how the mod
  gets a look inside it.
- **The pencil** in a tile's top-right corner opens the editor: name, command, icon, color, bookmark,
  and a two-click delete.
- **The star** beside it bookmarks a vault without opening the editor at all.
- **Bookmarked** vaults are pulled into a **★ Bookmarked** section at the top.
- A vault nobody has opened yet is drawn in red, its cells empty, with a **NO DATA** watermark across them.
- **Hovering a cell** names the item and tells you how many of it there are. Mods that draw
  extras on item tooltips see the real stack here too — with [Tweakeroo](https://modrinth.com/mod/tweakeroo)'s
  `tweakShulkerBoxDisplay` on, hovering a shulker box in a vault pops its contents preview,
  exactly as it does in a real container screen. Searching marks the matches inside that
  preview; see [Inside shulker boxes](#inside-shulker-boxes).

![A vault that has never been opened](docs/screenshots/gallery-nodata.png)

The title bar holds three things: the search box on the left, and the sort toggle and **Settings**
on the right.

## Colors

Each vault takes a color of its own, typed into the editor as `#RRGGBB` — or clicked from the 24
preset squares under the field: Minecraft's sixteen dye colors, in the order the game knows them,
plus eight the dye set lacks (gold, teal, sky, lavender, mint, hot pink, maroon, navy). Clicking a
square types its hex value into the field, so the presets and the field are one mechanism — what a
click stores, a keystroke can adjust. The color tints that vault's border and its name, which is
what makes one tile findable in a gallery of forty.

![A vault with a color set](docs/screenshots/gallery-color.png)

The square beside the field previews the color **actually stored**, not what is in the box — so a
half-typed `#33` shows an empty square rather than a color that is not there. Anything that is not a
whole six-digit hex value means no color, and clearing the field clears it. Pure black is a real
choice: `#000000` is stored as a color, and the tile's name really does go black, which the preview
square will show you before you commit to it.

The hover highlight still wins over whatever you pick, so a color can never cost you the feedback
that tells you which tile you are about to click.

## Stack counts

Turn on **Stack numbers** and every cell holding more than one item wears its count in the corner.

![The gallery with stack counts turned on](docs/screenshots/gallery-counts.png)

With the setting off, holding <kbd>Left Shift</kbd> shows them for as long as you hold it — the
setting is the permanent answer, the key is the glance. (Left Shift specifically, so anything you
have bound to Right Shift keeps working.)

Either way, the hover tooltip carries the exact count regardless.

## Searching

Type into the search box and every cell that matches is outlined in gold; everything else is dimmed.

![Searching the gallery for "diamond"](docs/screenshots/gallery-search.png)

A query matches an item's registry path (`diamond_ore`) or its display name (`Diamond Ore`), case
insensitively, so both "diamond" and "Ore" find the same cell.

Vaults with nothing that matches are hidden while the search is running, the ender chest included,
so only the vaults worth opening are left. Vaults nobody has opened are hidden too, since there is
nothing in them to match. If no vault matches at all, the heading says "(no matches)". Clearing the
box brings every vault back.

### Inside shulker boxes

The search looks inside the boxes too. A shulker box in a vault is searched along with everything
else, and when the thing you asked for is **inside** one, the box is outlined in **aqua** rather
than the gold — gold means "here it is", aqua means "it is in this box". A box that answers in its
own right, like a search for "shulker", is a gold hit as it always was.

Nothing is asked of the server for this: a packed shulker box carries its contents with it, and the
mod already stored them the last time you looked in the vault. Any item that keeps its contents that
way is searched the same, so a modded backpack usually works without the mod knowing it exists.

Hovering an aqua box lists what matched, under a **Matches inside:** heading, with counts — five of
them and then a total, so a box of nothing but matches cannot put a tooltip taller than the screen
over the gallery.

And with [Tweakeroo](https://modrinth.com/mod/tweakeroo)'s `tweakShulkerBoxDisplay` on, the preview
that pops over a hovered box **marks the matches inside it with an enchantment glint** — so the item
you searched for is picked out where you can see it, in place, in the box's own grid.

That mark travels on the item rather than being drawn over the preview, which is why it works at all:
the preview belongs to Tweakeroo, and this mod does not know or care where on your screen it puts it.
The trade is that while a search is running the glint in a preview means "this matched" and nothing
else — items that are genuinely enchanted but did not match are shown without theirs. Only previews
of boxes with a match in them are touched; hover anything else and it looks exactly as it always has.

Nested boxes are followed as far as three deep, so a box inside a box is not a hole in the search
either. There is no setting to turn any of this off, and searching costs nothing while the box is
empty.

Two keys behave specially **while the box has focus**, both deliberately:

- The key that opens the gallery types into the box instead of closing it. Its default is the grave
  key, which is a printable character, so without this rule searching for a word containing it would
  shut the screen.
- <kbd>Esc</kbd> clears the search and steps out of the box. A second press closes the gallery.

Left-clicking anywhere in the gallery below the title bar also steps out of the box.

## Sorting, and dragging tiles into an order

The **Sort:** button in the title bar switches between the two orders:

- **Sort: Numeric** — by vault number, which is what the gallery has always done.
- **Sort: Custom** — the order you arranged, and tiles can be dragged.

In custom mode, press a tile and drag it. A translucent copy follows the cursor and a gold bar shows
the gap it would land in; let go and it lands there. A press that does not move is still a click, so
dragging costs you nothing when you meant to open the vault.

![A tile mid-drag, with the ghost and the gold insertion bar](docs/screenshots/gallery-drag.png)

![The same tiles after the drop](docs/screenshots/gallery-custom-sort.png)

Tiles only reorder **within their own section** — a bookmarked vault dropped among the unbookmarked
ones is not a request to un-bookmark it, and the gold bar simply stops being drawn once the cursor
crosses the boundary, so the refusal is on screen before you let go. Use the star for that.

Turning custom sorting on records the order the gallery was already showing, so the tiles never jump
at the moment you switch. Turning it off and on again keeps an arrangement you made rather than
flattening it back to numeric.

Once the tiles are where you want them, the **Lock:** button beside **Sort:** keeps them there.
With the lock on, the custom order still shows but nothing can be dragged — a press on a tile opens
the vault at once, exactly as it does in numeric mode. The button is greyed out in numeric mode,
where there is no arrangement to protect, and the lock is remembered per profile.

![The title bar with the lock on](docs/screenshots/gallery-locked.png)

## The ender chest

Every server has an ender chest whether or not it sells vaults, so it gets a pinned tile of its
own — in the **★ Bookmarked** row, holding the rightmost slot. Bookmarks flow in from the left as
they always have; the ender chest sits flush against the right edge, and with few bookmarks the
gap in between is just the row being honest about which tiles are yours. On a window too narrow to
share, it keeps the row and the bookmarks start below it.

![The ender chest tile, right-aligned in the bookmarked row](docs/screenshots/gallery-ender.png)

It works like any other tile: click it to open the ender chest, and what you saw is drawn in it
afterwards. Its name, command and icon are editable. It has no star and no Delete — and no Bookmark
button in its editor either: it is pinned into that row already, and it is not one of your
vaults to remove. It cannot be dragged, and dragging bookmarks around it never displaces it.

It answers to **`/ec` and `/enderchest`** as fixed aliases however you type them, *and* to whatever
command you point it at. So a server that calls it something else is one edit away, the aliases keep
working alongside that edit, and clicking the tile — which sends its configured command — captures
just as typing does.

**Where that collides:** a vault of your own configured with the command `ec` wins outright. You
said what `ec` means on that server, and a built-in alias must not overrule you — so typing `/ec`
captures into *that vault*, not the pinned tile. And if the pinned tile is still on its default `ec`,
clicking it sends the same string and lands in that vault too. It is a misconfiguration rather than a
feature, but it is the safe direction to resolve it in, and worth knowing about if a capture ever
turns up somewhere surprising.

Turning **Ender chest tile** off in settings does not merely hide it: the mod stops claiming `/ec`
as one of its commands at all. Recording the contents of a container you have said you do not want
to see is not something a display setting should still be doing.

## Settings

**Settings**, top right of the gallery.

![The settings screen](docs/screenshots/settings-screen.png)

Everything here is **per profile**, which means per server: a server whose command is `/vault` does
not make another server's `/pv` wrong.

| Setting | Default | What it does |
| --- | --- | --- |
| **Vault command base** | `pv` | The first word new vaults are given. Blank falls back to `pv`. Only *new* commands are built from it — changing it leaves your existing tiles alone. |
| **Auto-naming** | Off | Rename a vault to its container's own title every time one is captured. |
| **Stack numbers** | Off | Draw stack sizes in the mini cells. |
| **Custom sort** | Off | The same switch as the title bar's **Sort:** button. |
| **Auto-add typed vaults** | On | Make a tile for a vault command you typed that has none. |
| **Ender chest tile** | On | Show the pinned ender chest tile, and claim `/ec` for it. |
| **Tile size** | Small | How big the tiles are drawn: **Small**, **Medium** or **Large**. |
| **Performance** | | Opens the screen below. |

### Performance

The gallery draws every visible cell every frame, and a window full of full vaults is a thousand
item sprites. Most machines do not notice. For the ones that do, **Settings → Performance** has
three switches, each of which draws less:

| Setting | Default | What it does |
| --- | --- | --- |
| **Enchant marker** | On | Tints the slot behind an enchanted item purple. This is what stands in for the enchantment glint, which the gallery never draws: the game re-renders a glinting sprite from scratch every frame instead of serving it from its cache, and a vault of enchanted gear is exactly the case that made the gallery slow. The tint is free. |
| **Item sprites** | All | **Hovered tile** draws sprites only in the tile under the cursor and a plain grey square in every other filled cell. The sprites are most of what the gallery costs. |
| **Cell grid** | Lines | **Flat** drops the lines between cells and draws each grid as one block. The last few percent. |

![The performance screen](docs/screenshots/performance-screen.png)

![The gallery with all three switched: no sprites, flat grids](docs/screenshots/gallery-reduced.png)

Everything else is done for you: tiles scrolled out of view are never drawn, a vault's contents are
decoded once and cached, and the profile is written to disk on a background thread so that a star
clicked in a gallery of three hundred vaults does not stall the game while sixteen megabytes of JSON
go out.

Every change is written as you make it and saved on the way out, so <kbd>Esc</kbd> saves exactly as
**Done** does — there is nothing to discard.

### Auto-naming overwrites the name you had

This one is worth being explicit about, because it is not a merge. With the setting on, **every**
accepted capture replaces the vault's display name with the container's title, whatever you had
called it. The point of the setting is that the server knows what a vault is called better than
`Vault 4` does, and a vault auto-added from a typed command has no name worth keeping.

The alternative — renaming only names that "look automatic" — would silently stop working the first
time a server titled a container `Vault 4` itself, which is a worse failure than an honest one. If
you want your own names, leave it off. A capture that was not accepted renames nothing, and a title
longer than 48 characters is cut to that.

### Tile size

Small (the size the gallery shipped with), Medium and Large, cycled by clicking the button.

![The gallery at the large tile size](docs/screenshots/gallery-large.png)

Only the mini grid scales — the header band, the paddings and the star and pencil targets stay the
size they were, since they are drawing a 16px icon, a line of text and two things you have to hit
with a mouse. Larger tiles mean fewer of them across the window, which is the setting doing its job.

## Auto-add: typing a vault command you have no tile for

You should not have to configure a vault twice. You have already told the server which vault you
want by typing `/pv 7`; if no tile matches that, the command still says everything a tile needs.

![A tile made by typing its command](docs/screenshots/gallery-autoadd.png)

So one gets made, named `Vault 7`, **and armed** — the visit that created the tile is the visit that
fills it in, rather than one you have to make twice.

Only commands of exactly the configured shape qualify: the base word, a space, and a plain positive
number. Nothing is added for `pv 7 give`, `pvx 7`, `pv`, `pv 0`, `pv -3`, `pv 1.5` or `pv 007` —
this rule runs on commands the mod does *not* recognise, so a loose one would invent vaults out of
other mods' commands.

Turn **Auto-add typed vaults** off if you have curated your gallery and do not want it growing a
tile every time you poke at a vault you left out on purpose.

## Commands, and the leading slash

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

The settings above live in the same file, beside the vaults they apply to. The ender chest tile is a
key of its own rather than one of the entries — which is what keeps it out of everything that walks
that list, and why nothing has to special-case it to leave it alone.

Writes go to a temporary file and are moved into place. A profile that cannot be parsed is moved
aside as `.bak` when possible; if that backup cannot be made, the mod refuses to save over the file
at all for the rest of the session and says so, since a file it could not parse may still be one
missing brace away from everything you had.

Each profile carries a `formatVersion`; this release writes version 1, and a file without the field
is read as version 1. Every setting added since has a default that an absent key produces, so a
profile written by an older build loads with no conversion step.

## Building

```
gradlew build
```

The mod jar is written to `build/libs/private-vault-overview-1.6.0.jar`. Java 25 is required.

## Testing

```
gradlew test                # 202 unit tests, no game required
gradlew runClientGameTest   # drives a real client through the whole mod
```

`runClientGameTest` launches an actual Minecraft client, creates a world, and clicks through the
gallery, the editor, the icon picker, a full container capture, the delete flow and a
quit-and-rejoin that proves the profile is read back off disk. It also drives every v1.1 feature at
runtime: a vault auto-added from a typed command, the settings screen, auto-naming, per-vault
colors, stack counts, the search box, a scrolled press-move-release drag that reorders tiles, the
pinned ender chest, and the tile size setting with a click landing at the size it chose. The
captured container includes a packed shulker box, so the search phase types a query that only its
contents answer and checks both the aqua verdict and the marked stack the preview hook is handed.
Screenshots
go to `build/run/clientGameTest/screenshots`; the set in
[`docs/screenshots/`](docs/screenshots) is a copy of one such run, kept so the rendering can be
reviewed without running the game.

A second, shorter test forces a vault's stored contents to fail to decode and checks the gallery
tries (and logs) it once, not on every frame, and that a recapture decodes it again.

It is deliberately **not** wired into `gradlew build`, which never opens a window.

The same task also carries a gallery benchmark that does nothing unless `PVO_BENCH` is set.
`PVO_BENCH=1 gradlew runClientGameTest` seeds 300 vaults and prints `BENCH` lines with the gallery's
per-frame cost, frame time and GUI draw calls for idle, searching and dragging, then checks every
search verdict against the old search code. `PVO_BENCH_ONLY` skips the other two tests,
`PVO_BENCH_STEADY` skips the one-off timings (save, join, first keystroke) and `PVO_BENCH_SHOTS` saves
comparison screenshots. The draw-call counter and the forced decode failure are mixins in the test
mod, so neither reaches the mod jar.

The test registers four throwaway server commands — `/pvtest`, `/pvtestempty`, `/pv <n>` and `/ec` —
to stand in for a vault plugin. They live in the `gametest` source set, whose output is on the
classpath of `runClientGameTest` **and nothing else** — not `runClient`, not `runServer`, and not
the published jar. Nothing about them ships.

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
  in full but only the first six rows are drawn, at every tile size.
- **The hold-<kbd>Left Shift</kbd> count override is not covered by the automated test.** It reads
  the key straight from the keyboard state (SDL, as of 26.4), which the test harness's synthetic
  key events cannot reach, so that one gesture is confirmed by hand rather than by the suite.
- **The glint that marks a search hit in a Tweakeroo preview is not rendered by anything the test
  runs.** The suite asserts the stack handed to the preview hook — the matching item marked, the one
  beside it not, both still in their own slots — which is this mod's entire half of it. What
  Tweakeroo then draws with that stack is Tweakeroo's, and is confirmed by hand.
- **A search hit inside a box is only ever as fresh as the last look.** The contents of a packed
  shulker box are the ones captured with the vault; move things in or out of the box somewhere else
  and the search answers from the old picture until that vault is opened again. This is true of the
  cells themselves as well, and is what the mod is.
- **Stored contents are not portable across Minecraft versions.** Captured stacks are written in the
  item format of the version that captured them, so a profile carried to a game version that no
  longer understands them decodes those slots as "Unknown item" barriers. It is cosmetic and it
  heals itself: the next time you open that vault, the capture is rewritten in the current format.
  Names, commands, icons, colors and bookmarks are plain strings and numbers, and are unaffected
  either way.

## License

MIT — see [LICENSE](LICENSE).

# Turtles in Time sprite editor

A desktop viewer and editor for the sprites in *Teenage Mutant Ninja Turtles IV: Turtles in Time* (SNES, USA, headerless 1 MiB LoROM, internal title `T.M.N.T. 4`).

## Run

```
mvn package
java -jar target/SNESTurtlesInTimeEditor-1.0-SNAPSHOT.jar "path\to\Teenage Mutant Ninja Turtles IV - Turtles in Time (USA).sfc"
```

The ROM path is optional. Without it, the editor reopens the last ROM you used. Requires JDK 25.

## Saving: the editor writes a patch, never the ROM

The ROM file is only ever read. **File > Save patch** (Ctrl+S) saves every edit as a BPS patch beside the ROM, named like it: `Turtles in Time (USA).sfc` gets `Turtles in Time (USA).bps`. Opening the ROM applies that patch again, so you carry on where you left off. If there's no `.bps` but there is a `.ips` with the ROM's name, that one is applied.
- **Playing:** Mesen, Snes9x and bsnes apply a patch with the ROM's name from the same folder when they load the ROM ("soft patching"), so you can play the edits without a patched copy. In Mesen this is an emulation setting; check it's on.
- **Save patch as...** writes the patch somewhere else, or as IPS (pick a name ending in `.ips`). Opening the ROM only finds a patch named like the ROM. **Open patch...** applies any other BPS or IPS patch to the ROM as opened, and saving then writes back to that patch.
- **Export patched ROM...** writes a patched copy to a new file, for flash carts and emulators that don't patch. It refuses the ROM being edited.
- **BPS or IPS:** BPS stores checksums of the ROM it was made from, of the result, and of itself. Applying it to a different ROM fails with a message instead of producing a broken game. IPS has no checks, but more tools read it. The editor's 2 MiB expanded ROM fits in either.
- The patch covers the whole file as it is on disk, including a 512-byte copier header if the ROM has one, and the header checksum is fixed in the patched ROM.
- Added characters are still saved in `<rom file>.characters` beside the ROM (see [Added characters](#added-characters)). They aren't part of the game yet, so they aren't in the patch.

### How the patches are written

- **BPS** (`Patch.bps`): `BPS1`, then the source size, target size and metadata size (0) as BPS variable-length numbers. Then the actions, each a number holding (length − 1) × 4 + kind:
  - SourceRead (0) for 4 or more bytes left as they are.
  - TargetRead (1) for changed bytes, which follow in the patch.
  - TargetCopy (3) for runs of 8 or more equal bytes, such as the expanded ROM's fill. The run's first byte is written once and the rest copies it from the output.
  - It ends with the CRC32s of the source, the target and the patch. Reading also handles SourceCopy (2), for patches from other tools.
- **IPS** (`Patch.ips`): `PATCH`, then records of a 3-byte offset, a 2-byte length and the bytes. Changes up to 5 bytes apart share a record, and runs of 8 or more equal bytes use the run record (length 0, count, byte). It ends with `EOF`. Records can't start at `$454F46` (it reads as `EOF`), so the editor refuses IPS for ROMs bigger than that (about 4.3 MiB).
- **Checked:** a copy of the original ROM was edited through the Enemy sprites tab: Baxter's health 7, a piece moved in every frame, and Apply to ROM, which expanded the ROM to 2 MiB.
  - Save patch wrote `t.bps` (1,673 bytes) and Save patch as... wrote `t.ips` (1,793 bytes). The ROM file's MD5 was the same as before.
  - A separate BPS/IPS applier, written in Python from the format descriptions, turned both patches into the same 2 MiB ROM. In Mesen, that ROM's Baxter was type `$144` with the edited health.
  - Opening the ROM again applied `t.bps` (Baxter's health read back as 7). Export patched ROM gave the same bytes as the Python applier. Save patch and Export both refused the ROM's own path.
  - 200 random edits, some growing the file, round-tripped through both formats. A BPS patch applied to the wrong ROM was refused.
  - **Not checked:** an emulator applying the patch by itself. Mesen's headless test runner, which these checks use, didn't apply a patch beside the ROM and didn't accept one on its command line. Soft patching in the Mesen, Snes9x and bsnes windows wasn't tried.

## Sprites (on screen) tab

All 454 animation frames of the four playable turtles, built from their pieces exactly as the game draws them, in the right colours.

- Pick a frame from the thumbnails, filter by turtle, step through frames, or press **Play** to animate.
- Edit the frame directly with Pencil, Fill or Picker. A right-click picks a colour. Every pixel maps back to the ROM tile it comes from, so your edits are what the game will show.
- Some frames share graphics. For example, all four turtles' idle stance uses the same tiles with different palettes. The info line lists the frames that share graphics with the current one, because editing one changes the others.
- **Source sprites** (last entry in the filter list) shows each shared drawing once instead.
  - There are 60. 57 are used by all four turtles, and 3 by some of them.
  - Each thumbnail is labelled with the frame it's shown as and how many frames use it, for example "src 0 ×4" for the standing body used by frames 0, 138, 248 and 348.
  - Only the shared body is shown. The weapon and the hand holding it are drawn separately for each turtle, so they're hidden here. Edit them in a turtle's own frames.
  - Painting a source sprite, or importing a PNG into one, changes every frame that uses it. The info line lists those frames.
  - Piece tools (Move, Flip, Add, Duplicate) are turned off here, because piece positions belong to each frame.
  - A turtle stops appearing in a source sprite once it has been given its own graphics (Characters tab).
- **Export PNG / Import PNG**: round-trip a whole frame through another paint program. Indexed PNGs keep their colour numbers, and colour 0 is transparent.
- **Palette**: each turtle's real in-game palette. Double-click a swatch to edit it, then use **Write palette to ROM**. Only colours 2–14 are stored in the ROM.
- **Piece outlines** shows how the frame is cut into 8x8 and 16x16 hardware sprites. **Shared tiles** marks pieces such as shadows and dust that come from a common tile set. Those pieces aren't part of the frame's own graphics and can't be edited here.

**Selected colour outline:** a dotted line (white with black dashes) surrounds every pixel in the selected palette colour, so you can see where a colour is used before painting or changing it. Every tab you paint in does this:
- **Sprites:** the turtle's own colours; the shared effects colours aren't outlined.
- **Tile sheet:** the pixel editor.
- **Enemy sprites:** the paint colour in the palette picked in the colour grid.
- **Select screen:** the current portrait's column.
- **Stage maps:** the edited layer, in the selected tile's palette, and the tile's pixel view.
- **Title screen:** the background in the palette set under Tiles, or the logo in the selected piece's palette with the logo tools, plus the tile and piece pixel views.
- **All graphics:** the canvas.

It's hidden at 1x zoom, where it would cover the pixels.

Undo/redo (Ctrl+Z / Ctrl+Y) covers sprite edits. The tabs whose edits wait for **Apply to ROM** (Stage maps, Title screen, All graphics, Enemy sprites) keep their own history of the last 200 steps until Apply; after it, Ctrl+Z undoes the ROM write. PNG export and import dialogs start in the ROM's folder, and exports get a `.png` name. **Save patch** saves the edits as a patch beside the ROM (see [Saving](#saving-the-editor-writes-a-patch-never-the-rom)).

### Piece tools (Sprites tab)

- **Move piece**: click a piece, then drag it or nudge it with the arrow keys. Delete removes it.
- **Flip H / Flip V** apply to the selected piece.
- **Add 8x8 piece**: gives the frame one new blank tile and a new piece using it, then you paint it.
  - It needs the 2 MB ROM, and the frame must have a free tile; each player can use at most 48 tiles per frame.
  - New piece layouts have to live in bank `$08`, which has about 400 bytes free. That's roughly 80 more pieces across all frames.
- Several frames can share one piece layout. Moving a piece changes all of them, and the info line lists them.

### Weapons

- The thumbnail filter has **<turtle>: frames with a weapon** entries.
- **Paint: weapon only / body only** locks the other part and dims it.
- In poses all four turtles share (about 70 frames each), the weapon and the hand holding it are drawn separately from the body. These are the second tile block, and they belong to that turtle alone.
- In a turtle's own poses (standing, walking, its attacks) the weapon is part of one drawing, so the lock doesn't apply there. Those drawings belong to that turtle alone, so painting them is safe anyway.
- Weapons share palette colours with the body: blades and sai use the greys (12–14), and the nunchucks and bo use the shell browns (5–8).

### New frames

**Duplicate frame** adds a new frame, numbered 454 and up, as a copy of the current one, and asks which character it belongs to.
- The new frame gets its own copy of the tiles, so painting it leaves the original alone.
- It shares the original's piece layout, so it uses no bank `$08` space. Moving its pieces moves the original's too.
- The first time, the ROM is expanded and the game's frame tables are moved to the new space. There is room for 2,048 frames.
- Put the new frame in an animation from the Animations tab.

## Animations tab

Shows all 121 turtle animation scripts. Each one plays at its in-game speed, and you can edit its frame list.
- A script can be any length:
  - A shorter one is rewritten in place, and the words it no longer uses are filled with `$FFFE`, so it keeps its room and can grow back without moving. The game stops at the script's own end marker and never reads them; `$FFFE` has bit 15 set but is no frame (`$7FFE` / 3 = 10922), and no original script word equals it.
  - A longer one moves to the free end of bank `$01` (about 480 bytes, roughly 240 frame entries in total), and every place found that starts it is repointed.
  - 116 of the 121 scripts have known starting points. The other 5 can only get shorter for now.
- Speed (delay) is editable for 112 of the 121 scripts:
  - 41 take it from a per-turtle table, so changing one turtle's speed leaves the others alone.
  - The rest share it with the code that starts them. The info line lists every script that would change with it.
- Attacks also have their own timer, so slowing an attack animation cuts it short rather than making the attack last longer. This was checked in Mesen. To change that timer, use the **Length** field on the Hit boxes tab.

## Characters tab

- **Expand to 2 MiB**: grows the ROM to make room for new data. It also happens automatically when a feature needs it.
- **Give <turtle> own graphics**: copies every tile block the turtle shares with the other turtles into the new space. After that, redrawing that turtle changes only that turtle. This is the first step in turning a slot into a new character.
- **Characters list:** the four turtles and any added characters, with **Add character...**. See [Added characters](#added-characters).
- **Weapons:** "Give X the weapon and moves of Y" points X's animation and pose tables at Y's.
  - The bodies are drawn alike and coloured by palette, so X keeps its own colours, health, stats and name.
  - X then fights with Y's weapon and animations, and with Y's reach, hit sounds, special attack and throw range (see [Attack reach](#attack-reach)).
  - Checked in Mesen: Leonardo with Raphael's sai stands and attacks correctly in blue. With Donatello's moves, Leonardo's first hit uses the bo's attack type `$19`, whose hit box is `$28` wide instead of Leonardo's `$18`. With Donatello's or Raphael's moves, Leonardo's special attack runs that turtle's special-attack state (`$33` or `$0B`).
- **Power ratings** (per turtle): the manual's five ratings (pages 10–13 of the [manual](https://www.videogamemanual.com/snes/Teenage%20Mutant%20Ninja%20Turtles%20IV%20-%20Turtles%20in%20Time%20(USA).pdf)), each shown with the manual's 1–8 bar and the numbers the game really uses. See [How the power ratings are stored](#how-the-power-ratings-are-stored-traced-in-mesen).
  - **Normal attack:** damage of combo hits 1, 2 and 3 onward, Raphael's alternative third hit, and the jump attack.
  - **Rush attack:** damage of the dash attack (Y while dashing), the Snake Killer (dash, B then Y) and the Foot Flinger (dash, B and Y together).
  - **Special technique:** the special attack's damage, and its cost in health.
  - **Defense:** max health, knocked-flying damage and **damage taken**, a multiplier on the damage every hit does to that turtle (steps of 1/16; 0.5 halves it, 0 makes the turtle invulnerable). The game has no such setting: in the original every turtle takes the same damage, so the first change patches it in (below).
  - **Speed:** walking speed in pixels per frame, plus the speed when `$82` is 2 or 7 (probably the surfing stages), which is the same for everyone. Dashing is 3 pixels per frame for every turtle.
  - **Other attacks:** the rest of the damage table, for moves not identified yet.
  - Damage is what one hit takes off an enemy's health; the stage 1 Foot Soldier has 16.
  - Max health was confirmed in Mesen: the game starts at 80, 96, 64 and 48, and an edit to 200 works. Changing it also updates the pizza cap and rescales the HUD bar, so a full bar is still 16 segments.
  - Special attack cost and knocked-flying damage are read from the code and haven't been tested in-game yet.
- **Names**: the HUD names (4 letters) and the full names, using A–Z and spaces. They're edited in place, so the full names can't be longer than the originals.

Structural changes such as expanding the ROM, separating graphics and adding pieces can't be undone. The ROM file is never changed, so you can always start over by moving the patch away, or keep a copy with **Save patch as...**.

## Added characters

Add characters alongside the four turtles, from the **Characters** tab (**Add character...**), and edit them like the turtles. For now they live only in the editor: they aren't written into the ROM, so playing the ROM still shows the four turtles. Putting them in the game is the next stage.

- **Kinds:**
  - **New turtle:** made from one of the four turtles. It shares that turtle's body drawings (source sprites); its colours, weapon, moves, stats, names, hit boxes and portrait are its own.
  - **Shares a source:** made from an added character, sharing its body drawings. Use it for a group of characters drawn alike, such as several Foot Soldier variants. Painting a shared body in any of them changes all of them (and the turtles too, if the group started from a new turtle).
  - **Unique:** made from a turtle or an added character, with nothing shared, for a character you redraw completely.
- **Editing one:** pick it in the **Editing:** box above the tabs, or click **Edit** in the Characters tab's list. Each added character has its own copy of the game data, where it takes the place of the turtle it was made from (its slot). While it's selected, every tab edits that copy, and the slot's turtle is shown under the character's name:
  - **Sprites:** frames, palette, source sprites, piece tools and new frames.
  - **Animations:** scripts and delays.
  - **Characters:** weapon and moves, stats and names (only the character's slot is listed).
  - **Hit boxes:** attack types, timing and shapes.
  - **Select screen:** the portrait's pixels, colours and silhouette.
  - Only the character's slot is offered in the Sprites, Animations, Hit boxes and Select screen tabs. Its copy also holds the other three turtles, but edits to them there would never reach the ROM.
  - Undo and redo are kept separately for each character. When shared body drawings are copied between a character and the ROM (or the character it shares them with), both undo histories forget those bytes. Undoing an older edit can't put an old drawing back over a newer one.
  - The Tile sheet tab always shows the ROM.
- **Keeping up with the ROM:** when you pick a character, ROM edits made since it was last picked are copied into its copy: maps, enemies, graphics, other turtles and so on. This is a three-way merge against the ROM as it was the last time they were synced (saved with the character). Every byte the ROM changed and the character didn't is copied. Where both changed the same byte, the character's stays. The expanded ROM is the exception: if the ROM and the character have both used new space in it since the last sync, the same addresses hold different data in each, so nothing is copied and the status line says so.
- **Rename / Remove** in the list. A character whose source sprites another character shares can't be removed until that one is.
- **Saving:** File > Save patch saves the ROM edits as a patch, plus the added characters to `<rom file>.characters` next to the ROM (a zip with a manifest and two copies of the game data per character, about 0.8 MB each: the character's, and the ROM as it was when they were last synced. Files saved before this was added get the ROM as it is when opened, so only later ROM changes are copied in). Opening the ROM loads that file again.
- Buttons in the tabs still say "Write palette to ROM" or "Apply to ROM". While an added character is selected, they write to that character's copy, not the ROM.

## Hit boxes tab

- Pick a turtle and one of its 8 attacks (its combo hits and related attacks, in the game's order). The preview plays the attack and draws its hit box: dashed before the hit appears, solid while it is active.
- **This attack** (this turtle only):
  - **Hit box type** says which shared box shape the attack uses.
  - **Wind-up** is the number of video frames before the hit appears, minus one.
  - **Length** is how long the attack lasts.
- **Hit box shape** (shared by every attack listed under "Used by"):
  - **Forward**: distance from the turtle to the centre of the box. It is mirrored when the turtle faces left.
  - **Up**: distance from the turtle's feet to the top of the box.
  - **Half-width**, **Height** and **Depth**. Depth is the reach into and out of the screen.
  - The game adds the enemy's own box to these, so the real reach is a little longer than drawn.
- **Give this attack its own hit box type** copies the shape to a new type that only this attack uses, so you can change one turtle's reach without changing the others.
  - The game has room for 27 types. The first time you use this button, the hit box tables move to free space at `$00:F858` with room for 64, and the two routines that read them are patched. Undo reverses it.
- Only some types work for these attacks. Types 2–4, 6–8, B, F and 1B are sized by the code that spawns them, and types 10–14 have their own special behaviour. The tab refuses those types and lists the ones you can use.
- **Checked in Mesen:**
  - All 8 of Leonardo's attacks were given new types. One got Forward 60 and Half-width 48.
  - The hit object spawned 60 px ahead (it was 32), with the new size.
  - Enemies were hit as often as in the original game.

## Select screen tab

The four portraits on the turtle-select screen, as the game draws them. The turtle you pick is in colour and the others are silhouettes; tick **All in colour** to see every portrait in colour.

- **Paint:** pick a portrait, then use Pencil or Picker. A right-click picks a colour.
  - You can paint anywhere in that portrait's 64-pixel column, including empty space. An empty spot gets a new tile. There are 512 tile slots and the original uses 352.
  - Cells that belong to another portrait are protected.
- **Palette:** double-click a swatch to change the portrait's colour, or use **Silhouette colour** for the colour shown when it isn't selected.
- **Export PNG / Import PNG:** a 64x224 image of the portrait's column. Indexed PNGs keep their colour numbers; other PNGs are matched to the nearest palette colour.
- **Apply to ROM:** recompresses the graphics and writes them back. Save patch does this automatically.
  - Data that still fits goes back where it was. Otherwise it goes to the expanded ROM, which is created if needed, and the game's loader tables are repointed.
  - The space it claims is part of the same undo step. Ctrl+Z after Apply frees it again (a ROM that had to be expanded stays 2 MiB). An Apply that fails keeps nothing. The Stage maps, Title screen, All graphics and Enemy sprites tabs write the same way.
  - Two other graphics packs load the same portrait tiles with their own layouts, probably other select screens, so redrawn tiles show there too.

## Stage maps tab

Edits the stage backgrounds: which screen each part of a stage shows, which blocks make up each screen, which tiles make up each block, the tiles' pixels, and the stage's colours.
- **Pick** a stage, area and layer (the playfield in front, or the back layer). The map is drawn from the ROM with the stage's own tiles and colours; with **Back layer behind**, the back layer shows behind the playfield.
- **Paint:** click a block in the Blocks list, then click or drag on the map. Right-click the map to pick up the block under the cursor.
- **Screens are shared:** a screen can appear at several map positions, and painting it changes all of them (the info line says where). **New screen from this one** gives the selected position its own copy.
- **Map position:** click a position on the map, choose the screen it shows and click **Set**.
- **Blocks:** click a tile in the Selected block view, then pick a tile from Stage tiles (it's applied straight away) or set the tile number, palette (0–7), flips and priority and click **Apply to tile**. A block changes on every screen that uses it; **New block from selected** makes a copy to edit separately (up to 256 blocks per layer).
- **Paint pixels** (the tool next to Layer; it switches to 4x zoom): click or drag on the map to paint the tile under the cursor in the selected colour, and right-click to pick a colour. The selected tile's pixels are also shown 16x beside the block, where you can paint them directly, with the 16 colours of that tile's palette below (colour 0 is transparent). Flipped tiles are painted the right way round. A tile is shared by every block that uses it, and its graphics stream is often loaded by other areas and stages too: the info line lists them, and they all change. A drag is one undo step. Tiles that the area doesn't fully load (for example, where one stream ends partway through a tile) can't be painted.
- **Colours:** the **Colours and animation** tab (next to Stage tiles) shows the stage's 8 BG palettes (the selected tile's palette is outlined in yellow). Click a colour, then set its red, green and blue levels (0–31, the SNES's range) or click **Choose...**. Clicking a colour in the tile's palette also makes it the paint colour. Colours that aren't set during play are crossed out and can't be changed. A palette record is often loaded by other areas too; the panel lists them, and they all change. Changes to the same colour are one undo step.
- **Status bar (palettes 0 and 1):** palette 0 is player 1's status bar and palette 1 is player 2's. A few stage blocks use palette 0 too. Each turtle has its own version, which differs in the turtle's colour (colours 2 and 5). Choose which turtle each player is under **Status bar turtles** to show and edit that version. A colour that's the same in all four versions changes in all four; a turtle's own colour changes only for that turtle. Colours 9–11 are text colours shared by every turtle. Status bar colours are the same in every stage.
- **Colour animation:** colours with a dot in the grid are animated by the game; pick the effect under **Colour animation** (clicking an animated colour selects its effect) and tick **Preview** to play it on the map at the game's speed. Effects:
  - **Rotations** move a run of colours along by one each step (stage 4: palette 6 colours 12–15, and palette 3 colours 1–7 in area 4; stage 5 from partway through: palette 7 colours 3–6). Their colours are the palette's own, so edit them above; the speed (a step every 1, 2, 4 … 128 frames) is editable.
  - **Red flickers** replace the red level of some colours with entries of a 20-entry red level table, going back and forth through a number of steps (stage 1's neon signs: palette 5 colours 2–6 and 10; stage 4: palette 2 colour 14; stage 9's later part: palette 7 colour 3). Edit the speed, the number of steps, each colour's first entry, and the red levels themselves (click an entry in the strip). The table is shared by all three flickers. Green and blue come from the palette.
  - Edits are undoable and written with Apply to ROM like the rest.
- Edits stay in the tab until **Apply to ROM** (File > Save patch does it too). Ctrl+Z undoes map edits one at a time, and after Apply it undoes the ROM write.
- Streams that grow are written to the expanded ROM (it's expanded to 2 MiB if needed), and every pack entry or VRAM list entry that loads them is repointed, so other areas that share a tile stream keep seeing the edited tiles.
- **Checked in Mesen:** a stage 1 copy with the first screen replaced by a new screen (a copy of the box screen) and a recoloured new block painted on it showed both in game. In another copy, the 32 tiles of two rows of blocks were painted with diagonal stripes, and the stripes showed in game wherever those tiles are used. In a third, stage 1's palette record was moved to the end of bank `$09` and all 90 colours inverted: the stage showed as a colour negative, so the game reads the moved record.
- **Not editable yet:** which colours an effect animates, the rotation an enemy or object starts (`$00:EFB0`, palette 7 colours 1–7), colours 8 and 12–15 of palettes 0 and 1 (not set during play), map length (how far a stage scrolls is set elsewhere), and stage index 8's back layer, which is stored differently. Collision and walkable areas aren't decoded.

## Title screen tab

Edits the title screen: the logo and skyline behind it, "TURTLES IN TIME", their colours, and the menu text.
- **The view** shows the background (BG2, two screens side by side, 64×28 tiles) with the menu text and "TURTLES IN TIME" over it. The yellow frame is what the title shows: the logo stays where it is, and the skyline below it scrolls across both screens. **Show logo sprites** hides or shows "TURTLES IN TIME".
- **"TURTLES IN TIME"** is made of sprites: four words (TURTLES, IN, TIME and the ™ sign), 49 pieces in all. In the game each word slides up into place; the view shows them where they stop.
  - **Paint logo:** click or drag on the letters to paint the piece under the cursor in the selected colour, and right-click to pick a colour. The **Logo** tab shows the selected piece large, with its palette below, and you can paint it there too. A sprite tile is shared by every piece that uses it. The sprite tiles' stream is also loaded by the title's other graphics chain (the panel says so).
  - **Move logo pieces:** click a piece, then drag it or nudge it with the arrow keys. The Logo tab sets its position, tile (0–511), palette, size (8x8 or 16x16) and flips (**Apply to piece**). The first piece is drawn on top.
  - Pieces can't be added or removed, because the game's code points at each word's pieces.
  - Its colours are sprite palette 7 on the Colours tab.
- **Paint tiles:** set a tile, palette, priority and flips under **Tiles** (or right-click the view to pick up a cell, or click a tile in the tile list), then click or drag on the view. **Set cell** sets the selected cell.
- **Paint pixels:** click or drag on the view to paint the tile under the cursor in the selected colour, and right-click to pick a colour. The selected tile is also shown large under **Tiles**, with its palette below. Tiles 256–511 come from a stream that stage 1 loads too, so painting them changes stage 1 as well. The panel lists what else loads each tile's stream.
- **Colours:** click a colour in the 16×16 grid (palettes 0–7 are the background, 8–15 the sprites), then set its red, green and blue levels or click **Choose...**. Crossed-out colours aren't set by the title's palettes. Palettes 0 and 1 are the status bar's (Leonardo's versions), so changing them changes the status bar in every stage too. The menu text uses colours 4–7.
- **Text:** pick a string, type new text and press **Set**, or set its column and row and press **Move**. Each string keeps its length, because the code points at each one; shorter text is padded with spaces. The font has A–Z, 0–9, space, `,` `.` `"` `!` `'` `-` and © (type `@`). The menu cursor is drawn at fixed places, so it doesn't follow moved options.
- Edits stay in the tab until **Apply to ROM** (File > Save patch does it too), and Ctrl+Z undoes them. A stream that grows moves to the expanded ROM, and every list entry that loads it is repointed. A palette record that grows moves to the end of bank `$09`. If this tab and the Stage maps tab both edit a shared stream, both sets of edits are kept.
- **How it's stored (traced in Mesen):**
  - The title's VRAM list is at `$02:A55B` (the same 5-byte entries as the stage lists, ended by `$00FF`): tiles at VRAM `$2000` and `$3000`, the two map screens at `$1000` and `$1400`, the font at `$4800`, and the sprites at `$6000`.
  - Palettes 2–7 and the sprite palette come from records `$09:9A3B` and `$09:9A1B` (entries `$01:8ADB` and `$01:8AD8`). Palettes 0 and 1 are status bar records `$09:884D` and `$09:8895`.
  - "TURTLES IN TIME" is a sprite layout set in the enemy sets' format (see [How enemy sprites and stats are stored](#how-enemy-sprites-and-stats-are-stored-traced-in-mesen)), at `$0F:F1EA` (170 bytes compressed, 4 frames of 26, 4, 18 and 1 pieces). The title's graphics chain at `$02:A553` loads it with sprite command `$FF` (no tile shift) and the entry at `$02:A554`, to WRAM `$7E:89DC`; another chain at `$02:A51C` (entry `$02:A51D`) loads the same set and the same VRAM list. Both entries are repointed when the set moves.
  - Each word is its own object. The spawner at `$04:B146` reads the table at `$01:DA78` (6-byte entries: built frame pointer `$89DC`, `$8A93` or `$8AB0`, start x, x speed per frame), starts the word at y 242 with y speed −8 and moves it for 16 frames, so every word stops at (128, 114). The ™ sign (frame `$8B2F`) is put straight at (128, 114) by `$04:B0BC`. Since the code points at the built frames, a frame's piece count can't change.
  - Sprite tiles: OBSEL is `$03` (8x8 and 16x16 pieces, tiles at VRAM `$6000`, second name table at `$7000`). The title's VRAM list loads `$6000`–`$67FF` from the stream at `$1C:EEB8`; the logo uses tiles `$00`–`$7F`. Its pieces use palette 7 with priority 2.
  - The menu strings start at `$01:85BD`. Each is a BG3 map address, then character codes (`$00` space, `$01`–`$0A` digits, `$0B` ©, `$10`–`$29` A–Z), ended by `$FE` (another string follows) or `$FF`.
- **Checked in Mesen:** a copy with map cells changed, a pixel stripe on a logo tile, a literal colour, a colour split out of a run of zeros (its record moved), two strings retyped and one moved. The game's VRAM, CGRAM and BG3 text matched the editor's byte for byte, and the screenshot showed the new text and colours.
- **"TURTLES IN TIME", checked in Mesen:** on the original ROM, all 49 OAM entries matched the editor's pieces, and the editor's drawing matched a screenshot pixel for pixel (6,629 logo pixels). Two copies were then tested. In one, a stripe was painted across a piece of TURTLES, a piece of IN and the ™ sign were moved, and a piece of TIME was flipped. In the other, every piece was moved by up to 2 pixels. In both, the set grew and moved to the expanded ROM, and both chain entries were repointed. The game's OAM matched the editor's 49 pieces, the sprite tiles in VRAM matched, the screenshots matched the editor's drawing pixel for pixel, and the words still slid in. Painting and dragging in the panel were only tried through the model's methods, not with the mouse.

## All graphics tab

Every compressed graphics stream the game loads into VRAM, 189 in all: the stages, title, select screen, intro, demo, and screens no other tab covers yet (story scenes, ending, menus). Each one can be viewed as tiles and painted.
- **The list** shows each stream's address, where the first list entry loads it in VRAM, its size, and what loads it: stage areas, Title screen, Select screen, Intro / Demo (attract mode), Copyright notice, or the address of a list that hasn't been identified yet. The filter above it narrows the list to stages, the title and select screens, or the other screens. The panel under the list shows every list entry that loads the selected stream; a stream used by several screens changes on all of them.
- **Format:** 2, 4 or 8 bits per pixel. The editor picks 2 for streams loaded at VRAM words `$4000`–`$5FFF` (where the title and select screen keep BG3's text tiles) and 4 otherwise, but it can't tell from the ROM alone. Some streams are tile maps rather than tiles; those look like noise in every format, and their screens are edited in the Title screen, Select screen and Stage maps tabs.
- **Colours:** **Where it's loaded** uses the colours of the first stage area that loads the stream (with the area's sprite palettes), or the title's or select screen's colours. **Palette** picks the row: sprites start at 8, stage and select screen backgrounds at 2. You can also pick any stage area, the title, the select screen, greys, or any of the game's 265 palette entries (each shown over black). For the intro and other screens the editor doesn't know which colours are used: the intro city's colours in Mesen (frames 1000 and 1450) didn't match the palette entries loaded before it, so they're set some other way. Pick greys or try palette entries.
- **Paint:** Pencil, Fill (fills an area of one colour inside one tile) or Picker; right-click picks a colour. Click a swatch to paint with that colour (colour 0 is transparent in the game). For 8 bpp, the strip shows the row of 16 around the selected colour.
- **Export PNG / Import PNG:** the whole sheet at the chosen number of columns. Indexed PNGs keep their colour numbers; other PNGs are matched to the nearest colour of the selected palette, and transparent pixels become colour 0.
- Edits stay in the tab until **Apply to ROM** (File > Save patch does it too). Ctrl+Z undoes strokes one at a time, and after Apply it undoes the ROM write. Each changed stream is recompressed over the stream as it is now in the ROM, so edits other tabs made to other parts of it are kept. A stream that no longer fits moves to the expanded ROM (created if needed) and every list entry that loads it is repointed. The Title screen and Stage maps tabs now find a stream through its list entry when they write, so their edits land even if this tab moved the stream.
- **Not here:** the turtles' tiles (uncompressed and sent from the ROM each frame; Sprites tab), sprite layouts (Enemy sprites and Title screen tabs) and stage maps (Stage maps tab). Uncompressed graphics anywhere in the ROM can be edited in the Tile sheet tab.
- **How graphics are loaded (traced in Mesen):**
  - All compressed data goes through one decompressor. It reads the stream pointer from direct page `$00`–`$02` (with the bank's top bit at `$1F`) at `$00:9FB8`. A trace from power-on through the intro, the title and three demo stages (12,000 frames) logged every call. Every stream loaded into VRAM came from a **VRAM list** in bank `$02`: 5-byte entries, each a VRAM word address and a 24-bit stream pointer, ended by an odd word (`$00FF`, `$FFFF`, `$BFFF` or `$01FF`). These are the same lists the stage and title tabs use. Other calls read 6-byte pack entries (stage blocks and screens, to WRAM), sprite chain entries (layout sets in bank `$0F`) and 3-byte tables of interleaved map streams (banks `$1D` and `$1F`).
  - The editor finds the lists by scanning bank `$02` for runs of entries whose pointers lead to complete streams: the commands must end exactly at the stream's stated size, the data must be whole words, and it has to fit in VRAM. A run is kept if it has two or more entries or ends with a word whose low byte is `$FF`. Two runs that share bytes are dropped; they're misreadings of the map pointer tables. This finds 154 lists and 189 streams, including all 34 VRAM streams of the trace and every entry of the stage, title and select screen lists. Streams are in banks `$06`–`$1F` of the original ROM.
  - Scenes seen in the trace: copyright notice list `$02:A223`; intro lists `$02:A23D`, `$02:A254`, `$02:A502`, `$02:A545` and `$02:A54D`; title lists `$02:A524` and `$02:A55B`; title font `$02:A5CF`; demo lists `$02:A598`, `$02:A679`, `$02:A78E`, `$02:B012`, `$02:B01A`, `$02:B267` and `$02:B26F`.
  - Palette entries: the loader `$00:A444` takes an entry address in bank `$01` (record pointer in bank `$09`, slot byte into the table at `$01:8A16`). The slot table runs `$01:8A16`–`$01:8A4D`, and the entry tables are `$01:8A4E`–`$01:8D5C` (261 entries; the trace saw reads up to `$01:8D0C`) and `$01:93E3`–`$01:93EE` (4 entries, pointed at by the list after the first table). The chooser lists the entries that decode to a palette.
- **Checked in Mesen:** a copy with stripes painted on 64 tiles of stage 1's background tiles (`$0D:8000`), a line on 32 sprite tiles shared by most stages (`$15:8000`, loaded at VRAM `$7000` by 29 list entries), and noise on 96 intro tiles (`$1B:953D`; it grew, moved to `$20:8010` and its entry was repointed). The game's VRAM matched the editor's data byte for byte: the intro tiles at frame 1000, and the stage 1 and sprite tiles in the demo at frame 2600. The screenshots showed the noise in the intro city and the stripes in the demo stage. With no edits, Apply writes nothing.
- **Checked in the editor, not in the game:** painting and dragging with mouse events on the panel, undo/redo, Apply and undoing the ROM write; PNG export and import round trips in 2, 4 and 8 bpp, kept exactly and with one pixel changed (in memory, not through a file); and a pending Title screen edit applied after this tab moved the same stream (both sets of edits kept).

## Enemy sprites tab

Edits the sprites of the enemies and other stage objects (everything the turtles fight or pick up): their frames' pieces, the pixels of their tiles, and their colours.
- **Sprite set:** the game keeps these sprites in 55 sets, each a group of frames loaded by some stage areas. The list shows each set's address, the first stage and area that loads it, and a name where it's been identified: the stage 1 Foot Soldier, every boss, and Splinter (see [How bosses are stored](#how-bosses-are-stored-traced-in-mesen)). **Only named characters** hides the rest. The frames are listed with thumbnails on the left.
- **Graphics and colours of:** the stage area whose sprite tiles and colours draw the frames. It's one of the areas that load the set. Each area loads its own sprite tiles, so a set can look wrong with an area that doesn't use it.
- **Move pieces:** click a piece to select it, then drag it or nudge it with the arrow keys. The **Pieces** tab lists the frame's pieces and sets the selected one's position, tile, palette, name table, size (8x8 or 16x16) and flips. The first piece is drawn on top.
- **Paint pixels:** click or drag to paint the tile under the cursor; right-click picks a colour. Sprite tiles are shared by every frame and set that uses them, and their stream is usually loaded by many stages; the Pieces tab says where. Tiles at VRAM `$6000`–`$6FFF` (the turtles and shared tiles such as shadows) are loaded at run time and can't be painted here.
- **Colours:** the 8 sprite palettes. Click a colour, then set its red, green and blue levels or click **Choose...**. Some sprite palettes aren't in a stage area's palette list; the game loads them at stage start or when an object spawns. For those, **Where each palette's colours come from** picks the palette record to show and edit, from every entry in the game's palette table that loads that palette. Palettes 3 and 4 default to entries `$01:8CDC` and `$01:8CDF` (loaded at the start of stage 1, the Foot Soldiers' colours), and palette 7 to `$01:8C88`.
- **Character:** for a named set, the name and stats of the object types drawn with it: **Health**, **Contact damage**, **Hit strength** and **Hit effect** (the same values as the Enemy stats tab, which also has the body box and movement). Two sets hold two bosses each (Tokka and Rahzar, Bebop and Rocksteady), so they show two types. The Technodrome set also shows type `$166`, the Foot Soldiers thrown at the screen in that fight. Stats go straight into the ROM, like the Enemy stats tab. Ctrl+Z takes them back, once no sprite edit is waiting to be applied in the tab.
- **Limits:** pieces can't be added or removed. The game builds each set's frames into WRAM one after another, and objects point straight at those WRAM addresses, so a frame can't change size.
- Edits stay in the tab until **Apply to ROM** (File > Save patch does it too), and Ctrl+Z undoes them. A set that no longer fits after recompressing moves to the expanded ROM, and every chain entry that loads it is repointed.

## Enemy stats tab

The stats every object type starts with: enemies, bosses, their attacks and projectiles, and other stage objects. There are 223 types (`$002`–`$1BE`, even numbers); **Only types with health** hides those without (170 have health). **Only named types (bosses)** shows just the identified types.
- **Health:** each hit lowers it by the hit's damage.
- **Contact damage:** what the object deals to whatever it touches. Enemies punch and kick with separate attack objects, which are types of their own, so an enemy's damage is in its attacks' rows.
- **Hit strength** and **Hit effect:** when several hits land at once, the strongest one's damage and effect count; the effect is how the target reacts.
- **Half-width, Half-depth, Height:** the body box used for touching and being hit.
- **Movement:** a movement setting, read from the code but not yet tested.
- Edits go straight into the ROM, and Ctrl+Z undoes them.
- Identified: type `$160` (the purple Foot Soldier of stage 1) and the bosses (see [How bosses are stored](#how-bosses-are-stored-traced-in-mesen)). Types `$160`–`$178` share its body box and look like its variants (with health 16, 24, 2, 20 and so on), but that hasn't been checked in the game.

## Tile sheet (raw ROM) tab

A general 4bpp/2bpp tile viewer and editor for any offset in the ROM, as in the first version.

## How the game stores turtle sprites (found by tracing the game in the Mesen emulator)

For a frame number `n`, each table holds 3-byte entries at `n*3`:

| Table | Holds |
|---|---|
| `$01:C65A` | Long pointer to tile chunk 1: a size word followed by raw 4bpp tiles. These are DMA'd every frame to the start of the turtle's sprite VRAM slot. |
| `$01:CBAC` | Long pointer to tile chunk 2, or a size word of `$FFFF` for none. It goes 32 tiles further into the slot. |
| `$01:D0FE` | Pointer into bank `$08` to the piece layout: a count byte, then 4 bytes per piece: y offset, x offset (both signed), tile, attributes. Attribute bit 4 = 16x16 piece, bits 7/6 = flip, bits 3–1 = palette. Tiles `$60` and up are shared tiles. The first piece is drawn on top. |

Turtle palettes are stored at file `$0492FD + 32*turtle`, in the order Leo, Mike, Don, Raph, holding CGRAM colours 2–14. Frame ranges are Leo 0–137, Mike 138–247, Don 248–347 and Raph 348–453.

The routines involved are the frame upload at `$04:9373`, the DMA queue at `$00:8D8D` and `$00:8CCB`, and the OAM builder at `$00:9205`.

Checks: every frame's pieces fit within the tiles it uploads. An assembled frame matched a Mesen screenshot pixel for pixel. An edit saved by the editor appeared in-game.

## How the turtles differ

- **Body graphics are shared.** 57 of the 122 tile blocks in chunk 1 are used by all four turtles.
- **Chunk 2 is always the turtle's own.** It holds the weapon and other per-turtle tiles.
- **Each turtle also has its own** piece layouts, palette and stats table entry.
- **Example:** the idle frame of every turtle uses the same chunk 1 body but a different chunk 2 and layout.

## Attack reach

- **Combo hits.** The combo code at `$00:BEB0` looks up three per-move tables in bank `$01`. Each is indexed by `$5E` = move × 8 + character (the character number is already 2, 4, 6 or 8), for 8 hits.
  - `$976B` gives the attack type. `$00:C6C5` places the hit box from tables `$9885` and `$98F1`, and `$00:C706` sizes it from `$995D` and `$9995`.
  - `$9A65` gives the hit sound.
  - `$97EF` gives a flip flag.
  - Donatello is the only turtle whose attack types differ much from the others, which gives the bo its longer reach.
- **Other per-turtle move tables** (indexed by the character):
  - `$95EF`: special attack state (read at `$00:B189`).
  - `$95F9`: another attack state (`$00:B06A`).
  - `$955F` and `$957D`: move timers.
  - `$964D`: throw range (`$00:B0AF`).
  - `$987B` and `$9A5B`: facing flips for poses drawn the other way round.
- **More per-move tables** (read at `$00:BE8D`):
  - `$96E7`: frames before the hit appears.
  - `$9729`: how long the attack lasts.
  - `$9831` and `$97AD`: the animation script and its delay.
- **Not per-turtle.** Some attacks use fixed attack types in the code, so they reach the same for every turtle: the dash attack uses type 3 (`$00:B507`, move base `$68`), the Snake Killer type 4 (`$00:B5DC`, base `$70`), an unidentified move type 2 (`$00:BFE2`, base `$50`), the special attack type 7 (`$00:C22C` stores it in `$14,X`) and the unidentified move `$40` type 6 (`$00:BCB9`). The Hit boxes tab lists these as each type's users. The moves were matched by tracing their damage (see [How the power ratings are stored](#how-the-power-ratings-are-stored-traced-in-mesen)). Their boxes can still be edited, but the change applies to every turtle.
- The weapon swap copies all of the tables above.
- **Attack type handlers.** Each type also has a handler, chosen through a table read at `$00:C529`.
  - The general handler `$00:C56B` sizes the box itself. Types 1, 5, 9, A, C–E and 15–1A use it.
  - Types 2–4, 6–8, B, F and 1B check for hits only. Their size must be set by the code that spawns them.
  - Types 10–14 have their own handlers.
  - The combo code doesn't size the box, so the combos can only use general types.
- **Moved tables.** When moved, the tables sit at `$00:F860`. The routines at `$00:C6E3` and `$00:C707` are patched to call helpers at `$00:FBE8` and `$00:FC06`, which read the tables with long addressing. The handler table's 24-bit address at `$00:C52A` is repointed.

## Frame tables and longer scripts (checked in Mesen)

- **Frame tables.** The only code that reads the three frame tables is `$04:9373`–`$04:93AB`, through five 24-bit `LDA table,X` instructions.
  - Moving the tables means copying them to the expanded ROM and changing those operands.
  - The editor stores the frame count at file `$10000E` and each added frame's character after the moved layout table.
- **Longer scripts.** Scripts are read with a 16-bit pointer, so they stay in bank `$01`. A moved script is preceded by a word giving the address of the original it replaces. The original is left in place.
- **Test:** a duplicated, restriped frame 454 was added to Leo's standing animation `$C2A6`. The game played the moved script and drew the new frame.

## Compressed graphics

Most of the game's background and enemy graphics use one compression format, decompressed by `$00:9F5E` through a 1 KiB ring buffer.
- A stream starts with a 16-bit total size, then commands:

| Command | Output |
|---|---|
| `00`–`7F` + byte | Copy (b>>2)+2 bytes from ring position ((b<<8 \| next) − `$3DF`) & `$3FF` |
| `80`–`9F` | (b&`1F`) literal bytes; `80` means 256 (the game counts them in 8 bits with `DEC $0E` at `$00:A063`, so 0 wraps). The editor never writes `80`. |
| `A0`–`BF` | (b&`1F`)+2 pairs of a zero byte and a literal |
| `C0`–`DF` + byte | That byte, (b&`1F`)+2 times |
| `E0`–`FE` | (b&`1F`)+2 zeros |
| `FF` + n | n+2 zeros |

- **Graphics packs** in bank `$02` list entries of a VRAM word address and a 24-bit stream pointer, ended by an odd word.
- **The select screen** is the pack at file `$012610`.
- **Portrait palettes:** colour at file `$0489A1` + 32×turtle, silhouette at `$048A1F` + 32×turtle.
- **Codec:** `KonamiLz` reproduces the game's output byte for byte. Its compressor finds the fewest bytes for the commands above, including copies from the ring before the stream's start, which the game zeroes (`$00:9F8D`) and two original streams use (`$06:FFEB`, `$0B:FBE5`). All 189 streams the All graphics tab finds recompress to at most their original size, 3.5% smaller in total (366,586 → 353,664 bytes), so an edit that doesn't add detail fits in place.
  - **Checked in Mesen:** a copy with all 189 streams recompressed in place by the editor had the same VRAM as the original at the title screen and twice in stage 1, and the same CGRAM in stage 1. The title's palette fade went through the same colours, each 2 frames earlier: the smaller streams decompress a little faster.
- **In-game test:** a repainted portrait with 30 added tiles, a changed colour and a white silhouette all showed correctly in Mesen.

## Per-character animation tables

The code chooses a turtle's animation scripts and single poses from tables in bank `$01`, indexed by character or by move*8 + character.
- `Movesets` finds them by content: four words that are, in order, a script or frame of Leonardo, Michelangelo, Donatello and Raphael.
- 55 groups are found: 28 scripts and 27 poses. 12 of the script groups have a parallel per-character speed table.
- A few generic animations (shell spin, thrown, knocked down) are started directly from code and use frames numbered in Leonardo's range for everyone.

## More of the game's format

- Per-character stat tables: 16-bit words in bank `$01`, indexed by `$14,X` (Leo 2, Mike 4, Don 6, Raph 8).
  - Max health: `$9639`
  - Pizza cap: `$9E35`
  - HUD divisor: `$A04F`
  - Special attack cost: `$9643`
  - Knocked-flying damage: `$9AE1`
- Per-character animation tables: `LDA delays,Y / PHA / LDA scripts,Y / TAY / PLA / JSL $04934B`. Combo attacks use `$97AD`/`$9831`, indexed by move*8 + character.

- Animation scripts: words in bank `$01` (`$C29E`–`$C659`), each frame number × 3. Bit 15 marks the last entry, after which the script loops. Code starts a script with `LDA #delay / LDY #script / JSL $04934B`, and each frame lasts delay+1 video frames.
- Text: A–Z = `$10`–`$29`, space = `$00`, end = `$FF`. HUD name pointers are at `$01:E5A3`; full names are at `$01:FBF4`.
- The 2 MB layout: LoROM banks `$20`–`$3F`, header ROM-size byte `$0B`. The editor keeps an allocation header at file `$100000`: magic `TMNT4EDT`, then the next free byte of the expanded space (24-bit file offset, `$100008`), the next free byte of the bank `$08` pool (`$10000B`, pool `$047E60`–`$047FFF`) and the frame count once the frame tables have moved (16-bit, `$10000E`). Data starts at `$100010`. Apply records `$100008`–`$10000D` in its undo step, so undo frees what it claimed. Two copies (the ROM and an added character) whose pointers have both moved since they were synced can't be merged.

## How stage maps are stored (traced in Mesen)

- **Map:** each area has two length-prefixed lists of screen numbers, left to right (playfield, then back layer). They're in bank `$02`, from the table at `$02:BA6F` (stage, then area), and copied to `$7F:8E00` and `$7F:CE00` by `$04:DDB5`. The game reads the area's word without checking the list's length: stage index 5 (Skull and Crossbones) lists 5 maps for 6 areas, so its area 6 uses the next word, stage index 6's first map (`$02:FC57`). The editor reads it the same way, so editing either changes both.
- **Screens:** 256×256 pixels, 8×8 blocks: 64 block numbers, row by row. Screen 0 is never loaded (all block 0); screen 1 starts at `$7F:B040` (playfield) or `$7F:F040` (back layer).
- **Blocks:** 32×32 pixels, 4×4 SNES tilemap words, at `$7F:9000` (playfield) or `$7F:D000` (back layer). The low and high bytes are compressed as two streams; a source bank with bit 7 set makes the decompressor write every other byte. A block whose first word is `$FFxx` is block xx mirrored left to right (`$00:989C`).
- **Packs:** `$02:B9D9` (stage, then area) points at a word and then 6-byte entries (WRAM address, bank, 24-bit stream pointer), ended by `$FFFF`. They're decompressed into WRAM bank `$7F` by `$00:9C5E` in the usual compression format.
- **Layer descriptors:** `$01:E81C` (playfield) and `$01:E828` (back layer) give each layer's BG register, block, screen and map addresses. While scrolling, `$04:E8BB` finds the block under the camera and `$04:E8FC` queues 4×8-tile strips for VRAM through the DMA queue at `$7E:3600`.
- **Tiles and colours:** each area's graphics chain (`$01:A063`) ends with a VRAM list (BG tiles at VRAM word `$2000`): 5-byte entries (VRAM word address, 24-bit pointer to a compressed stream), ended by `$FFFF`. Later entries overwrite earlier ones, and many areas load the same streams. Its palette list (`$01:A0F5`) holds entries loaded by `$00:A444`: a source pointer in bank `$09`, a slot looked up at `$01:8A16`, a count, then colours, where a word with bit 15 set is a run of zeros. A colour stored as a single zero (`$8001`) is rewritten as a plain colour of the same size. A colour inside a longer run of zeros makes the record longer, so it moves to the free space at the end of bank `$09` (the loader only reads that bank), and every palette entry that points at it is repointed: those in both entry tables (see [All graphics tab](#all-graphics-tab)) and in the stages' palette lists. When one Apply moves several records, each gets its own space. In the original ROM every run of zeros in the BG palettes is a single zero, so stage colour edits stay in place.
- **Status bar palettes:** the status bar code loads BG palettes 0 and 1 with the same loader, from an entry table at `$01:8B98`: player 1's palette (`$01:8B98`, one entry per turtle in the order Leonardo, Michelangelo, Donatello, Raphael, records `$09:884D`–`$09:8883`), player 2's (`$01:8BA4`, records `$09:8895`–`$09:88C5`), and the text colours (`$01:8BB0` and `$01:8BB3`, records `$09:88D5` and `$09:88DD`). Traced in Mesen. With edits to the shared colour 1, Leonardo's colour 2 and text colour 9, the game's CGRAM during stage 1 matched the editor's colours exactly.
- **Colour animation** (traced in Mesen): each area's record (`$02:BB03`, stage then area, word 4) picks effect 1–4, run every frame by `$00:F025`: effect n jumps to word n − 1 of the table at `$00:F038` (`08 F1 4F F0 40 F0 6B F0`); stage code in bank `$04` runs the others (per-stage update routines at `$04:E1F5`, start routines at `$04:E6D8`): stage 4's flicker (`$04:E232` → `$00:F08A`), stage 9's (`$04:E248` → `$00:F0CA`), and stage 5's rotation, started once the scroll passes `$05B8` (`$04:E209` sets effect 4).
  - **Rotation** (`$00:F001`): from a start address, each colour takes the next one's value until the address masked by a constant equals an end value; the first colour goes to the end. It runs when the frame counter (`$3A`) masked by the speed constant is zero. Effect 2: `$00:F04F` (start `$32D8`, speed at `$00:F062`; it skips frames while `$8A` is 2 and `$17D8` is 0); effect 3: `$00:F040` (`$3262`, `$00:F046`); effect 4: `$00:F06B` (`$32E6`, `$00:F074`).
  - **Red flicker**: a step timer (`$18AC`) counts down from a constant (stage 1 `$00:F102`, stage 4 `$00:F084`, stage 9 `$00:F0C4`); then a step counter (`$18AE`) moves one step back or forth between 0 and the step count minus 1 (stage 1 `$00:F148`, stage 4 `$00:F0B7`, stage 9 `$00:F0F7`; `$00:F151`), and each colour's red bits are replaced by the red level table entry (`$01:A4DF`) at its first entry plus the step. Stage 1's colours and first entries are tables at `$01:A4C7` and `$01:A4D3`; stage 4's and stage 9's are constants in the code (`$00:F0A1`, `$00:F0E1`).
  - Checked: with stage 1's step set to 10 frames and new red levels, the game's colours in Mesen matched the editor's prediction on every frame (the steps came every 10–11 frames; the extra frame is a lag frame). The rotations and the stage 4 and 9 flickers were only checked against the code, because forcing the game to start in another stage in Mesen didn't work.
- For stage 1, the screens and blocks the editor decodes match the game's WRAM byte for byte. Stages 1–7 and index 8's playfield draw correctly from the ROM alone. Index 7 draws blank (its tiles or colours load some other way), but its map data still loads and can be edited.

## How enemy sprites and stats are stored (traced in Mesen)

- **Drawing:** the sprite drawer handles the turtles and other objects differently. Objects from `$04E0` on (`$00:92FB`) take their frame pointer (object `+$00`) from WRAM bank `$7E`, with ready-made flipped copies at `+$2000`, `+$4000` and `+$6000`. A built frame is a piece count, then 7 bytes per piece: x word, y word, tile, attributes, size.
- **Loading:** each stage area's graphics chain (the table at `$01:A063`, in bank `$02`) starts with layout commands, run by `$00:998F`.
  - A command byte of `$C0` or more is followed by 5-byte entries: a 24-bit pointer to a compressed set, then the WRAM address to build it at. Bit 15 of the address set means another entry follows.
  - Each set is decompressed to `$7E:4790`, and `$00:93C2` builds its frames one after another from that address.
  - After the layout commands, command 0 is the area's VRAM list (the one the Stage maps tab reads).
  - Commands 1 and 2 (`$00:9BBA`, `$00:9E49`) load other kinds of packs and weren't traced further. Stage index 8's chains start with those, so its sets aren't listed.
  - Later areas often load only one or two sets and keep the rest from earlier areas.
- **Set format** (before building):
  - A frame count byte, a piece count word, then a piece count per frame.
  - Then all pieces' x offsets, y offsets, tiles and attributes, as four arrays. The offsets are signed bytes.
  - Attributes: bit 4 is 16x16, bits 1–3 the palette, bit 0 the second name table, bits 6–7 the flips.
  - With a command byte whose low digit is `C`, tiles below `$60` move up by `$30` and palette bit 0 is set, so one set serves two colourings.
- **Sprite tiles:** OBSEL puts sprite tiles at VRAM `$6000`, with the second name table at `$7000`. Enemy tiles come from the area's VRAM list: the common set at `$7000` (`$15:8000`), plus per-area sets at `$6C00`, `$7C00` and `$7E00`. `$6000`–`$6BFF` holds the turtles' frames, uploaded every frame.
- **Sprite colours:** some come from the area's palette list. Others come from palette entries (table `$01:8A4E`) loaded at stage start (stage 1: `$01:8CDC` and `$01:8CDF` for palettes 3 and 4) or when objects spawn (`$01:8C88`, palette 7).
- **Object stats:** `$02:8000` copies the 8-byte record at `$02:C08B` + type × 4 into the new object:

  | Byte | Object field | Meaning |
  |---|---|---|
  | 0 | `$44` | hit strength |
  | 1 | `$4A` | health |
  | 2 | `$49` | contact damage |
  | 3 | `$18` | body half-width |
  | 4 | `$1B` | body half-depth |
  | 5 | `$1A` | body height |
  | 6 | `$5C` | movement (bit 7 cleared) |
  | 7 | `$48` | hit effect |

  - Hits lower `$4A` by `$56` (`$04:85A0`).
  - Contact (`$03:839D`) gives the target this object's damage (`$49` → target `$56`) and effect (`$48` → `$4C`) when its strength beats the strongest hit so far. The body boxes are compared at `$03:8207`.
- **Checked in Mesen:** a stage 1 copy with these edits:
  - In every Foot Soldier frame, the first piece moved up 10 pixels, and in frame 5 a second piece was retiled.
  - A sprite tile was painted with a stripe.
  - Sprite palette 3 colour 5 was set to green.
  - Type `$160`'s health was set to 40.

  The game's built frames in WRAM matched the editor's byte for byte (1,743 bytes), the stripe and the colour were in VRAM and CGRAM, the Foot Soldiers showed the green, and each spawned with health 40.
  - The Foot Soldier's frames drawn by the editor match the game's.
  - The movement setting, hit strength and hit effect were only read from the code.

## How bosses are stored (traced in Mesen)

Bosses are ordinary objects: their stats are records in the type table at `$02:C08B` and their frames are layout sets like any enemy's, so the Enemy sprites and Enemy stats tabs edit them as they edit the Foot Soldiers.
- **Getting to a fight:** WRAM `$0082` is the stage index (0-based) and `$008A` the area index. Writing both during the stage's title card (frame 2100 after pressing Start on the title screen, the menu, and A for one player) starts that area, and a boss area starts its fight straight away.
- **The boss object:** always at `$08D0`, with a second boss at `$09B0` when there are two. The type is at `+$14`, health at `+$4A`, and the frame pointer (WRAM bank `$7E`) at `+$00`. The frame pointer gives the set and frame.

| Stage index / area | Boss | Type | Health | Contact damage | Sprite set | Chain entry |
|---|---|---|---|---|---|---|
| 0 / 1 | Baxter Stockman | `$144` | 96 | | `$0F:C40A` (42 frames) | file `$12694` (`$02:A694`) |
| 1 / 1 | Metalhead | `$146` | 128 | | `$0F:CA26` | file `$127D5` |
| 2 / 2 | Rat King | `$14A` | 96 | | `$0F:DD22` | file `$12913` |
| 3 / 1 | Tokka | `$148` | 96 | 8 | `$0F:CEC3` | file `$12949` |
| 3 / 1 | Rahzar | `$1A0` | 96 | | `$0F:CEC3` | |
| 3 / 3 | Shredder in the Technodrome | `$0FE` | 90 | | `$0F:F070` | file `$12A63` |
| 4 / 1 | Slash | `$150` | 160 | 16 | `$0F:E875` | file `$12D28` |
| 5 / 1 | Bebop | `$1AC` | 128 | 24 | `$0F:DF5C` (frame 3) | file `$12BCD` |
| 5 / 1 | Rocksteady | `$1A8` | 128 | 24 | `$0F:DF5C` (frame 11) | |
| 6 / 1 | Leatherhead | `$1A2` | 172 | 16 | `$0F:D76B` | file `$1296B` |
| 9 / 0 | Super Shredder | `$1AE` | 248 | | `$0F:ECF5` | file `$12EF8` |

- **The Technodrome fight:** the HUD names "SHRED", but object `$08D0` is drawn as the crosshair (frame 8 of `$0F:F070`). The turtles throw Foot Soldiers (type `$166`, health 20) at the screen, and types `$0FC` and `$0EA` (health 48) also appear. Which of these is Shredder himself hasn't been worked out. The editor lists `$0FE` and `$166` under that set.
- **Splinter** (`$0F:81E0`, loaded by stage index 10) was identified from his drawings only; his type isn't known.
- **How the editor finds a set:** by its pointer in the original ROM, or by the stage chain entry that loads it (the last column). Applying a sprite edit can move a set to the expanded ROM, which changes its pointer. Its chain entry stays where it is and is repointed, so the name and stats still follow the set.
- **Not identified:** sets `$0F:E570` (a big caped figure, stage index 7, area 3), `$0F:C17A` (stage index 3, area 1) and `$0F:BD65` (stage index 5, area 7). Stage index 8's sets aren't listed at all (see above).
- **Checked in Mesen** (a copy of the original ROM, edited through the Enemy sprites tab by a test harness):
  - With **Only named characters** on, the list showed the 11 named sets.
  - On Baxter's Character tab, Health was set to 7, and the first piece of every frame was moved 24 pixels left.
  - After **Apply to ROM**, the set had moved to `$20:863D` and was still listed as Baxter.
  - In the game (stage index 0, area 1), object `$08D0` was type `$144` with health 7 or less (3 by frame 3000: the original ROM's Baxter likewise drops from 96 to 81 by then). The HUD bar was one block instead of three, and Baxter was drawn with the moved piece out of place.
  - The other bosses' stats editing was only checked against the code: it writes the same type records that Baxter's and the Foot Soldier's checks covered.

## How the power ratings are stored (traced in Mesen)

The manual's ratings (normal attack, rush attack, special technique, defense, speed; pages 10–13) aren't stored anywhere. They describe these numbers:

| Turtle | Normal | Rush | Special | Defense | Speed |
|---|---|---|---|---|---|
| Leonardo | 5 | 5 | 5 | 5 | 5 |
| Michelangelo | 6 | 4 | 6 | 6 | 4 |
| Donatello | 5 | 5 | 7 | 4 | 3 |
| Raphael | 4 | 8 | 8 | 3 | 7 |

- **Damage** is a per-move table at `$01:9AF3`, indexed like the other per-move tables by `$5E` = move base + character (2, 4, 6, 8). Each entry is a word: the low byte is the hit effect, the high byte the damage.
  - `$00:C71A` reads it when a hit object is set up, and `$00:C727` stores the word into the hit object's `+$48` (effect) and `+$49` (damage). When `$8C` is 2, bit 7 of the effect is set.
  - The hit then lowers the enemy's health by the damage (`$04:85A0`, see [How enemy sprites and stats are stored](#how-enemy-sprites-and-stats-are-stored-traced-in-mesen)).
  - Moves identified by doing them in Mesen and logging `$5E` at `$00:C71A`:

    | Base | Move | Leo | Mike | Don | Raph | How it's known |
    |---|---|---|---|---|---|---|
    | `$08` | Combo hit 1 | 4 | 5 | 3 | 5 | traced |
    | `$18` | Combo hit 2 | 5 | 8 | 4 | 4 | traced (Leonardo); code: `$01:9873` |
    | `$20` | Combo hit 3 and on | 6 | 8 | 6 | 5 | code: `$01:9873` |
    | `$10` | Raphael's other hit 3 | 4 | 6 | 4 | 3 | code: Raphael picks `$20` or `$10` at random (`$01:9AA7`, `$00:BE90`) |
    | `$48` | Jump attack (B, then Y) | 3 | 3 | 3 | 4 | traced |
    | `$30` | Special attack (Y and B) | 8 | 12 | 14 | 16 | traced; set up at `$00:C221`, after the health cost (`$00:C29E`) |
    | `$68` | Dash attack (Y while dashing) | 8 | 8 | 7 | 10 | traced; set up at `$00:B501` |
    | `$70` | Snake Killer (dash, B then Y) | 10 | 8 | 10 | 14 | traced (Raphael); set up at `$00:B5D7` |
    | `$78` | Foot Flinger (dash, B and Y together) | 12 | 10 | 12 | 16 | traced (Raphael) |

  - Not identified yet: `$00`, `$28` (chosen at `$00:C744` instead of the next combo hit when `$5E` is already set), `$38`, `$40` (32 for everyone, set up at `$00:BCAE`), `$50` (`$00:BFDA`), `$58`, `$60` and `$80`.
  - The combo (`$00:BE83`) takes its move base from `$01:9873` by hit number (`$40` AND 3): `$08`, `$18`, `$20`, `$20`.
  - The weapon swap doesn't copy this table, so damage stays each turtle's own.
- **Walking speed** is set by `$00:ACBD`, called when walking starts or changes direction (`$00:B029`, `$00:B1F7`, `$00:D802`, and `JML $00:ACBD` at `$00:B36C`). `$00:BD09`, in move `$40`'s state, calls `JSL $00:ACCB`: the routine's `LDY #$0008` part way through, which picks the fifth block.
  - It reads the per-character word `$01:94C1` (Leo `$20`, Mike `$20`, Don `$00`, Raph `$40`) and adds direction (`+$5C`, 0–7) × 4. That indexes `$01:9663`, where each 32-byte block holds an x and a depth velocity (8.8 fixed point) for each of 8 directions: right, down-right, down, down-left, left, up-left, up, up-right. Diagonals are the speed × 181/256.
  - The three blocks are 1.25 (`$0140`), 1.5 (`$0180`) and 2.25 (`$0240`) pixels per frame. Measured in Mesen walking right: Leonardo and Michelangelo 1.5, Donatello 1.25, Raphael 2.25.
  - When `$82` is 2 or 7, every character uses Raphael's entry (`LDY #$0008` at `$00:ACCB`). These are probably the surfing stages (3 and 8), but `$82` itself hasn't been traced.
  - The velocity goes to the player's `+$1C`–`+$1F` (x) and `+$20`–`+$23` (depth), and `$00:AD0A` adds it to the position at `+$06`/`+$08` (x) and `+$0A`/`+$0C` (depth) every frame.
  - **Editor patch:** the first walking-speed edit replaces the start of `$00:ACBD` with `JML $00:FE00`, and `$00:ACCB` with `JML $00:FE0E` (the new routine's fifth-block entry; earlier versions of the editor missed it and add it at the next speed edit). The routine there does the same work but reads a 32-byte block per character from `$00:FE60` (Leonardo, Michelangelo, Donatello, Raphael), and a fifth block when `$82` is 2 or 7. The blocks start as copies of what each turtle used. Bank `$00` space from `$00:FE00` to `$00:FFBF` is kept for these patches; the moved hit box tables stop before it.
- **Dashing** (with Player Dash on Auto, `$1FE8` = 0, after holding a direction for 32 frames: `$00:B62A`, `$00:B645`) sets the velocity at `$00:ACAA` from `$01:94D3`: 3 pixels per frame for every turtle.
- **Defense:** a hit lowers a turtle's health by the damage it carries (`$00:DD06`: `$4A` − `$56`), the same for every turtle. Every hit in the Mesen runs (stage 1 Foot Soldier: 4, 4, 6) went this way, for player 1 (`X` = `$0400`). The other path, `$00:CA97` (called from `$00:CA82`), takes a quarter of it, also the same for everyone; what triggers it hasn't been found. Both routines' callers are in the player code. So the game's defense rating is max health (`$01:9639`: 80, 96, 64, 48, exactly 16 × the rating) and the knocked-flying damage (`$01:9AE1`).
  - **Editor patch (damage taken):** the first damage-taken edit replaces `SEC / LDA $4A,X / SBC $56,X` at `$00:DD06` with `JSL $00:FF00` + `NOP`, and `STA $00 / SEC / LDA $4A,X / SBC $00` at `$00:CAA0` with `JSL $00:FF10` + 3 `NOP`s. Each helper scales the damage with the routine at `$00:FF20` and returns health − damage with the subtraction's flags, so the game's `BPL` (clamp at 0) still works. The `$00:CAA0` helper also leaves the scaled damage in `$00`, as the original did.
  - The routine at `$00:FF20` returns round(damage × m / 16), where m is the byte at `$00:FFB0` + character (2, 4, 6, 8). It loops m times, so m is capped at 128 (×8). Damage over 255 is left alone. Every m starts at 16, which gives the game's own damage exactly.
  - Bank `$00`: walking speed uses `$00:FE00`–`$00:FEFF`, damage taken `$00:FF00`–`$00:FFBF`.
- **Checked in Mesen** with both jumps (`$00:ACBD` and `$00:ACCB`) on a copy with every turtle's speed set to 2.0: walking in stage 1 ran the new routine (62 calls) and gave a velocity of `$0200` (the original `$0180`). The `$00:ACCB` path (move `$40`) wasn't reached in that run, so it is checked against the code only.
- **Checked in Mesen** on a copy edited with the editor's code (Leonardo's walking speed 3.0, Donatello's 0.5, Raphael's 1.0; Leonardo's combo hit 1 damage 16 and dash attack 15; Raphael's special 1):
  - Walking right moved Leonardo 3.0, Michelangelo 1.5 (unchanged), Donatello 0.5 and Raphael 1.0 pixels per frame. Going up-left, Leonardo moved 2.12 per frame on both axes; going down-right, x moved 2.12 per frame and depth stopped at the floor's edge.
  - With `$82` forced to 2 while the routine read it, Michelangelo walked at 2.25, the fifth block.
  - Leonardo's first combo hit took the Foot Soldier from 16 health to 0 in one hit. Leonardo's dash attack and Raphael's special set up hit objects with damage 15 and 1 (the original special: 16), but those didn't land on an enemy in the test runs, so the health drop was only seen for the combo hit.
  - **Not checked:** the surfing stages themselves, two players, and the moves in the "not identified" list.
- **Damage taken, checked in Mesen** on that copy with damage taken Leonardo ×0.5, Michelangelo ×0, Donatello ×2 and Raphael ×1, letting the stage 1 Foot Soldier hit each one (its hits do 4, 4, 6):
  - Leonardo lost 2, 2, 3; Michelangelo 0; Donatello 8, 8, 12; Raphael 4, 4, 6, the same as the original ROM.
  - Walking speed and damage taken were patched in the same copy, and both worked.
  - **Not checked:** the quarter-damage path at `$00:CA97` (it didn't run in these tests), player 2, and other enemies' attacks.

## How the game picks and uses the character (traced in Mesen)

- Player objects are at `$0400` (player 1) and `$0470` (player 2). The character is at object `+$14`: 2 Leonardo, 4 Michelangelo, 6 Donatello, 8 Raphael, 0 for no player. The choice is kept in `$00D0` and `$00D2`, and copied into `+$14` at stage start (`$04:AF1E`, `$04:AF48`).
- Select screen: cursors are objects `$1A80` and `$1AC0`, cursor at `+$1A` (`$1A9A`, `$1ADA`, 0–3). `$04:9725`/`$04:96FC` move it (±1 from `$01:D682`, `AND #$0003`, skipping the other player's cursor in two-player mode). `$04:9731` and `$04:974B` store cursor × 2 + 2. Palettes come from `$01:D686` (silhouette and colour entries by cursor) and `$01:D672`, the arrow's x from `$01:D6A6`, and the HUD name from `$01:E5A3` (`$04:D758`). `$04:D545` is the same picker in the status bar, used when a player joins or continues.
- Select screen layout (PPU dump in Mesen): mode 1, BG1 portraits with map `$0000` (64×64, only screen 0 used, portraits in rows 10–25) and tiles `$2000`. BG2 is on but empty (map `$1000`, same tiles). BG3 (text and HUD) has map `$5000` and tiles `$4000`. Vertical scroll is −1 on BG1–3. CGRAM rows 6 and 7 are unused, and HDMA, the windows and colour math are off. The portraits use 84, 95, 85 and 85 tiles. The store routine `$04:9731` runs after every cursor move.
- Per-character tables in bank `$01` are 5 words (index 0 unused, then 2–8), packed back to back, and read as `LDY $14,X / LDA table,Y`. Per-move tables use move base (a multiple of 8) + character. [docs/adding-characters.md](docs/adding-characters.md) lists every table and read site found, and plans how to support more than four characters, including a select screen that scrolls.

## Disassembling with asmdev

`tools/asmdev-dis.ps1` runs asmdev's disassembler from the command line, for checking the addresses in this file. asmdev itself only has a window, but its engine `spasm.dll` exports `Disassemble(byte* rom, ulong* fileOffset, int followRepSep, char* out)` (cdecl; it advances the offset), and `set_mapping(0x20)` selects its built-in LoROM mapping. The DLL is 32-bit, so run the script with 32-bit PowerShell, from a folder holding a copy of `spasm.dll`:

```
C:\Windows\SysWOW64\WindowsPowerShell\v1.0\powershell.exe -ExecutionPolicy Bypass -File asmdev-dis.ps1 rom.sfc 00F025 00F038 0 0
```

The arguments are the start and end CPU addresses (hex) and the starting M and X flags (1 = 8-bit). It disassembles linearly and follows REP/SEP. asmdev prints JSL as `JSR $bbhhll` and JML as `JMP $bbhhll`, and shows only one bank of MVN/MVP. Data is shown as code, so start at a known instruction.

## Not covered yet

- Jump height, and which buttons the unidentified damage table moves (`$00`, `$28`, `$38`, `$40`, `$50`, `$58`, `$60`, `$80`) belong to.
- Putting added characters into the ROM, so they can be picked on the select screen.
- Layouts for new frames still have to fit in bank `$08`. Removing that limit needs a patch to the sprite-drawing routine.
- Names for most enemy and object types and sprite sets (the stage 1 Foot Soldier, the bosses and Splinter are identified), the bosses' attack and projectile types, and the enemies' animation scripts.
- Shared sprite tiles (shadows, dust): which stream or table they come from hasn't been traced, so it isn't known whether the All graphics tab already reaches them.
- In the All graphics tab: names for the lists not seen in the attract mode trace (story scenes, ending, menus and so on), which colours those screens use, and their tile maps (they're shown but can only be painted as tiles).

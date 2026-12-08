# Adding more than four characters

How to make *Turtles in Time* (SNES, USA) support more than four playable characters, and two ways to change the turtle-select screen to show them all: scrolling each portrait down through the characters in its column (section 7, recommended) or scrolling the row to the left (section 6). This is a plan: nothing here is in the editor yet. The editor can already build added characters ([README: Added characters](../README.md#added-characters)), and this is how to put them into the ROM.

Every address is marked with how it was found:

- **traced**: seen running in Mesen, in a run that picked a turtle on the select screen and played part of stage 1. The trace logged every instruction that read the chosen character.
- **scan**: found by searching the code banks for instructions that read the character, then disassembling them. These are real code, but they didn't run in the trace (usually moves that weren't used).
- **to trace**: not looked at yet. Confirm it in Mesen before relying on it.

Addresses are SNES addresses (`$bank:addr`, LoROM). Tables in bank `$01` are read with DB = `$01` from code in banks `$00` and `$04`.

## Contents

1. [How the game identifies a character](#1-how-the-game-identifies-a-character)
2. [Why it's limited to four](#2-why-its-limited-to-four)
3. [The approach](#3-the-approach)
4. [Everything that has to change](#4-everything-that-has-to-change)
5. [Step by step](#5-step-by-step)
6. [A select screen that scrolls left](#6-a-select-screen-that-scrolls-left)
7. [A select screen that scrolls each portrait down](#7-a-select-screen-that-scrolls-each-portrait-down)
8. [Testing](#8-testing)
9. [Still to trace](#9-still-to-trace)

## 1. How the game identifies a character

| What | Where | Found |
|---|---|---|
| Player 1's object | `$0400` (objects are `$70` bytes apart; enemies and other objects follow) | traced |
| Player 2's object | `$0470` | traced (`$04:9757`) |
| **The character** | Object `+$14`: **2 Leonardo, 4 Michelangelo, 6 Donatello, 8 Raphael**, 0 = no player. So player 1's is `$0414` and player 2's is `$0484`. | traced |
| Choice kept between stages | `$00D0` (player 1) and `$00D2` (player 2), same values. `$04:AF1E` and `$04:AF48` copy them into `+$14` when a stage starts, then call `$00:AF72` to set max health. | traced |
| Select-screen cursors | Objects `$1A80` (player 1) and `$1AC0` (player 2). The cursor is at `+$1A`, so `$1A9A` and `$1ADA`, values 0–3. | traced |
| Cursor → character | `character = cursor × 2 + 2`, at `$04:9731` (player 1: writes `$0414` and `$00D0`) and `$04:974B` (player 2: `$0484` and `$00D2`). The same formula is at `$04:8005`, `$04:8019`, `$04:8035` and `$04:8049`, used when a player's `+$14` is still 0. | traced / scan |

In bank `$03` and in many other objects, `+$14` means something else (an enemy type, an attack type), so only code that runs on the player objects counts.

## 2. Why it's limited to four

Three things in the code assume exactly four characters:

1. **Per-character tables are packed.** Each one is 5 words: an unused word for index 0, then Leonardo, Michelangelo, Donatello, Raphael, read as `LDY $14,X / LDA table,Y`. The tables sit back to back, for example `$01:955F`, `$9569`, `$9573`, `$957D`. So a fifth entry would overwrite the next table. There are at least 57 of them (section 4.1).
2. **Per-move tables have a stride of 8 bytes.** The index is a *move base* (a multiple of 8) plus the character (2–8), so there's room for exactly four characters per move. Move bases come from tables (for example `$01:9873`) and from constants in the code (for example `LDA #$0068` at `$00:B501`), and the code sometimes compares the sum with a constant (`CMP #$0028` at `$00:BE90`: move base `$20` + Raphael). Section 4.2.
3. **The select screen wraps at four.** `AND #$0003` at `$04:9702`, the arrow positions at `$01:D6A6` (4 entries), the palette entries at `$01:D686` (4 per set), and the portraits are fixed in a 32×32 map. Section 4.3.

Space is the other limit. Bank `$01` has only about 480 bytes free (`$01:FE1F`–`$01:FFFF`), and the editor already uses it for animation scripts that grew. So the bigger tables can't simply be rebuilt in bank `$01`.

## 3. The approach

**Character numbering: slot and group.** Keep the low byte of `+$14` as a **slot** (2, 4, 6 or 8) and use the high byte as a **group**: group 0 is the four turtles, group 1 is characters 5–8, group 2 is characters 9–12, and so on. Character `n` (0-based) is stored as `(n / 4) << 8 | (n % 4) × 2 + 2`. So Leonardo is `$0002` and the fifth character is `$0102`.

Why this rather than 10, 12, 14…:

- **Per-move index arithmetic doesn't change.** `move base + $14` is still `move × 8 + slot` in the low byte, with the group in the high byte. No per-move stride needs rescaling, and constants like `CMP #$0028` keep meaning "Raphael's fifth hit" (a group 1 character in slot 8 won't match, which is what you want).
- **Every "is this a player?" check (`LDA $14,X / BEQ`) still works**, because the value is never 0.
- **Every lookup has to be patched anyway** (the tables can't grow in place), so the patched lookup can just as easily split the index into group and slot.

The cost: every read of a character table has to go through a helper (section 5.2). A missed read doesn't crash, it reads the wrong data for characters 5 and up. That's why section 7 compares every table read in Mesen.

**Tables go to the expanded ROM.** The widened tables live in the 2 MiB expansion (banks `$20`–`$3F`, allocated with the editor's allocation header at file `$100000`). Each read site calls a small helper that reads the table with a 24-bit (long) address. The editor already does this for the hit box tables (`$00:C6E3` and `$00:C707` call helpers at `$00:FBE8` and `$00:FC06`, see the README's [Attack reach](../README.md#attack-reach)).

**Animation scripts must stay in bank `$01`.** The script player (`$04:934B` and `$04:936E`) reads scripts with a 16-bit pointer and DB = `$01`. Many per-character tables hold script pointers, so a new character's scripts need bank `$01` space too. The original 121 scripts take 955 bytes (`$01:C29E`–`$C659`), so roughly 240 per turtle, and only about 480 bytes are free. There are three ways round this, in order of preference:

1. **Reuse the base turtle's scripts and offset the frames.** `$04:9373`–`$04:93AB` is the only code that reads the frame tables. Patch it to add a per-player *frame offset* (from a per-character table) to the frame number. A character made from Leonardo then plays Leonardo's scripts and poses, but each frame number points into the character's own block of frames (frames 454 and up, already supported by the editor's moved frame tables). This matches the editor's **New turtle** and **Shares a source** kinds, and it needs no new scripts at all.
   - **Caveat:** a few generic animations (shell spin, thrown, knocked down) use frames in Leonardo's range for everyone (README: Per-character animation tables). With a single offset per character, those would also be offset. So either give every character a full copy of those frames, or make the offset apply only to frames inside the base turtle's range (one compare in the patch).
2. **New scripts in the free end of bank `$01`.** About 2 characters' worth.
3. **Patch the script player to take long pointers.** This removes the limit, but `$04:934B` is called from hundreds of places with `LDY #script`, so the 16-bit pointer would have to become an index into a long table. It's a larger job, only worth it for many fully unique characters.

**A lighter alternative,** if you only want new looks: keep the game at four slots and add a per-player "skin" byte, read only by the frame upload (frame offset, as above) and the palette loader. That's very few patches, but each skin plays exactly like its base turtle (stats, moves, reach, sounds). The rest of this document is the full version.

## 4. Everything that has to change

### 4.1 Per-character tables (5 words: index 0 unused, then 2, 4, 6, 8)

All in bank `$01`. **Kind** says what the entries are: *script* = an animation script pointer passed to `$04:934B` (its delay is a constant in the code unless a delay table is listed); *pose* = a single frame (frame × 3) passed to `$04:936E`; *value* = a number.

| Table | Read at | Kind | Meaning | Found |
|---|---|---|---|---|
| `$9639` | `$00:AF72` | value | max health | traced |
| `$9643` | `$00:B196`, `$00:C290` | value | special attack cost (SBC) | traced |
| `$964D` | `$00:B0AF` | value | throw range (CMP) | traced |
| `$9AE1` | `$00:BA68` | value | knocked-flying damage (SBC) | scan |
| `$9E35` | `$00:DB53` | value | pizza cap (ADC and CMP) | scan |
| `$A04F` | `$00:C89F` | value | HUD health divisor | traced |
| `$95EF` | `$00:B189` | value | special attack state | traced |
| `$95F9` | `$00:B06A` | value | another attack state | scan |
| `$955F`, `$9569`, `$9573` | `$00:B761` | value, delay, script | move timer, then delay and script | traced |
| `$957D`, `$9587`, `$9591` | `$00:B775` | value, delay, script | the same for another move | traced |
| `$987B` | `$00:C3E8` | value | facing flip for a pose drawn the other way (EOR) | scan |
| `$9A5B` | `$00:C402` | value | the same (EOR) | scan |
| `$94C1` | `$00:ACBD` | value | walking speed: offset of the character's velocity block in `$01:9663` (README: How the power ratings are stored). When `$82` is 2 or 7, every character uses Raphael's entry (`LDY #$0008`). Once the editor has patched walking speed, `$00:ACBD` jumps to `$00:FE00` and this table is no longer read | traced |
| `$94DB` | `$00:B8DD` | pose | | traced |
| `$9509`, `$9513` | `$00:B719` | pose | `$9513` when bit 6 of object `+$30` is set | traced |
| `$951D` | `$00:B32F` | pose | | traced |
| `$9527` | `$00:B2F2` | pose | | traced |
| `$9555` | `$00:B730` | script | | scan |
| `$959B` | `$00:B4C1` | pose | | scan |
| `$95A5` | `$00:B553` | script | | scan |
| `$95C7` | `$00:B5E5` | pose | | scan |
| `$99FD` | `$00:BFD0` | pose | | scan |
| `$9A07` | `$00:BF34` | script | | scan |
| `$9A1B` | `$00:C0BE` | script | | scan |
| `$9A25` | `$00:C193` | pose | | scan |
| `$9A51` | `$00:BC97` | script | | scan |
| `$9C79` | `$00:D0D9` | script | | scan |
| `$9CB7` | `$00:D9C3` | script | | traced |
| `$9D4F` | `$00:D15A` | script | | scan |
| `$9D59` | `$00:D246` | script | | traced |
| `$9D63` | `$00:CF79` | script | | traced |
| `$9D6D` | `$00:CFFD` | pose | | traced |
| `$9D7B` | `$00:D18F` | pose | | traced |
| `$9D85` | `$00:D399` | script | | scan |
| `$9D8F` | `$00:D123` | script | | traced |
| `$9D99` | `$00:CDCD` | pose | | traced |
| `$9DA3` | `$00:D4A4` | script | | traced |
| `$9DAD` | `$00:D58D` | pose | | scan |
| `$9DD9` | `$00:D433` | pose | | scan |
| `$9DE3` | `$00:D301` | ? | passed to `$00:D438` | scan |
| `$9DED` | `$00:CC04` | script | | scan |
| `$9E13` | `$00:D6B4` | script | | scan |
| `$9E3F` | `$00:CE42` | pose | compared with the current frame (CMP `$00,X`) | traced |
| `$9E4D` | `$00:C9CA` | script | | scan |
| `$9E57`, `$9E5F` | `$00:CA63` | ?, pose | `$9E57` is read after `PLY`; check that Y is the character | scan |
| `$D6D0` | `$04:9DCF` | text | name string pointers (`$E65A`, `$E663`, `$E671`, `$E67B`) | scan |
| `$D742`, `$D74C` | `$04:9C2E` | text | BG3 map address and string pointer, drawn by `$04:DB8A` | scan |
| `$EBA6` | `$04:F15B` | pose | in a scene coded at `$04:F15B`–`$04:F272` (not identified; Leo's entry is frame 19) | scan |
| `$EBB0`, `$EBBA` | `$04:F21C`, `$04:F272` | script | the same scene | scan |

The editor's `Movesets` class already finds 55 groups of per-character scripts and poses by their content. That list and this one overlap, and both should be merged into one table list before patching.

### 4.2 Per-move tables (index = move base + character)

The index is `move × 8 + slot` (Y = 2…8 within each 8-byte move). With slot and group numbering (section 3) the index gets the group in its high byte, and the helper splits it.

| Table | Meaning | Read at | Found |
|---|---|---|---|
| `$01:976B` | attack type (hit box) | combo code at `$00:BEB0` | README |
| `$01:97EF` | flip flag | `$00:BEB0` | README |
| `$01:9AF3` | damage (high byte) and hit effect (low byte) | `$00:C71A` | traced |
| `$01:9A65` | hit sound | `$00:BEB0`, `$00:C0AC` (index `slot + 8`) | README / scan |
| `$01:96E7` | frames before the hit | `$00:BE8D` | README |
| `$01:9729` | attack length | `$00:BE8D` | README |
| `$01:9831`, `$01:97AD` | script and delay | `$00:BE8D` | README |
| `$01:9B7D` | pose | `$00:D09E` (`ADC $0014,X`), `$00:D213` (`slot + 8`) | traced |
| `$01:9C67` | pose | `$00:D842` (base 0) | scan |
| `$01:9DC7` | pose | `$00:D3FC` (base 0 or Y) | scan |
| via `$00:C685` | hit box placement, from A = base + character | `$00:B505` (base `#$68`), `$00:B5DA`, `$00:BFE0` | traced / scan |
| via `$00:C22F` | not identified (A = 6, Y = base + character) | `$00:BCAE` (base `$40`), `$00:C221` (base `$30`) | scan |

Where move bases come from: `$01:9873` (read at `$00:BE8A`, values `$08`, `$18`, `$20`…), constants in the code (`$00:B501`, `$00:BCB0`, `$00:C223`, `$00:D215`, `$00:D3F8`, `$00:D83E`) and the combo counter `$5E,X` (README: `$5E` = move × 8 + character).

Special cases that compare a combined index: `$00:BE90` `CMP #$0028` (Raphael, move base `$20`).

The hit box shape tables (`$9885`, `$98F1`, `$995D`, `$9995`) are indexed by **attack type**, not by character. They need no change, and the editor can already move them.

### 4.3 Select screen

| What | Where | Found |
|---|---|---|
| Left/Right handling | `$04:964E` calls `$04:969B` for each player with their joypad word (`$28`, `$2A`) | traced |
| Move the cursor | `$04:9725`: right → +1, left → −1 (`$01:D682` = `$0001`, `$FFFF`), then `$04:96FC`: add, **`AND #$0003`** at `$04:9702`. In two-player mode (`$A8` ≠ 0) it compares with the other cursor and adds the step again if they're equal, so both players can't stop on the same turtle. | traced |
| Silhouette for the old cursor, colour for the new | `$04:96E5`: palette entry from `$01:D686` + (cursor + `$12`) × 2. `$12` is 0 for silhouettes and 4 for colour, plus 8 when `$1FF0` is set (not identified). 16 entries: `$8B5C $8B68 $8B74 $8B80` (silhouettes), `$8B59 $8B65 $8B71 $8B7D` (colour), then the `$1FF0` set. Each entry is a palette list entry loaded by `$00:A155`, and it carries its own CGRAM row (portrait k uses row 2 + k). | traced |
| Colour palette when the screen opens | `$04:97E1` → `$04:97FF`: `$01:D672` + cursor (+4 when `$1FF0` is set) | traced |
| Status bar palette for the cursor | `$04:9812`: player 1's entry from `$01:8B98`, player 2's from `$01:8BA4` (3 bytes per turtle, README: status bar palettes) | traced |
| Arrow sprite ("1UP"/"2UP") | Objects `$05C0` and `$06A0`. Its x comes from `$01:D6A6` + cursor × 2 (`$28`, `$68`, `$A8`, `$E0`), set at `$04:97BF` (player 1's goes to `$05C8`). | traced |
| HUD name on the select screen | `$04:D758`: pointer from `$01:E5A3` + cursor × 2 (4 entries, 4-letter names), drawn at the BG3 address from `$01:E597` (per player) | traced |
| Store the choice | `$04:9731` and `$04:974B` (section 1). `$04:964E` calls them after every cursor move, so `$0414`/`$00D0` always hold the turtle under the cursor. | traced |
| Portraits | BG1, mode 1, 4bpp. Pack at file `$012610`: tiles 0–255 at VRAM `$2000`, 256–351 at `$3000`, a 32×32 map at `$0000`. Each portrait fills a 64-pixel column. Two other packs (`$01226C`, `$01231F`) use the same tiles with their own maps (probably the versus and time trial screens). | README |
| Picker during play | When a player joins or continues, `$04:D545` lets them choose in the status bar: Left/Right go through `$04:9725` (same wrap), then `$04:D758` (name) and `$04:9812` (status bar palette). `$04:D35E` and `$04:D3A1` start it when `$0484` or `$0414` is 0. | traced / scan |

### 4.4 Other per-character data

| What | Where | Change | Found |
|---|---|---|---|
| Sprite palettes | file `$0492FD` + 32 × turtle, colours 2–14 (the editor writes these) | one more per character. The loader during play wasn't traced. | README / to trace |
| Status bar palettes | `$01:8B98` (player 1) and `$01:8BA4` (player 2), 3-byte palette list entries per turtle, records in bank `$09` | one entry per character in each table. Both are read by character during play and by cursor on the select screen. | README |
| HUD names | `$01:E5A3` (4 pointers) | one per character | traced |
| Full names | `$01:FBF4`, and the pointer table `$01:D6D0` | one per character | README / scan |
| Name position | `$04:9DD4`: BG3 address from `$01:D6DA` + character + `$01:D6EC` (player). So each name has its own position per player, because the names differ in length. | 2 words per character | scan |
| Unidentified scene | `$04:CA2B`: palette entry `$01:E167` + (character − 2). `$04:D06C`: two colours from `$01:E16F` + (character − 2) × 2, to `$18F4` and `$18F6`. | entries per character | scan |
| Free character search | `$04:9E80`: starting from 2, steps by 2 until a value is found that neither `$0414` nor `$0484` holds | works for any number of characters if it steps through the same numbering (with groups it has to step through the list of valid values) | scan |
| Frame graphics | frame tables, moved by the editor to room for 2,048 frames | the frame offset patch (section 3) | README |
| Hit boxes | per move × character (4.2) | nothing extra | README |
| Sounds per character | only through per-move tables (`$9A65`, the `$00:C22F` index). No other per-character sound table was found. | as 4.2 | scan |

## 5. Step by step

### 5.1 Space and numbering

1. Expand the ROM to 2 MiB (`Expansion.expand`), if it isn't already.
2. Pick the maximum number of characters N, and allocate one block in the expansion for the character tables: about `(N + 1) × 2` bytes per 4.1 table, `moves × 8 × groups` per 4.2 table, plus per-character records for the select screen (section 6).
3. Add a table `CHAR_OF[cursor]` (N words) that gives the `+$14` value for each select-screen position. That way the order on the select screen is free, and the group and slot encoding stays in one place.

### 5.2 Per-character table reads

Copy each 4.1 table into the expansion in group-major order: group 0's 5 words (the original table), then group 1's 5 words, and so on. Then patch every read site to call a helper.

**Where `LDY $14,X` is right before the read** (most sites, 5 bytes: `B4 14 B9 lo hi`), replace both instructions with a 4-byte `JSL` and a `NOP`:

```
; site, e.g. $00:AF72:  LDY $14,X / LDA $9639,Y  ->  JSL helper_9639 / NOP
helper_9639:          ; A, X, Y 16-bit at every site in 4.1
    LDA $14,X         ; group in the high byte, slot (2..8) in the low byte
    PHX
    JSR char_index    ; X = group * 10 + slot
    LDA >NEW_9639,X   ; long read: BF ll hh bb
    PLX
    LDY $14,X         ; the code after the site may still use Y as the character
    ORA #$0000        ; set N and Z from A again (PLX and LDY changed them)
    RTL
char_index:           ; shared: A = $14 value -> X = group * 10 + slot
    PHA
    AND #$00FF
    STA $00F0         ; a free scratch word: check it really is free
    PLA
    XBA
    AND #$00FF        ; group
    ...               ; times 10 (ASL, STA, ASL, ASL, CLC, ADC), plus the slot
    TAX
    RTS
```

**Where the lookup is separate from the `LDY`** (`$00:B719`, `$00:B761`, `$00:B775`, `$00:CA63`), or where the read is an `SBC`, `CMP`, `ADC` or `EOR` (`$9643`, `$964D`, `$9E35`, `$987B`, `$9A5B`), patch just the 3-byte instruction with a 3-byte `JSR` to a stub in the same bank. The stub reproduces the operation: for `SBC $9643,Y` it must keep the caller's carry (`SEC` comes before the site), so load the table value into a scratch word and `SBC` that.

**Space:**
- About 15–25 bytes per helper. All the bank `$00` sites fit in the free space at `$00:F858`–`$00:FFBF` (1,896 bytes). The editor puts the moved hit box tables there too, once that feature has been used, so allocate from what's left.
- Bank `$04` has 238 bytes free at `$04:FF12`, enough for its 6 sites.
- A long helper can live in the expansion if a site is reached by `JSL`. A `JSR` stub must be in the same bank as the site.

Check each site's register widths before patching. All those listed run with 16-bit A and X (`REP #$30`), but confirm it in Mesen.

### 5.3 Per-move table reads

The index arithmetic stays as it is. Copy each 4.2 table into the expansion as one 8-byte-stride table per group (group 0 is the original). Patch each read (`LDA table,Y` with Y = base + `$14`) to a helper:

```
    PHX
    TYA
    XBA
    AND #$00FF            ; group
    ...                   ; times the table's size per group
    STA scratch
    TYA
    AND #$00FF            ; move * 8 + slot
    CLC
    ADC scratch
    TAX
    LDA >NEW_TABLE,X
    PLX
    ORA #$0000
```

The combo code (`$00:BEB0`) and `$00:BE8D` read through `$5E,X`, which already holds base + `$14`, so the group comes along for free. Trace `$00:C685` and `$00:C22F` to find the tables they read with that index.

### 5.4 Select screen, picker and names

- **Wrap:** replace `AND #$0003` at `$04:9702` (3 bytes) with `JSR wrap` in bank `$04`, which brings A into 0…N−1: add N if it's negative, subtract N if it's N or more. The two-player skip after it works unchanged.
- **Store:** replace `ASL / PHA … ADC #$0002` at `$04:9737`–`$9744` and `$04:9751`–`$975E` with a lookup in `CHAR_OF`. Do the same at `$04:800A`, `$04:801E`, `$04:803A` and `$04:804E`.
- **Name pointers:** `$04:D758` gets A = cursor × 2. Repoint `LDA $E5A3,Y` to a helper that reads an N-entry HUD name table.
- **Palettes:** repoint `$04:96EF` (`LDA $D686,Y`), `$04:980A` (`LDA $D672,Y`) and `$04:9812`'s status bar entry reads to per-character tables. With the scrolling screen, `$04:96E5` changes more (section 6).
- **Arrow position:** `$04:97BF` reads `$D6A6` by cursor. With scrolling it reads by visible position instead (section 6).
- **Player 2 HUD default:** player 2's empty status bar shows "DON". Where that default comes from wasn't traced. The free character search at `$04:9E80` must step through valid values.

### 5.5 Frame offset (if reusing the base turtle's scripts)

Patch the frame upload at `$04:9373`. Before the five long `LDA table,X` reads, add the player's frame offset × 3 to X: look it up by `$14` through `char_index`. Only add it when the frame is inside the base turtle's range, if the generic Leonardo-range frames should stay shared. Then add a per-character frame offset table. The four turtles' entries are 0.

### 5.6 The editor

The **Added characters** data (`<rom>.characters`) has everything per character: frames, palette, scripts and delays, stats, names, hit boxes and portrait. Writing it into the ROM means:

- one entry per character in every 4.1 and 4.2 table
- scripts in bank `$01`, or a frame offset
- palettes and status bar entries
- `CHAR_OF`
- the select-screen records (section 6)

Add it as a new `Expansion` user, with the patches applied once and recorded in the allocation header, as the hit box move does.

## 6. A select screen that scrolls left

The first of two designs. Section 7 has the other, which needs less VRAM and leaves more of the screen as it is. Section 7.3 has the select screen's real layout, measured in Mesen; this section uses it too.

### 6.1 What it should do

- Four portraits are visible at a time, in the same 64-pixel columns as now.
- Moving right past the fourth portrait scrolls the row left by one portrait, showing the next character. Moving left past the first scrolls it right.
- The row wraps: after the last character comes the first again, so it scrolls forever in either direction.
- The portrait under a cursor is in colour, the others are silhouettes, as now.
- Two players: both cursors stay on the same row, and the two-player skip stays.

### 6.2 New state (WRAM)

Find free bytes in WRAM for these, for example near the cursor objects (`$1A80`–`$1AFF`). Check them in Mesen first.

| Name | Meaning |
|---|---|
| `W` | position (character index) of the leftmost visible portrait |
| `SCROLL` | scroll in progress: pixels left to move, signed |
| `HOFS` | BG1 horizontal scroll, 0–511 |
| `RES[8]` | which character is loaded in each of the 8 map column groups (or −1) |

The cursors `$1A9A` and `$1ADA` keep their meaning, now 0…N−1.

### 6.3 Background layout

- BG1's map is already **64×64 cells** (both size bits set). Only screen 0 is filled, so screen 1, to the right (VRAM words `$0400`–`$07FF`), is free for the ring.
- The 512-pixel map holds **8 column groups**, each 8 tiles wide (one portrait). Character position `p` is drawn in group `p mod 8`, so the row can wrap without limit.
- `HOFS = (W × 64 + scroll offset) mod 512`. Write it to BG1HOFS (`$210D`, twice) each frame, or through the game's register shadow if it keeps one for BG1 (to trace).

### 6.4 Portrait data

Today the four portraits share two tile streams and one map. For the scrolling screen, store each character's portrait on its own, in the expansion:

| Field | Size |
|---|---|
| compressed tiles (the game's format, `KonamiLz`) | up to `TILES_PER_SLOT` tiles |
| map words for its 8 × 16 cells (rows 10–25, as in the original), tile numbers relative to the start of its tiles, palette bits 0 | 256 bytes |
| colour palette entry and silhouette palette entry (palette list entries, as in `$01:D686`) | 3 bytes each |
| HUD name pointer, full name pointer | 2 bytes each |

The editor's `SelectScreen` can split the original screen into four of these: it already knows which tiles belong to which 64-pixel column.

### 6.5 Tiles: 5 slots, loaded on demand

- BG3's tiles and map fill VRAM `$4000`–`$5FFF` on this screen (7.3), so the portraits have only `$2000`–`$3FFF`: 512 tiles.
- That's **5 portraits resident**, with a fixed **tile slot** of `TILES_PER_SLOT` = 102 tiles each: the 4 visible ones plus one off-screen neighbour, on the side the cursor last moved toward. The largest original portrait has 95 tiles.
- A scroll the other way has to wait for that neighbour to load (a few frames: decompress, then DMA), unless the decompressed neighbours are kept in WRAM, as in 7.7.
- Make the editor refuse portraits bigger than a slot.
- When the window moves right by one, the slot of the portrait now 2 to the left of the screen is free. Load position `W + 4` (the new right neighbour) into it:
  1. Decompress its tiles into a WRAM buffer with the game's decompressor (`$00:9F5E`). This takes more than one frame for a full portrait, so do it during the scroll or right after it, never inside vblank.
  2. Queue the tiles (up to 3 KB) for DMA to the slot's VRAM through the game's DMA queue (`$00:8D8D`), in pieces of 1 KB or less per frame so vblank isn't overrun.
  3. Write the 128 map words into column group `(W + 4) mod 8`, rows 10–25, with the slot's tile base and the portrait's palette row added, queued the same way (256 bytes).
- Loading left works the same way with `W − 1`.
- When the screen opens, load positions `W` to `W + 4` with the screen off (forced blank), as the game loads its packs now.

### 6.6 Palettes

The original gives portrait k CGRAM row 2 + k (rows 2–5), and each palette entry names its row. Rows 6 and 7 are unused on this screen (7.3), so **slot s uses row 2 + s** (rows 2–6), and row 7 stays spare.
- The palette list entries carry their row, so store the palettes per character as plain colour lists (15 colours and the silhouette colour). Load them with a small routine that takes the row from the slot instead of using `$00:A155`.
- `$04:96E5` becomes: silhouette for the old cursor's slot, colour for the new one's.

### 6.7 Moving and scrolling

On Left or Right (`$04:969B`):

1. If a scroll is in progress, ignore the press (or queue one press).
2. Silhouette the portrait under the old position, unless the other player's cursor is on it.
3. Move the cursor with the new wrap (section 5.4). The two-player skip applies.
4. Work out the visible position `v = cursor − W` (mod N, using the shorter way round).
   - If `v` is 0–3, there's no scroll.
   - If `v` is 4 (moved right past the edge): `W += 1` and `SCROLL = +64`.
   - If `v` is −1: `W −= 1` and `SCROLL = −64`.
5. Colour the portrait under the new position. Update the HUD name and the status bar palette.
6. Each frame, while `SCROLL` ≠ 0, move 8 pixels toward the target (8 frames per portrait). Update `HOFS`, and move both arrow sprites by the same amount. When it's finished, start loading the new off-screen neighbour (6.5).

**Arrow x** (`$04:97BF`): read `$01:D6A6` by visible position `cursor − W`, not by cursor, then subtract the scroll still in progress.

**Two players:** the window follows the player who moved last. If the other player's cursor ends up off-screen, keep its arrow at the nearest edge, flipped to point outward (or don't let the window move past the other cursor: simpler, but it blocks a player). The skip rule (`$04:96FC`) works unchanged with the new wrap.

**The in-game picker** (`$04:D545`) has no portraits. It only needs the new wrap, `CHAR_OF`, the names and the status bar entries.

**The other select screens** (the packs at `$01226C` and `$01231F`) need the same treatment once they're identified.

### 6.8 Patches on the select screen, in short

| Address | Now | Becomes |
|---|---|---|
| `$04:9702` | `AND #$0003` | `JSR wrap` (mod N) |
| `$04:969B`–`$04:96D8` | silhouette, move, colour | the routine in 6.7 |
| `$04:96E5` | palette from `$01:D686` by cursor | palette by character into its slot's row |
| `$04:97BF` | arrow x from `$01:D6A6` by cursor | by visible position, minus scroll |
| `$04:97FF` | opening palette from `$01:D672` | by character |
| `$04:9812` | status bar entry by cursor | by character |
| `$04:9731`, `$04:974B` | `cursor × 2 + 2` | `CHAR_OF[cursor]` |
| `$04:D758` | HUD name from `$01:E5A3` by cursor | by character |
| screen setup | pack `$012610`: tiles and screen 0 of the 64×64 map | load 5 portraits into slots, using screen 1 of the map as well |
| per frame | (nothing) | step the scroll, write BG1HOFS, run the load queue |

## 7. A select screen that scrolls each portrait down

This is the alternative to section 6, and the one I'd build. The four columns stay where they are. Each column becomes a **reel**: Left and Right move between columns as now, and Up and Down scroll *that column's* portrait vertically to the next or previous character in it. Only one portrait moves, the arrows never move, and the screen looks like the original until someone presses Up or Down.

### 7.1 What it should do

- The four columns stay at x 0, 64, 128 and 192. Each one holds a list of characters, and shows one of them.
- **Down:** the next character in the column slides in from above, pushing the current one out at the bottom. **Up:** the previous character slides in from below. Both wrap round the column's list. (Swap the two if you'd rather Down meant "the list moves up".)
- A column with only one character doesn't scroll.
- The portrait under a cursor is in colour and the others are silhouettes, as now. The one sliding in under the cursor is in colour from the start.
- Two players: each cursor is on its own column (the existing skip rule), so a player can only scroll their own column.
- Small up and down arrow sprites above and below the cursor's column show that it holds more characters (optional, but players won't find Up and Down otherwise).

### 7.2 How the characters are arranged

**Column = slot, reel position = group.** With the slot and group numbering from section 3, column c (0–3) holds slot c's characters, and the reel position is the group. So the character under a cursor is:

```
character = REEL[c] << 8 | (c × 2 + 2)
```

That's the original formula with the reel position in the high byte. The store routines `$04:9731` and `$04:974B` only need `ORA REEL[c] << 8` added, and `CHAR_OF` isn't needed on this screen.

- Group 0 is the four turtles, so every reel starts on its turtle and the screen opens exactly as it does now.
- A column's list is its slot's characters: group 0, 1, 2… as far as that slot goes. Columns can have different lengths (a `COUNT[4]` table).
- Each character belongs to exactly one column, so the two players can never pick the same character. With the skip rule, they can't even be on the same column.

If you'd rather order the characters freely, use a table `REEL_LIST[c][k]` of character values instead. Only the store routines change.

### 7.3 What the select screen has free (traced in Mesen)

A PPU dump on the select screen showed this:

- **BG mode 1.** The main screen shows BG1, BG2, BG3 and sprites (`$212C` = `$17`), and nothing is on the subscreen.
- **BG1** has its map at VRAM `$0000` and tiles at `$2000`. Its map is **64×64 cells** (both size bits set). The portraits use only screen 0, rows 10–25 (16 rows, 128 pixels tall), with palettes 2–5.
- **BG2 is switched on but empty.** Its map is 64×64 at `$1000`, every cell is tile 0, and it uses the same tiles as BG1 (`$2000`). So BG2 is free for the moving portrait, it can draw BG1's tiles with no extra loading, and turning it on needs no register change.
- **BG3** (the text and HUD) has its map at `$5000` and tiles at `$4000`, drawn on top (BG3 priority bit set). VRAM `$4000`–`$5FFF` is in use, so the portraits' tiles must stay in `$2000`–`$3FFF` (512 tiles).
- **Vertical scroll** is 1023 (−1) on BG1–3, so map row 10 appears from screen line 81.
- **CGRAM rows 6 and 7 are all zero** (unused). Rows 2–5 are the portraits.
- **Free registers:** HDMA is off (`$420C` = 0), the windows are unused, and colour math is off.
- **Portrait sizes:** the four portraits use 84, 95, 85 and 85 tiles.

### 7.4 The technique: BG2 over one column

Only one column must move, but a background layer has one vertical scroll for its whole width. So the moving column is drawn on BG2 for the length of the scroll:

- **Windows** confine BG2 to that column, and hide BG1 there.
- **HDMA** narrows the window to the portrait's lines, so the portrait sliding in doesn't show over the title text or below the frame. BG3 is drawn above anyway, but the area outside the portrait should stay empty.
- **BG2's vertical scroll** does the moving.

When the scroll ends, the new portrait is written into BG1's map and BG2 is emptied again.

**Why not the alternatives:**
- **Mode 2's per-tile vertical offsets** would scroll a column on its own, but mode 2 has no BG3, and BG3 holds the text and both status bars.
- **Rewriting the column's map each frame**, moving 8 pixels at a time, needs no BG2, windows or HDMA, but it moves in whole tiles. It's still worth doing first as a prototype (section 7.9).

### 7.5 New state (WRAM)

Find free bytes for these and check them in Mesen, as in 6.2.

| Name | Meaning |
|---|---|
| `REEL[4]` | reel position (group) shown in each column |
| `COUNT[4]` | how many characters each column holds (a ROM table) |
| `ROW[4]` | CGRAM row of each column's palette (starts 2, 3, 4, 5) |
| `SLOT[4]` | tile slot of each column's portrait (starts 0, 1, 2, 3) |
| `SPARE_ROW`, `SPARE_SLOT` | the free row (starts 6) and the free slot (starts 4) |
| `MOVING` | column scrolling now, or −1 |
| `VOFS2` | BG2 vertical scroll during the scroll |
| `PENDING[2]` | one queued Up or Down per player, done when the current scroll ends |

### 7.6 VRAM and palettes

- **Tiles: 5 slots of 102 tiles** (5 × 102 = 510, in `$2000`–`$3FFF`): the four shown portraits plus the one sliding in. The largest original portrait has 95 tiles, so they fit. Make the editor refuse a portrait over 102 tiles.
- **Map:** each portrait is 8 × 16 cells (256 bytes of map words), as in the original. If you want taller portraits, the column has room for 8 × 28, but then the scroll distance and the HDMA lines grow to match.
- **Palettes: 5 rows** (2–6): one per column, plus the spare for the incoming portrait. Row 7 stays free, for example for a second spare so both players' portraits can be prepared at once.
- **Swapping:** when a scroll ends, the incoming portrait keeps the spare row and slot, which become the column's. The outgoing portrait's row and slot become the new spares. Nothing is copied.

### 7.7 One scroll, step by step (Down on column c, from character A to B)

**Before the scroll (B must be in VRAM):**

1. Keep the next and previous characters of each cursor's column decompressed in WRAM ahead of time, so a press only waits for DMA. That's 4 buffers of up to 3.3 KB in bank `$7F` (free space to trace). Refill them after every scroll and every Left/Right.
2. On the press, queue B's tiles for DMA into `SPARE_SLOT` through the DMA queue (`$00:8D8D`), at most about 1 KB per frame, so 3–4 frames. Load B's colour palette into `SPARE_ROW`.
3. Write two copies into BG2's map, at column c (cells c×8 to c×8+7):
   - A's 8 × 16 words, at rows 10–25, exactly as in BG1 (same tiles and palette row), so BG2 starts out looking identical.
   - B's words (slot tile base and spare row added) directly **above**: rows −6 to 9, which is rows 58–63 and 0–9, because the 64-row map wraps.
   - For Up, put B directly **below** instead: rows 26–41.

**Start (in vblank):**

4. Window 1 left = `c × 64`, right = `c × 64 + 63` (`$2126`, `$2127`).
5. `$2123` (W12SEL): BG1 window 1 on (hide BG1 inside), BG2 window 1 on and inverted (hide BG2 outside).
6. `$212E` (TMW) = `$03`: the window masks BG1 and BG2 on the main screen.
7. HDMA on a free channel (7, unless the DMA queue uses it: check `$00:8CCB`), mode 1 (two registers) to `$2126`/`$2127`:
   - lines 0–80: left = 255, right = 0 (an empty window: BG1 shows and BG2 is hidden everywhere)
   - lines 81–208: `c × 64`, `c × 64 + 63` (the portrait's lines, with the −1 scroll)
   - lines 209–223: empty again
   - Check the exact first and last line in Mesen.

**Each frame:**

8. `VOFS2` moves 8 pixels per frame: from 1023 down to 1023 − 128 = 895 for Down, or up to 1023 + 128 (mod 1024) for Up. Write it to `$2110` (twice, low then high) in vblank. That's 16 frames, about a quarter of a second. An ease-out (larger steps first) looks better. The game may keep scroll shadows that it writes in NMI; if so, write the shadow (to trace).

**End (in one vblank):**

9. Write B's 128 words into BG1's map at column c, rows 10–25 (256 bytes, through the DMA queue).
10. Turn the window off (`$212E` = 0, HDMA channel off) and set BG2's scroll back to 1023.
11. Clear the two copies in BG2's map, in that frame or the next. BG2 is fully masked until the window goes off, so do the clear first, or turn BG2 off in `$212C` during the swap and back on at the next start.
12. Swap rows and slots (7.6), set `REEL[c]`, run the store routine (`$04:9731` or `$04:974B`) so `$0414`/`$00D0` hold B, and update the HUD name (`$04:D758`) and the status bar palette (`$04:9812`).
13. Refill the WRAM neighbours (step 1), then start a `PENDING` press if there is one.

**Register timing:** the window, HDMA and scroll registers must change in vblank, or the frame tears. They can be written from the game's NMI handler (to trace), or from a hook in the code that already writes the frame's DMA queue.

### 7.8 Input, the cursor and two players

- `$04:964E` calls `$04:969B` with each player's joypad word (`$28`, `$2A`). `$04:969B` only tests Left and Right (`AND #$0300`): if neither is pressed it returns with carry set, otherwise it moves the cursor and returns with carry clear, and `$04:964E` then calls the store routine. **So the store runs after every move, and `$0414`/`$00D0` always hold the turtle under the cursor.**
- Add an Up/Down test (`AND #$0C00`: `$0800` Up, `$0400` Down) to `$04:969B`, before the Left/Right test, that starts or queues a scroll for the cursor's column and returns with carry set (the store runs when the scroll ends).
- Left/Right is unchanged: 4 columns, `AND #$0003`, the skip rule. The only difference is that the colour palette for the new column goes to `ROW[c]` (`$04:96E5`), and the portrait comes from `REEL[c]`.
- Left/Right is refused while the cursor's own column is scrolling.
- **Two players at once:** BG2 has one vertical scroll and window 1 has one range, so only one column can move at a time. If the other player presses Up or Down during a scroll, it's queued (`PENDING`) and starts when the first ends, about 16 frames later. Two columns could move together if both started on the same frame in the same direction (window 2 for the second column), but queueing is simpler and barely noticeable.
- **The in-game picker** (`$04:D545`) has no portraits. Let Left/Right step through all the characters there (the flat list from section 5.4), or keep columns and add Up/Down there too.

### 7.9 Build it in two steps

1. **Prototype, no windows:** on Up or Down, rewrite column c's 8 × 16 map words in BG1 every frame, shifted down by one row (8 pixels), filling the top row from B and dropping the bottom row of A. That's 16 frames, 256 bytes of DMA per frame. B's tiles and palette are loaded first, as in 7.7. This proves the reels, the loading, the palettes, the store and the names, and the result is already playable.
2. **Smooth scroll:** replace the per-frame map rewrite with BG2, the windows and HDMA (7.7).

### 7.10 Patches on the select screen, in short

| Address | Now | Becomes |
|---|---|---|
| `$04:969B` | Left/Right only | add Up/Down: start or queue a column scroll |
| `$04:96E5` | palette from `$01:D686` by cursor | the character's palette into `ROW[c]` |
| `$04:97FF` | opening palette from `$01:D672` | by character, into `ROW[c]` |
| `$04:9731`, `$04:974B` | store `cursor × 2 + 2` | `ORA REEL[cursor] << 8` |
| `$04:9812` | status bar entry by cursor | by character |
| `$04:D758` | HUD name from `$01:E5A3` by cursor | by character |
| `$04:9702`, `$04:97BF` | wrap at 4, arrow x by cursor | unchanged |
| screen setup | pack `$012610` | load the 4 group 0 portraits into slots 0–3 (or keep the original pack), and fill the WRAM neighbours |
| per frame | (nothing) | step the scroll, run the load queue, NMI writes of the window, HDMA and `$2110` |

### 7.11 Compared with scrolling left

| | Scroll each portrait down (7) | Scroll left (6) |
|---|---|---|
| What moves | one column | the whole row, and the arrows |
| VRAM tiles | 5 slots, fits `$2000`–`$3FFF` | 6 slots, which don't fit next to BG3 (5 with a later start) |
| Palette rows | 5 of rows 2–7 | 6 |
| BG1 map | unchanged layout | uses screen 1 to the right as a ring |
| Store routine | add the reel position | lookup in `CHAR_OF` |
| New hardware use | BG2, a window, one HDMA channel | BG1 horizontal scroll |
| Two players | serialised scrolls, never on the same column | one shared view, a cursor can go off-screen |
| Seeing everyone | only through Up/Down; needs arrows to hint | by moving across |

## 8. Testing

As with every ROM change in this project, test on copies in Mesen (headless, Lua scripts), never on the original ROM.

1. **Table reads:** run the logging script from this investigation (reads of `$0414`/`$0484`, with the PC) on a patched ROM. For each 4.1 and 4.2 table, play a group 1 character and log the value each helper returns. Compare with the editor's expected values for that character. Any read that still goes to an original bank `$01` address with a group 1 character is a missed site.
2. **Original turtles unchanged:** a run with each of the four turtles on the patched ROM must give the same OAM and WRAM, frame for frame, as the original ROM for the same inputs (stage 1, a fixed sequence of moves).
3. **Select screen, scrolling left:** press Right N + 3 times and Left N + 3 times. After each press, check that the cursor value, `W`, BG1HOFS, the arrow x, CGRAM rows 2–7 and the VRAM tile slots match what the editor predicts. Take screenshots during a scroll to check that no tiles are missing or torn.
4. **Select screen, scrolling down:** on each column, press Down `COUNT[c]` + 1 times and Up as many. After each scroll, check `REEL`, `ROW`, `SLOT`, BG1's map for the column, CGRAM rows 2–6, the VRAM slots and `$0414`/`$00D0` against the editor. During a scroll, take a screenshot every frame: BG2 must appear only inside the column and the portrait's lines, with no leftovers when it ends. Press Up/Down for both players on the same frame to test the queue.
5. **Two players:** both cursors, the skip rule, and the off-screen arrow (scrolling left).
6. **Join and continue:** the in-game picker, with a group 1 character.

## 9. Still to trace

- The sprite palette loader during play (which entry each character's colours come from).
- `$00:C685` and `$00:C22F`: which tables they read with the base + character index.
- What `$82` = 2 or 7 means (every character uses Raphael's walking speed then; probably the surfing stages).
- The scene at `$04:F15B`–`$04:F272`, and `$04:CA2B`/`$04:D06C` (`$01:E167`, `$01:E16F`); possibly the ending.
- `$1FF0` on the select screen (the second set of palette entries).
- Whether `+$14` is ever read 8-bit on a player object (that would drop the group byte).
- The versus and time trial select screens (packs `$01226C` and `$01231F`), and the attract-mode demo, which may set `$00D0`/`$00D2` directly.
- Free WRAM for the new select-screen state, and bank `$7F` room for the decompressed neighbours.
- The game's NMI handler and any BG scroll shadows, to hook the window, HDMA and scroll writes; and which DMA channels the DMA queue (`$00:8CCB`) uses, to pick a free HDMA channel.
- The exact screen lines of the portraits for the HDMA table (rows 10–25 with a vertical scroll of −1 should be lines 81–208).
- Tables read only by code that didn't run in the trace: the scan only finds reads of `$14` through a few addressing modes. Run the trace through every move, both players, all stages, and a continue before patching.

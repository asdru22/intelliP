# Bugs

Each entry: cause found (or hypothesis), fix, and the Claude model that best fits the task. Suggested order is at the bottom.

## Confirmed causes

- [x] **JSON bracket highlighting** `Haiku` (code done, compiles; check in app)
  - `EditorPanel` enables bracket matching and brackets are single-char `SEPARATOR` tokens, but `setPaintMatchedBracketPair` is never called, so only the far bracket is highlighted. Darcula's `bracketMatch` (`0x3B514D` on `0x2B2B2B`) is barely visible.
  - Fix: `area.setPaintMatchedBracketPair(true)` and a stronger `bracketMatch` per palette in `EditorTheme`. Verify in the app.

- [x] **Up on first line does not go to start of line** (and Down on last line to end) `Haiku` (code done; check in app)
  - No custom binding; RSyntaxTextArea's `caret-up` does nothing on line 0.
  - Fix: wrap `caret-up` / `caret-down` and their `selection-` variants in `EditorPanel`: on first/last line move to offset 0 / document end.

- [x] **Replace missing from Find** `Haiku` (code done; check in app)
  - `FindBar` has a replace row, but it only opens with Ctrl+R; nothing in the bar reveals it.
  - Fix: VS Code-style chevron toggle on the left of the bar that shows the replace row; optionally add Ctrl+H as second default `Shortcut` of `KeyAction.REPLACE`.

- [x] **Reveal in File Explorer opens parent folder** `Haiku` (code done; check in app)
  - `DesktopFileManager.reveal` passes `"/select," + target` as one argument; Java quotes it when the path has spaces and explorer no longer parses `/select`.
  - Fix: pass `"/select,"` and the path as separate arguments. If still unreliable, call `SHOpenFolderAndSelectItems` through FFM (like `Win32GameKeyboard` does for user32).

- [x] **Hide button for Vanilla Files** `Haiku` (code done; check in app)
  - `VanillaFilesPanel` toolbar has only Collapse; Console and Git have Hide via `setVisibilityHandlers`.
  - Fix: same Hide button wired to `MainFrame`'s lower slot; add it to `OutlinePanel` too.

- [x] **Cannot copy files with Ctrl+C / Ctrl+V** `Sonnet` (code done, compiles; check in app)
  - `ProjectTreePanel.FilesTransferHandler.canImport` returns false when `!support.isDrop()`, so every clipboard paste is refused (copy already puts the file list on the clipboard).
  - Fix: accept non-drop paste, target = selected folder (or selected file's folder), route to `onCopyRequested` (`ProjectFiles.copy` already picks a free name). Optional: Ctrl+X cut (move on paste), Copy/Paste menu items with `KeyAction`s.

- [x] **Packs do not unregister from misode; option to disable mirroring** `Sonnet` (cleanup, `intellip.misode.mirror-project` and Settings toggle done, tests pass; check in app)
  - `bridge.js` `registerProject` only adds: every opened folder leaves an `intellip-<hash>` project in `misode_projects` and its files in IndexedDB forever. A folder with no packs gives `PackMirror.plan` a null project, so the previous project stays open.
  - Fix: on each mirror drop every other `intellip-*` project from the list and delete its IndexedDB entries (cursor over its root URI). Add `intellip.misode.mirror-project` (default true) plus a Settings toggle; off = skip mirror and remove leftovers.

- [x] **Autocomplete/links missing in advancement rewards; coverage audit always "high" but never complete** `Opus` (done, audits pass)
  - Not reproducible with current code: the cached 26.4 schema has `rewards.recipes[]` → `minecraft:recipe`, completion and links work (earlier reading of the cache was truncated).
  - Real cause of "high coverage, still missing things": `CoverageAuditTest` could not see a lost reference. Values counted as covered when completion offered the learned vanilla string (circular: the schema learned it from that very file), and links skipped every id that is also a registry entry (recipe ids equal item ids, so `rewards.recipes` was never checked).
  - Fix: ids of files or registry entries (`ns:path`) must be offered by a reference, not as a learned string (gap `[only as a learned string, no reference]`); ids that are files and registry entries at once are judged per position (checked where 25+ distinct ids all name files of one kind that does not mirror a registry, like `assets/items` or `blockstates`).
  - It found a real gap at once: atlas `sources[].type` completed only the three types vanilla writes. `GameCodecs.folder` now also takes `new FileToIdConverter("atlases", ".json")` (stand-ins `SpriteSourceList`, `SpriteSources`), so `unstitch` and `filter` complete too. `JsonSchemaCodec.FORMAT` 28 → 29.

- [x] **Selectors: no error for `@s[!predicate=...]`, no completion for predicates** `Opus` (done, tests and audit pass; check in app)
  - Option names now come from the game: `GameArguments.selectorOptions` reads `EntitySelectorOptions.register("name", modifier, …)` and the registry each modifier reads a key of (`Registries.PREDICATE`, `Registries.ENTITY_TYPE`); `SelectorOptions` in `GameKnowledge` (defaults when unreadable; `advancements` names no registry in code, default kind).
  - Unknown option (with "did you mean"), `!` before the key and a key without `=` are errors (unknown only when read from the game). `predicate=` completes and links predicates (and their tags), `type=` adds entity type tags (link), `advancements={` completes advancement ids then `true`/`false`/`{`, ids link.
  - Still open: `nbt=` is not checked with `NbtChecker` against the selector's `type=`.

- [x] **Names the project defines, sound events, time markers** `Opus` (done, tests and audit pass; check in app)
  - New `SymbolKind`s: `TEAM` (`team add` defines, `minecraft:team`, selector `team=`), `BOSSBAR` (`bossbar add`, `execute store … bossbar`), `STOPWATCH` (`stopwatch create`, `execute if stopwatch`), `RANDOM_SEQUENCE`, `ATTRIBUTE_MODIFIER` (`… modifier add` defines), `JIGSAW` (`place jigsaw … <target>`), `SOUND`, `TIME_MARKER`. Collected, completed (creating commands offer only names never created) and linked like objectives.
  - Sound events: `playsound`/`stopsound` complete registry `minecraft:sound_event` plus the project's events; resource packs' `assets/<ns>/sounds.json` keys are their definitions (indexed by `SymbolIndexer`, Ctrl+click from a command goes there).
  - Time markers: `time set`/`time of … set` complete vanilla markers (keys of `time_markers` the schema learned from vanilla timelines) and the project's (keys of its `timeline` files, which define them).
  - Audit gives the project one name of every kind (`probeSymbols`), so a node not wired to the project's names is a gap; `resource_location` gaps are keyed by node name. Command argument nodes with completion: 62.4% → 73.7%.
  - Not done: jigsaw names in project/vanilla structure `.nbt` files are not definitions (only commands' uses complete).

- [x] **Resource pack ids in commands** `Sonnet`/`Opus` (done, tests and audits pass; check in app)
  - `waypoint modify <e> style set <style>` and `posteffect add|remove <targets> <posteffect>`: `ArgumentTypeFactory.ASSET_NAMED_KINDS` maps those `resource_location` nodes by name to `assets/waypoint_style` / `assets/post_effect`. `ParseSource.assets()` (project's resource packs + client jar) feeds completion; `CommandLinks.referenceLink` links asset kinds (`Root.ASSETS`, project first). Audit section 3 checks asset links too.
  - Text component `object` sprite `atlas`: `CodecAligner.nameAssetFolders` lets a plain id field named after a JSON resource pack folder (or its singular: `atlas` → `atlases`) name it; data pack kinds win. `JsonSchemaCodec.FORMAT` 29 → 30.

## Need runtime confirmation

- [ ] **Double click with word wrap selects one visual row, not the whole line** `Sonnet`
  - Probably triple-click (double-click selects a word): `selectLineAction` uses visual row start/end when wrap is on.
  - Fix: caret subclass or mouse handler selecting the logical line (`getLineStartOffset` / `getLineEndOffset`). Confirm which gesture first.

- [ ] **Left click stops working in Blockbench after first click** (noticeable panning/rotating) `Opus`
  - Hypothesis: first press passes because `browserFocused` is false. Later presses reach `BrowserPane.returnFocusOnClick`; if JCEF's forwarded event fails the position check (HiDPI or island insets between `pageBoundsOnScreen` and `getLocationOnScreen`), it calls `browser.setFocus(false)` mid-drag.
  - Step 1: log source, location and page bounds in that handler, drag in Blockbench. Step 2: if confirmed, skip events whose source window is the page's own native window instead of checking by position.

## Feature, not bug

- [ ] **VS Code-like autosave** (duplicate of the autosave item in `todo.md`) `Haiku`
  - Idle-timer save in `EditorPresenter` (VS Code `afterDelay`, ~1 s) behind a setting, reusing the leave/close save path; read-only and image tabs keep their rules.

## Suggested order

1. Quick fixes, each checked in the app: bracket highlighting, caret up/down, replace toggle, reveal, Vanilla Files hide, Ctrl+C/Ctrl+V.
2. misode cleanup and toggle.
3. Word-wrap line selection, Blockbench click (runtime checks).
4. Advancement rewards: audit first, then fix.
5. Selector options (largest: bytecode reading, stand-ins, tests against fallback grammar).
6. Autosave.

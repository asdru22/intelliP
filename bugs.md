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

- [ ] **Packs do not unregister from misode; option to disable mirroring** `Sonnet` (cleanup, `intellip.misode.mirror-project` and Settings toggle done, tests pass; check in app)
  - `bridge.js` `registerProject` only adds: every opened folder leaves an `intellip-<hash>` project in `misode_projects` and its files in IndexedDB forever. A folder with no packs gives `PackMirror.plan` a null project, so the previous project stays open.
  - Fix: on each mirror drop every other `intellip-*` project from the list and delete its IndexedDB entries (cursor over its root URI). Add `intellip.misode.mirror-project` (default true) plus a Settings toggle; off = skip mirror and remove leftovers.

- [ ] **Autocomplete/links missing in advancement rewards** `Opus`
  - Cached 26.4 schema: `rewards.function` and `rewards.loot` carry references, but `rewards.recipes` items have vanilla strings and no reference. `GameCodecsTest` / `CodecSchemaTest` pass with stand-ins, so the reference is lost while aligning with the real jar (likely `CodecAligner` when the position already holds learned strings).
  - Fix: add a check to `LearnedSchemaAuditTest` (every `CodecType.Ref` position has `reference()`), fix the alignment rule, add a rewards case to `CoverageAuditTest`. The audit will list the other "many resource locations".

- [ ] **Selectors: no error for `@s[!predicate=...]`, no completion for predicates** `Opus`
  - `EntityArgument` never validates option keys (game says "Unknown option"); only `type`, `sort`, `gamemode`, `tag`, `scores` complete; `predicate`, `advancements`, `team`, `nbt` get nothing and do not link. `OPTIONS` is a hand-written list, against the "grammar comes from the game" rule.
  - Fix: read option names from `EntitySelectorOptions` registrations (`register("name", …)`) via `GameArguments` (stand-in class under `src/test/java/net/minecraft/**`), current list as fallback. Error on unknown key or `!` before key. Complete and link `predicate=` (kind `minecraft:predicate`), `advancements={id=true}`, `team=`; check `nbt=` with `NbtChecker` using the selector's `type=`.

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

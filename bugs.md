# Bugs

Each entry: cause found (or hypothesis), fix, and the Claude model that best fits the task. Suggested order is at the bottom.

## Need runtime confirmation

- [ ] **Ctrl+click on slot sources does not work** `Opus` (needs the exact line from the user)
  - Not reproducible in the language core with real 26.4: `execute if items entity @s demo:hand *`, `item replace entity @s demo:hand with stone`, slot source `group` `terms` and `contents` `slot_source` in JSON all give `DocumentLink(path = demo/slot_source/hand.json, exists = true)`.
  - So the break is between core and screen, or in a form not probed. Ask for the line and file. Candidates: the scanner not listing the `slot_source/` folder of that pack, project version on bundled grammar, inline form `{…}`, slot name word.
  - Why the audit says everything is fine: it builds everything from vanilla files. Vanilla ships no slot source, so the link gap is allowlisted "by-design: vanilla ships no slot sources". Kinds with no vanilla file are never link-tested. Also the audit tests only the language core: never the presenter, the view, missing-file cases (Create, diagnostics) or UI wiring (brackets, focus, drag and drop). That is why "100%" and real bugs live side by side. Too much hardcoding is the cause only for New Item.
  - Audit fix: put one probe file of every data pack kind and resource pack folder into the audit's project files (like `probeSymbols`), require that each command or JSON position of that kind links to it, and remove the "no vanilla file" allowlist entries. Add a section for missing ids (function → link with `exists = false` plus diagnostic).

- [x] **Cannot drag files between folders in the sidebar** `Sonnet` (not reproducible: logs showed drag, drop and move working. The real gap was no undo: done, `ProjectTreePresenter` undo/redo of tree moves and renames, `KeyAction.TREE_UNDO`/`TREE_REDO`; tests pass, check in app)
  - Transfer handler looks right: `COPY_OR_MOVE`, `canImport` accepts a drop into another folder, `importData` calls `onMoveRequested`, presenter asks and moves. The Ctrl+V change (`5a3eaac`) did not change the drop path.
  - Hypotheses, in order: (1) no drag starts: the `FlatTreeUI` subclass in `HandlelessTree` or the click-toggles-folder listener breaks drag recognition; (2) compact folder rows (`0b76a27`) give `dropTarget` the wrong node or path; (3) the move fails because the file is held open (watcher, editor tab) and the message is easy to miss.
  - Step 1: log in `createTransferable`, `canImport` (target, action, result) and `onMoveRequested`, drag in the app. The first missing log line names the cause.

- [ ] **Double click with word wrap selects one visual row, not the whole line** `Sonnet`
  - Probably triple-click (double-click selects a word): `selectLineAction` uses visual row start/end when wrap is on.
  - Fix: caret subclass or mouse handler selecting the logical line (`getLineStartOffset` / `getLineEndOffset`). Confirm which gesture first.

- [x] **Left click stops working in Blockbench after first click** (noticeable panning/rotating) `Opus` (done: forwarded presses recognized by source, not position; check in app, HiDPI)
  - Confirmed in JCEF source: `CefBrowserWr` dispatches the page's mouse events with the root window as source and native screen coordinates (device pixels), so on a scaled screen they missed `pageBoundsOnScreen` and `setFocus(false)` ran mid-drag.
  - Hypothesis: first press passes because `browserFocused` is false. Later presses reach `BrowserPane.returnFocusOnClick`; if JCEF's forwarded event fails the position check (HiDPI or island insets between `pageBoundsOnScreen` and `getLocationOnScreen`), it calls `browser.setFocus(false)` mid-drag.
  - Step 1: log source, location and page bounds in that handler, drag in Blockbench. Step 2: if confirmed, skip events whose source window is the page's own native window instead of checking by position.

## Feature, not bug

- [ ] **VS Code-like autosave** (duplicate of the autosave item in `todo.md`) `Haiku`
  - Idle-timer save in `EditorPresenter` (VS Code `afterDelay`, ~1 s) behind a setting, reusing the leave/close save path; read-only and image tabs keep their rules.

## Suggested order

1. Bracket highlighting (`getBracketPairs`), check in the app.
2. New Item loot table names from the schema.
3. Missing function: JSON Create link plus diagnostics in functions and JSON (one session, CLAUDE.md rule updated).
4. misode focus plus Blockbench click (one session, runtime checks).
5. Word-wrap line selection.
6. Slot source link: get the user's exact line; audit probe files per kind.
7. Autosave.

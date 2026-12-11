# Bugs

Each entry: cause found (or hypothesis), fix, and the Claude model that best fits the task. Suggested order is at the bottom.

## Confirmed causes

- [x] **JSON bracket highlighting still missing** `Haiku` (done: `McFunctionTokenMaker.getBracketPairs()`; check in app)
  - The previous fix (`setPaintMatchedBracketPair`, stronger `bracketMatch`) could never work. In RSyntaxTextArea 4.x, `RSyntaxUtilities.getMatchingBracketPosition` starts with `doc.getBracketPairs()`, which asks the token maker. `TokenMaker.getBracketPairs()` defaults to `""`. Only `AbstractJFlexCTokenMaker` returns `"{}[]()"`. `McFunctionTokenMaker extends TokenMakerBase` and does not override it, so bracket matching returns at once for every language.
  - Fix: override `getBracketPairs()` in `McFunctionTokenMaker` (`"{}[]()"`; brackets are already single-char `SEPARATOR` tokens in `JsonLexer` and SNBT). Check in the app, JSON and SNBT in functions.

- [x] **New Item writes an old loot table format** `Sonnet` (done: `language/LootTableFormat` from the schema, `GameData.lootTableFormat()`; tests pass)
  - `ItemBoilerplate.lootTable` hard-codes the field names: entry key `"functions"`, function key `"type"`. Vanilla 26.3 and 26.4 loot tables use `"modifier"` for the entry's list (and `"type"` inside it). Before 26.x it is `"functions"` + `"function"`. So the output is wrong in every version: old list key in 26.x, new type key in 1.21.x.
  - This breaks the "game decides, no hand-written tables" rule. Fix: take both names from the version's learned schema (the loot table's `pools[].entries[]` item variant: which key holds the list; that position's `Shape.dispatchKey` for the type key). Pass them to `ItemBoilerplate` (pure) from `NewItemPresenter`. Test with two schema stubs (old and new names).

- [x] **Advancement `rewards.function` to a missing function: no error, no Create** `Sonnet` (done: `DataPackLayout.creatablePath`, used by `JsonLinks` and `CommandLinks` for every function/JSON kind, not only functions; tests pass)
  - Checked against the real 26.4 schema: the link works for an existing function. For a missing one `JsonLinks.linkAt` returns empty: `resources.layout().path(...).filter(this::linksData)` drops it. JSON has no equivalent of the `creatable` branch in `CommandLinks.referenceLink` (which returns `DocumentLink(..., exists = false)` so `MainPresenter.offerToCreate` runs).
  - Fix: same branch in `JsonLinks` for a function kind, not `minecraft:`, not a tag. The diagnostic belongs to the next entry.

- [x] **Missing functions are not errors** (functions and JSON) `Sonnet` (done: `LanguageContext.isMissingDataFile`, error in functions, warning in JSON, tabs re-analyzed on scan; tests pass, check in app)
  - Working as designed, so the design must change. CLAUDE.md says "Parsing and diagnostics never depend on them" and "Data pack references never warned about". `function demo:nope` gives `diag=[]` (checked with real 26.4).
  - The game refuses to load a function that calls a missing function, so in `.mcfunction` it is an error. In JSON (advancement rewards, `CacheableFunction`) the game only logs at run time: warning.
  - Fix: same pattern as the objective weak warning. In `McFunctionLanguageSupport.diagnose` check `analysis.references()` of kind `function` (and function tags) against project + vanilla contents. In `JsonDiagnostics` check reference positions of the function kind. Only once the project is indexed; skip `minecraft:` ids and macro lines. Make sure `setDataPackFiles` re-analyzes open tabs (creating the file must clear the error). Update the two CLAUDE.md lines.
  - Do it together with the previous entry: one session, one shared "is this data pack id present" helper.

- [x] **misode keeps the keyboard** `Opus` (done: `onSetFocus` cancels `FOCUS_SOURCE_NAVIGATION`, press inside the page sets `browserFocused`; tests pass, check in app)
  - `BrowserPane` only handles `onGotFocus` / `onTakeFocus`. It never overrides `CefFocusHandler.onSetFocus`. Every file switch navigates misode to another generator and the mirror may `location.reload()`. With a windowed (non-OSR) browser, Chromium takes the native Win32 focus on navigation. AWT still thinks the editor owns the focus, so typing goes to misode until the user clicks into misode and out again.
  - Second weak point: the hand-back depends on `browserFocused`, set only by `onGotFocus`. If that callback does not come, `returnFocusOnClick` returns early and the editor's own `requestFocus` is a no-op (AWT already thinks it has focus).
  - Fix: override `onSetFocus` and return `true` (cancel) for `FocusSource.FOCUS_SOURCE_NAVIGATION`. Also set `browserFocused` on any press inside the page bounds (the same position check already used), not only on `onGotFocus`. Blockbench shares this code and its click bug points at the same position check: fix both together, check both in the app (HiDPI included).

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

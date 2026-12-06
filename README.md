# intelliP

A JetBrains-style IDE for Minecraft datapacks (and resource packs). Think of it as what the Spyglass VS Code extension does, but as its own desktop app with the IntelliJ look and feel.

It's a Java Swing app: FlatLaf for the Darcula / IntelliJ themes, RSyntaxTextArea for the editor, Spring Boot for wiring things together.

The big advantage from a Java based application: **the language support comes from the game itself**. No hand-written grammar, no language server. intelliP downloads the official server jar for your Minecraft version, runs Mojang's own data generator, and loads the resulting command tree into the real Brigadier parser. It even reads the game's bytecode (without running it) to learn what the reports leave out. So when a new snapshot drops, you get the new commands, registries and JSON fields without waiting for anyone to update a table.

## Release Downloads

https://github.com/asdru22/intelliP/releases either as a jar, or as an executable wizard for Windows.

## Running the source

You need JDK 25. Maven goes through the wrapper, no global `mvn` needed.

```powershell
./mvnw test
./mvnw spring-boot:run
```

Offline, using only the small bundled grammar:

```powershell
./mvnw spring-boot:run "-Dspring-boot.run.arguments=--intellip.minecraft.auto-generate=false"
```

Everything downloaded (server jar, reports, client jar) is cached under `~/.intellip/minecraft/<version>/`. Nothing from Mojang is ever committed or redistributed.

## Credits and disclaimer

intelliP stands on the work of other people, and a few things are worth saying plainly.

**Not an official Minecraft product.** intelliP is not approved by or associated with Mojang or Microsoft. Minecraft is a trademark of Mojang. The server jar and client jar are downloaded from Mojang's official URLs on your machine, checked against their SHA-1, and cached locally. They are never bundled with intelliP or redistributed, and neither are the reports the data generator writes.

**misode and Blockbench.** The embedded generators and model editor are the real, live websites, loaded in an embedded browser. intelliP doesn't copy or ship their code: it only adds a small script that keeps the page in sync with the editor. Huge thanks to:

- [misode](https://github.com/misode/misode.github.io) by Misode, for the data pack generators.
- [Blockbench](https://github.com/JannisX11/blockbench) by JannisX11 and contributors, for the model editor.

intelliP is not affiliated with or endorsed by either project. If something breaks inside the embedded misode or Blockbench, please report it to intelliP first, not to them. misode's own header, credits and ads are left as they are.

**Built with** [Spring Boot](https://spring.io/projects/spring-boot), [FlatLaf](https://github.com/JFormDesigner/FlatLaf), [RSyntaxTextArea and AutoComplete](https://github.com/bobbylight/RSyntaxTextArea), [Brigadier](https://github.com/Mojang/brigadier), [Gson](https://github.com/google/gson), [JOrbis](http://www.jcraft.com/jorbis/) and [JCEF](https://github.com/jcefmaven/jcefmaven) (Chromium, downloaded on first use). Thanks also to [Spyglass](https://github.com/SpyglassMC/Spyglass).

## Features

### Projects

- **New Project** wizard that sets up `datapack/` and optionally `resourcepack/` side by side, with an optional `git init`.
- **Pack formats come from the game**, read from `version.json` inside the server jar, so there is no table to keep updated. It writes the right `pack_format` or `min_format`/`max_format` for the version, and picks singular or plural folder names (`function/` vs `functions/`) to match.
- **Test world links**: the packs get symlinked into a world's `datapacks/` folder and into `resourcepacks/`, and added to `allowed_symlinks.txt`. They are real symlinks because Minecraft refuses junctions. On Windows without Developer Mode, all the links are created in one elevated PowerShell, so you only get a single UAC prompt.
- **Project settings** (`.intellip/project.json`): pick the Minecraft version and the test world per project. The IDE switches grammar when you open the project, tells you when a `pack.mcmeta` format doesn't match the version, and can fix it in one click. You can also link or unlink the test world from there.
- Reopens your last folder and the tabs that were open in it. Recent projects are one click away.
- **Tabs follow the project**: switching to another folder saves and closes the current tabs, then reopens the ones you had open in the new folder.
- **New Item** (Tools menu): give an id, a base item and an English name, and it writes the whole boilerplate for a custom item: a loot table (with `custom_data`, `item_model`, the name and any item modifiers you want), the item definition, the model, a blank 16×16 texture and the lang entry. Item modifiers are written in the form your version expects, and your usual list can be saved as the project default.

### Editor

- **Syntax highlighting from a real parse.** A word is only a command if Brigadier parsed it as one. Tokens (selectors, coordinates, NBT keys, resource locations, macros...) are colored. Errors show up as squiggles instead of red text.
- **Autocompletion** using Brigadier's own algorithm: commands, selectors and their arguments, registries, block states, item components, NBT keys, enum values, slots and more. Each suggestion tells you which argument node produced it. It also completes things from your own project (see below).
- **Diagnostics** for bad commands, warnings for the things the game accepts but ignores (unknown NBT keys, unknown item components, bad text component fields, with "did you mean" hints).
- **Selectors are checked like the game does**: `@a` where only one entity fits, `@e` where only players fit. This also makes ambiguous commands parse right, so `teleport @a ~ ~ ~` is a location and not a player called `~`.
- **Block states** from the game's `blocks.json`: `stone_stairs[facing=` completes the property values and flags typos, in commands and in JSON alike.
- **SNBT and text components** are parsed and checked against the game's own codecs, so `tellraw`, `give ... [custom_name=...]` etc get real validation. Text components also complete key by key, `translate` offers your lang keys plus vanilla's, and a `click_event` command is parsed as a real command (so it links and highlights its references too).
- **Item components** (`give @s diamond[...]`): names complete from the registry, values complete and validate following each component's codec, so `rarity=epik` or `max_stack_size=100` get a warning.
- **Inline values**: arguments that take an id *or* a value (`loot`, `item modify`, `execute if predicate`, `dialog show` ...) accept `{...}` inline and complete it with the same schema as the JSON file would.
- **Entity and block entity NBT** schemas are read out of the game's code, so `summon`, `data modify entity` and `block_state{...}` know which keys exist and what type they are. Keys the game only saves but never reads get flagged too.
- **Macros and mcfunction rules**: highlighted `$` macro lines, `$(name)` placeholders, and macro arguments completed inline.
- **Hyperlinks**: Ctrl+click a function, advancement, loot table, tag, translation key or asset reference and you jump to the file in your project. Link to a function that doesn't exist yet? Ctrl+click offers to create it. Ids hidden inside NBT link too.
- **Tracking across files**: objectives, tags, storages and macro parameters are collected from the whole project (functions *and* JSON text components). They get completed everywhere, Ctrl+click jumps to the definition, Alt+F7 finds usages, and an objective used but never created gets a warning.
- **JSON files** (advancements, recipes, loot tables, tags, worldgen, models, items,... ) get completion, validation, ranges, enum values and references. The schema is learned from the thousands of vanilla files plus the game's codecs, so it's never hand-written. Keys also show things like `since 26.3` or warn when something was removed in a newer version. More on that below.
- **Tabs like JetBrains**: drag to reorder, middle click to close, autosave when you leave a tab, new tabs open next to the active one.
- **Find and replace**: Ctrl+F / Ctrl+R in a file, plus Find in Files (Ctrl+Shift+F) and Go to File (Ctrl+Shift+N) across the project, with regex, wildcards and fuzzy file name matching.
- **Extract Function** (Ctrl+Alt+M): select some lines and move them into a new function, with a call left in their place. A small dialog next to the caret lets you pick the name and folder and edit the commands before they're written. Macro lines forward their `$(name)` arguments to the new function automatically.
- **Reformat File** (Ctrl+Alt+L) for JSON: 2-space indentation, keys and values kept as written, applied as the smallest edit so undo and the caret stay put.
- **Git gutter**: lines changed since the last commit are marked next to the line numbers, like in JetBrains and VS Code.
- Small helpers: pressing Tab on `this` in a function argument fills in the open function's id, and `/name` becomes a sibling function (created if missing).

### JSON, the long version

Mojang ships no JSON schema, so intelliP builds one per version and caches it:

- **Learned from vanilla**: every vanilla data file and resource pack asset gets merged into a shape per kind, and each string is matched against registries and vanilla resources to find out what it refers to.
- **Filled in from codecs**: the game's `RecordCodecBuilder`s, `dispatch` codecs and registrations add everything vanilla never writes: optional fields, every `type` of a dispatching object (`{"type": "minecraft:add"}` in a float provider is the float provider one, at any depth), number ranges from `validate` lambdas, enum names.
- **Resource packs too**: models, item models, blockstates, atlases, equipment, fonts, post effects... read from the client jar, including the client-side "registries" the game keeps in id mappers (item model types, select properties, special renderers). Textures named by convention (equipment layers, particles) are found automatically, and model texture variables (`#layer0`) complete along the `parent` chain.
- **Nice details**: blockstate `variants` keys complete as state strings of the file's block, advancement `requirements` complete the file's own criteria, every `components` object completes every data component (not only those some vanilla file happened to use).
- **Tested against the game**: an audit diagnoses every vanilla file (8000+ for 26.3) and expects zero warnings, and a coverage audit rebuilds vanilla content through completion alone, so a field the IDE can't offer shows up as a failing test.

### Project explorer

- Behaves like VS Code's explorer, kept in two-way sync with the disk (including outside changes).
- **Compact folders** like VS Code: a folder holding just one folder shares its row with it (`data/my_pack/function`). Click a segment to act on that folder.
- Create, rename, delete to trash, drag and drop to move, drop files in from outside.
- Datapack and resourcepack show as separate sections with their own tabs.
- File icons per type, and folder icons per resource kind (chest for loot tables, star for advancements, grid for recipes).
- Namespaces get a creeper icon and a bold name.
- Misspelled folders (`lot_tables`) show in italics, so you notice before the game quietly ignores them. Which folders are valid comes from the active version's data generator, so `functions/` on 1.21+ is flagged too.
- New file names get the right extension from the folder they live in, and `a/b/c.mcfunction` creates the folders on the way.

### Translations

- Open any `assets/<ns>/lang/*.json` and switch to **Table** mode: every key against every language, missing translations highlighted, filter to only missing ones.
- Ctrl+click on a missing cell to add the entry.
- Any `translate` key in a function or JSON file links to its lang entry, and if it doesn't exist yet the IDE offers to add it, from anywhere.

### Sounds

- **`sounds.json` in a structured view**: switch to **Structured** to get a list of events and a form for each one (subtitle, `replace`, and a table of sounds with volume, pitch, weight, stream, preload and attenuation). Edits rewrite only that event in the file, so formatting and undos stay intact.
- **New Sound Event** builder with a live JSON preview, name checks and subtitle suggestions. The subtitle field tells you whether it's translated and adds the translation in one click.
- **Sound picker**: browse your project's `.ogg` files, the file's own events and every vanilla sound event, with a search and a play button to preview them. Vanilla sounds are read from your launcher's installed assets, nothing is downloaded.
- **`.ogg` player**: `.ogg` files open in a tab with a waveform you can click to seek, play/pause (Space), loop, and details like length, channels and Vorbis comments. Stereo files get a hint, since Minecraft only positions mono sounds.

### Git

- **Git tool window** (Alt+9): changed files colored like JetBrains, check the ones you want and **Commit** or **Commit and Push**. Show Diff and Rollback from the context menu, and the last 100 commits with their branches and tags on the right.
- Push, pull, create and check out branches (local and remote) from the toolbar or the branch widget in the status bar. No remote yet? It asks for the URL and adds it as `origin`.
- Initialize a repository from the tool window if the project doesn't have one.
- The project tree colors changed files and the folders above them, and the editor gutter marks changed lines.
- **Releases**: Git → New Release… tags the last commit with your release notes and pushes it. A GitHub Actions workflow (added to new projects, or with Git → Set Up Release Workflow) validates the JSON, zips every pack, and creates a GitHub release with the zips attached.
- Uses your own `git` executable and credential helper, so whatever login works on the command line works here.

### All in one

- **misode generators**, embedded. For any JSON file misode has a generator for, you get **Text | Split | misode** and the two stay in sync. The project is mirrored into misode so its checker and worldgen previews know your own resources. The Chromium engine (~150 MB) is downloaded on first use.
- **Blockbench**, embedded. Resource pack models open in **Text | Split | Blockbench**, with their textures. Model edits flow back to the file, and textures you paint get saved back to the pack. Ctrl+S inside Blockbench saves the IDE's file instead of downloading one.
- **Pixel art editor** for PNGs, inspired by Aseprite:
  - pencil (with pixel-perfect mode), eraser, fill, eyedropper, line, rectangle select, magic wand, move, and mirror X/Y
  - layers, undo history, copy/paste, and a live preview you can zoom and pan
  - resizable side columns that never scroll, so it still fits on a laptop screen
  - images painted elsewhere (say, in Blockbench) reload when you switch back to the tab
  - a color panel with hue ring, RGB / HSV / HSL sliders, hex and shade strip
  - one palette per image, saved palettes you can load (Lospec `.hex`, GIMP `.gpl` and Paint.NET `.txt` supported)
  - sprite sheet slicing: draw slices on a grid and cut them out into separate PNGs
  - layers and palette live in a sidecar file, so the PNG stays a plain PNG
- **Minecraft log console**: a bottom tool window that follows `logs/latest.log` of any launcher. Filter by chat, info, warnings, errors and debug, with a text search. Ids in errors become links to your files, and "on line N" opens the function at that line. It pops open when it notices the game running.
- **Reload from the IDE**: `/reload` and F3+T buttons that type into the running game window for you (Windows), so you reload datapacks and resourcepacks without alt-tabbing. No mod needed, any launcher. It reads your keybinds from `options.txt`, closes open screens first and puts the pause menu back if it had to.
- **Vanilla files** (Alt+2): browse the game's own data pack and resource pack below the project tree, with a filter. Files open read-only, with the same completion, highlighting and links as your own, so Ctrl+click on a vanilla id takes you to the vanilla file.
- **Structure preview**: `.nbt` structure files open in a 3D view rendered with the actual block models and textures (your resource packs first, then vanilla). Turn, pan and zoom, switch palettes, cut away layers from the top, and hover a block to see its state, position and loot table or jigsaw fields.

### Look and feel and settings

- Darcula by default, IntelliJ light and dark also available.
- Settings tab (Ctrl+Alt+S) with appearance, tree indent, soft wrap and a full **Keymap** page. Every action can be rebound, conflicts are flagged, and changes apply at once.
- Settings live in `~/.intellip/settings.json`.

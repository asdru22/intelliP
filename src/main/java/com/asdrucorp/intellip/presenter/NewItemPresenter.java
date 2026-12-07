package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.lang.LangDocument;
import com.asdrucorp.intellip.pixelart.PixelArtFiles;
import com.asdrucorp.intellip.pixelart.Pixels;
import com.asdrucorp.intellip.pixelart.PngCodec;
import com.asdrucorp.intellip.project.ItemBoilerplate;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Drives the New Item dialog (Tools → New Item…): asks for the item's id, the vanilla item it is made of and its
 * default name, shows the files that will be written and writes them ({@link ItemBoilerplate}): loot table in the data
 * pack, item model definition, model and blank texture in the resource pack, name in its {@code en_us.json}.
 *
 * <p>All state is touched on the UI thread. Files are small and written right away.
 */
@Component
public class NewItemPresenter implements NewItemView.Listener {

    private static final Logger log = LoggerFactory.getLogger(NewItemPresenter.class);
    static final String DEFAULT_BASE_ITEM = "minecraft:poisonous_potato";

    /** The rest of the IDE: the open project, its packs and the editor's open documents. */
    public interface Host {
        /** The open project's folder, for showing paths; empty when none is open. */
        Optional<Path> projectRoot();

        /** The {@code data/} folder new data pack files go to; empty when the project has no data pack. */
        Optional<Path> dataFolder();

        /** The project's resource packs (folders holding {@code assets/}), first one first. */
        List<Path> resourcePacks();

        /** The active version's language: its items and data pack layout. */
        LanguageSupport language();

        /** The text of {@code file}'s editor tab, or empty if no tab has it open. */
        Optional<String> text(Path file);

        /** Replaces the text of {@code file}'s tab as the smallest edit and saves it; false if no tab has it open. */
        boolean replaceText(Path file, String text);

        /** The loot functions the project applies to new items by default (saved in its settings). */
        List<JsonElement> defaultModifiers();

        /** Saves the loot functions new items get by default. */
        void saveDefaultModifiers(List<JsonElement> functions) throws IOException;

        /** The item's files were written. */
        void created(ItemBoilerplate item, ItemBoilerplate.Files files);
    }

    private final PngCodec png;

    private NewItemView view;
    private Host host;
    private NewItemView.Form form;
    /** The name last filled in from the id: the name follows the id until the user types one of their own. */
    private String suggestedName = "";
    private Set<String> items = Set.of();

    @Autowired
    public NewItemPresenter(PixelArtFiles pixelArt) {
        this(pixelArt.codec());
    }

    NewItemPresenter(PngCodec png) {
        this.png = png;
    }

    /** Binds a fresh dialog and opens it. Must be called on the UI thread. */
    public void attach(NewItemView view, Host host) {
        this.view = view;
        this.host = host;
        view.setListener(this);
        List<String> registry = host.language().registryEntries("minecraft:item");
        items = new HashSet<>(registry);
        view.setBaseItems(registry);
        view.setModifiers(knownModifiers());
        form = new NewItemView.Form(defaultNamespace().map(ns -> ns + ":").orElse(""), DEFAULT_BASE_ITEM, "",
                ItemBoilerplate.modifiersText(host.defaultModifiers()));
        suggestedName = "";
        view.setForm(form);
        refresh();
        view.open();
    }

    @Override
    public void onFormChanged(NewItemView.Form changed) {
        String name = changed.translation();
        if (name.equals(suggestedName)) {
            suggestedName = suggestName(changed.id());
            if (!suggestedName.equals(name)) {
                changed = new NewItemView.Form(changed.id(), changed.baseItem(), suggestedName, changed.modifiers());
                view.setForm(changed);
            }
        }
        form = changed;
        refresh();
    }

    /**
     * Appends the item modifier {@code id} to the modifiers, written as this version reads it: its id in 26.x (entry
     * functions are holders), a {@code minecraft:reference} function where that type is still registered.
     */
    @Override
    public void onModifierChosen(String id) {
        JsonElement function;
        if (host.language().registryEntries("minecraft:loot_function_type").contains("minecraft:reference")) {
            JsonObject reference = new JsonObject();
            reference.addProperty("function", "minecraft:reference");
            reference.addProperty("name", id);
            function = reference;
        } else {
            function = new JsonPrimitive(id);
        }
        String text = form.modifiers().strip();
        String added = ItemBoilerplate.modifiersText(List.of(function));
        String modifiers = text.isEmpty() ? added : text + ",\n" + added;
        form = new NewItemView.Form(form.id(), form.baseItem(), form.translation(), modifiers);
        view.setForm(form);
        refresh();
    }

    @Override
    public void onCreateRequested() {
        Plan plan = plan();
        if (plan.problem() != null) {
            view.setValidationMessage(plan.problem());
            view.setCreateEnabled(false);
            return;
        }
        String problem = write(plan.item(), plan.files());
        if (problem != null) {
            view.setValidationMessage(problem);
            return;
        }
        if (!plan.item().modifiers().equals(host.defaultModifiers())) {
            try {
                host.saveDefaultModifiers(plan.item().modifiers());
            } catch (IOException e) {
                log.warn("Cannot save the default item modifiers", e);
            }
        }
        view.close();
        host.created(plan.item(), plan.files());
    }

    @Override
    public void onCancelRequested() {
        view.close();
    }

    /** What the form would create, or why it cannot. */
    record Plan(ItemBoilerplate item, ItemBoilerplate.Files files, String problem) {
    }

    Plan plan() {
        Optional<Path> data = host.dataFolder();
        if (data.isEmpty()) {
            return new Plan(null, null, "The project has no data pack to create the item in");
        }
        Optional<String> idProblem = ItemBoilerplate.idProblem(form.id().trim());
        if (idProblem.isPresent()) {
            return new Plan(null, null, idProblem.get());
        }
        if (form.baseItem().isBlank()) {
            return new Plan(null, null, "Enter the vanilla item it is made of, e.g. " + DEFAULT_BASE_ITEM);
        }
        String base = ItemBoilerplate.normalize(form.baseItem());
        if (!items.isEmpty() && !items.contains(base)) {
            return new Plan(null, null, base + " is not an item of this Minecraft version");
        }
        if (form.translation().isBlank()) {
            return new Plan(null, null, "Enter the item's name");
        }
        ItemBoilerplate.Modifiers modifiers = ItemBoilerplate.parseModifiers(form.modifiers());
        if (modifiers.problem() != null) {
            return new Plan(null, null, modifiers.problem());
        }
        ItemBoilerplate item = ItemBoilerplate.of(form.id().trim(), base, form.translation().trim(),
                modifiers.functions());
        ItemBoilerplate.Files files = item.files(data.get(), assetsFor(item.namespace()),
                host.language().dataPackLayout());
        for (Path file : files.created()) {
            if (Files.exists(file)) {
                return new Plan(item, files, shown(file) + " already exists");
            }
        }
        if (files.lang() != null) {
            try {
                if (!LangDocument.parse(read(files.lang())).valid()) {
                    return new Plan(item, files, shown(files.lang()) + " has JSON errors: fix them first");
                }
            } catch (IOException e) {
                return new Plan(item, files, "Cannot read " + shown(files.lang()) + ": " + e.getMessage());
            }
        }
        return new Plan(item, files, null);
    }

    private void refresh() {
        Plan plan = plan();
        List<String> lines = new ArrayList<>();
        if (plan.files() != null) {
            for (Path file : plan.files().created()) {
                lines.add(shown(file));
            }
            if (plan.files().lang() != null) {
                lines.add(shown(plan.files().lang()) + "  (" + plan.item().translationKey() + ")");
            } else {
                lines.add("No resource pack: only the loot table is created");
            }
        }
        view.setFiles(lines);
        view.setValidationMessage(plan.problem());
        view.setCreateEnabled(plan.problem() == null);
    }

    /** Writes every file of {@code item}; returns what went wrong, or null. */
    private String write(ItemBoilerplate item, ItemBoilerplate.Files files) {
        Path current = files.lootTable();
        try {
            writeText(files.lootTable(), item.lootTable());
            if (files.itemDefinition() != null) {
                current = files.itemDefinition();
                writeText(files.itemDefinition(), item.itemDefinition());
                current = files.model();
                writeText(files.model(), item.model());
                current = files.texture();
                Files.createDirectories(files.texture().getParent());
                Files.write(files.texture(),
                        png.encode(new Pixels(ItemBoilerplate.TEXTURE_SIZE, ItemBoilerplate.TEXTURE_SIZE)));
                current = files.lang();
                String changed = LangDocument.parse(read(files.lang())).with(item.translationKey(), item.name());
                if (!host.replaceText(files.lang(), changed)) {
                    writeText(files.lang(), changed);
                }
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot write {}", current, e);
            return "Cannot write " + shown(current) + ": " + e.getMessage();
        }
        return null;
    }

    private static void writeText(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private String read(Path file) throws IOException {
        Optional<String> open = host.text(file);
        if (open.isPresent()) {
            return open.get();
        }
        return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n") : "";
    }

    /** The {@code assets/} folder of the resource pack that has {@code namespace}, else of the first one, else null. */
    private Path assetsFor(String namespace) {
        List<Path> packs = host.resourcePacks();
        return packs.stream().map(pack -> pack.resolve("assets"))
                .filter(assets -> Files.isDirectory(assets.resolve(namespace))).findFirst()
                .or(() -> packs.stream().findFirst().map(pack -> pack.resolve("assets"))).orElse(null);
    }

    /**
     * The item modifiers of the project's data pack (every {@code .json} below a namespace's item modifier folder) and
     * of the game, as ids.
     */
    private List<String> knownModifiers() {
        Set<String> ids = new TreeSet<>();
        String folder = host.language().dataPackLayout().kind("minecraft:item_modifier").folder();
        Optional<Path> data = host.dataFolder();
        if (folder != null && data.isPresent() && Files.isDirectory(data.get())) {
            try (Stream<Path> namespaces = Files.list(data.get())) {
                for (Path namespace : namespaces.filter(Files::isDirectory).toList()) {
                    Path root = namespace.resolve(folder);
                    if (!Files.isDirectory(root)) {
                        continue;
                    }
                    try (Stream<Path> files = Files.walk(root)) {
                        files.filter(file -> file.getFileName().toString().endsWith(".json")).forEach(file -> {
                            String path = root.relativize(file).toString().replace('\\', '/');
                            ids.add(namespace.getFileName() + ":" + path.substring(0, path.length() - ".json".length()));
                        });
                    }
                }
            } catch (IOException e) {
                log.debug("Cannot list the item modifiers of {}", data.get(), e);
            }
        }
        List<String> result = new ArrayList<>(ids);
        result.addAll(host.language().registryEntries("minecraft:item_modifier"));
        return result;
    }

    /** The first namespace of the data pack other than {@code minecraft}, to start the id with. */
    private Optional<String> defaultNamespace() {
        Optional<Path> data = host.dataFolder();
        if (data.isEmpty() || !Files.isDirectory(data.get())) {
            return Optional.empty();
        }
        try (Stream<Path> namespaces = Files.list(data.get())) {
            return namespaces.filter(Files::isDirectory).map(folder -> folder.getFileName().toString())
                    .filter(name -> !name.equals("minecraft")).sorted().findFirst();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** "Ruby Sword" for {@code my_pack:tools/ruby_sword}; empty until the id has a name. */
    private static String suggestName(String id) {
        String path = id.substring(id.indexOf(':') + 1).trim();
        return path.isEmpty() ? "" : LangDocument.suggestValue(path.replace('/', '.'));
    }

    private String shown(Path file) {
        Optional<Path> root = host.projectRoot();
        String text = root.isPresent() && file.startsWith(root.get()) ? root.get().relativize(file).toString()
                : file.toString();
        return text.replace('\\', '/');
    }
}

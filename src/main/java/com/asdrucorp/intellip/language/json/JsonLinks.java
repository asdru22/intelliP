package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.LanguageContext;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.component.ComponentReferences;
import com.asdrucorp.intellip.language.json.JsonNode.ArrayNode;
import com.asdrucorp.intellip.language.json.JsonNode.Member;
import com.asdrucorp.intellip.language.json.JsonNode.ObjectNode;
import com.asdrucorp.intellip.language.json.JsonNode.StringNode;
import com.asdrucorp.intellip.language.json.JsonShapeResolver.Step;
import com.asdrucorp.intellip.language.symbol.SymbolUse;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.asdrucorp.intellip.language.json.JsonShapeResolver.fields;
import static com.asdrucorp.intellip.language.json.JsonShapeResolver.items;

/**
 * What the strings of a JSON file point at: data pack and resource pack files (the project's first, else vanilla's),
 * translation keys, and the objectives, storages and click commands of text components, which are also the file's
 * {@link SymbolUse}s.
 */
final class JsonLinks {

    private final JsonShapeResolver shapes;
    private final JsonResources json;
    private final DataResources resources;
    private final DataPackContents project;
    private final DataPackContents assets;
    private final JsonAssetFolders folders;
    private final LanguageSupport commands;
    private final JsonDocumentCache documents;

    /**
     * @param context  links only point at files the IDE can open: the project's data and resource packs, else vanilla's
     * @param commands reads a click event's command like a function line
     */
    JsonLinks(JsonShapeResolver shapes, LanguageContext context, JsonAssetFolders folders, LanguageSupport commands,
              JsonDocumentCache documents) {
        this.shapes = shapes;
        this.json = context.json();
        this.resources = context.resources();
        this.project = context.project();
        this.assets = context.assets();
        this.folders = folders;
        this.commands = commands;
        this.documents = documents;
    }

    Optional<DocumentLink> linkAt(String text, int offset) {
        JsonDocument document = documents.parse(text);
        List<Step> path = new ArrayList<>();
        StringNode string = document.root() == null ? null : stringAt(document.root(), offset, path);
        if (string == null) {
            return Optional.empty();
        }
        Optional<DocumentLink> inText = textLinkAt(document, offset);
        if (inText.isPresent()) {
            return inText;
        }
        // A text component's translation key: {"translate": "item.demo.wand"}, anywhere a text component goes.
        if (!path.isEmpty() && "translate".equals(path.getLast().key()) && !string.value().isBlank()) {
            return Optional.of(DocumentLink.translation(string.start(), string.end(), string.value()));
        }
        List<Shape> at = shapes.shapesAt(path, false);
        // a data pack file the value names but nobody has written yet: still a link, which offers to create it
        Optional<DocumentLink> missing = Optional.empty();
        for (Shape shape : at) {
            Reference reference = shape.reference;
            if (reference == null) {
                continue;
            }
            String assetFolder = AssetKinds.folder(reference.id());
            if (assetFolder != null && assetFolder.contains("{")) {
                assetFolder = JsonAssetFolders.filledIn(assetFolder, path);
                if (assetFolder == null) {
                    continue;
                }
            }
            if (assetFolder != null && !string.value().startsWith("#")) {
                String normalized = RegistryData.normalize(string.value());
                Optional<String> asset = AssetKinds.qualified(assetFolder)
                        ? Optional.of(normalized.replaceFirst(":", "/")).filter(this::linksAsset)
                        : reference.extension()
                        ? Optional.of(normalized.replaceFirst(":", "/" + assetFolder + "/")).filter(this::linksAsset)
                        : linkedAsset(assetFolder, normalized);
                if (asset.isPresent()) {
                    return Optional.of(new DocumentLink(string.start(), string.end(), string.value(), asset.get(),
                            DocumentLink.Root.ASSETS));
                }
                continue;
            }
            String written = reference.tagIds() && !string.value().startsWith("#") ? "#" + string.value() : string.value();
            Optional<String> target = resources.layout().path(written, reference.id()).filter(this::linksData);
            if (target.isPresent()) {
                return Optional.of(new DocumentLink(string.start(), string.end(), string.value(), target.get()));
            }
            if (missing.isEmpty()) {
                missing = resources.layout().creatablePath(written, reference.id()).map(file -> new DocumentLink(
                        string.start(), string.end(), string.value(), file, DocumentLink.Root.DATA, false));
            }
        }
        String id = RegistryData.normalize(string.value());
        int colon = id.indexOf(':');
        if (!folders.namedAt(at) || colon == id.length() - 1 || string.value().startsWith("#")) {
            return missing;
        }
        // the folders the keys around the value suggest, innermost first: the first that has the file wins
        // ("particle" would be the particles folder, but in a model's "textures" it names a texture)
        for (AssetNames.Folder folder : folders.around(path)) {
            String asset = id.substring(0, colon) + "/" + folder.name() + "/" + id.substring(colon + 1)
                    + folder.extension();
            if (linksAsset(asset)) {
                return Optional.of(new DocumentLink(string.start(), string.end(), string.value(), asset,
                        DocumentLink.Root.ASSETS));
            }
        }
        return missing;
    }

    /**
     * The link at {@code offset} of SNBT written inline ({@code {type:"loot_table", value:"demo:chest"}}), like a JSON
     * file's at the same position; offsets of {@code snbt}.
     */
    Optional<DocumentLink> linkAtSnbt(String snbt, int offset) {
        SnbtAsJson converted = SnbtAsJson.of(snbt);
        int[] back = converted.back();
        int at = -1;
        for (int i = 0; i < converted.text().length(); i++) {
            if (back[i] == offset) {
                at = i;
                break;
            }
            if (back[i] > offset) {
                at = Math.max(0, i - 1);
                break;
            }
        }
        if (at < 0) {
            return Optional.empty();
        }
        return linkAt(converted.text(), at).map(link -> new DocumentLink(back[link.start()],
                link.end() > link.start() ? back[link.end() - 1] + 1 : back[link.start()], link.target(), link.path(),
                link.root(), link.exists()));
    }

    /**
     * Whether a link may point at the data file {@code dataPath}: one of the project's, else one of the vanilla data pack
     * (opened read-only from the game's jar).
     */
    private boolean linksData(String dataPath) {
        return project.contains(dataPath) || resources.contents().contains(dataPath);
    }

    /** Whether a link may point at the resource pack file {@code assetPath}: the project's, else the client jar's. */
    private boolean linksAsset(String assetPath) {
        return assets.contains(assetPath) || json.vanillaAssets().contains(assetPath);
    }

    /** The file {@code id} names in {@code folder} of the project's resource packs, else of the client jar. */
    private Optional<String> linkedAsset(String folder, String id) {
        Optional<String> own = assets.file(folder, id);
        return own.isPresent() ? own : json.vanillaAssets().file(folder, id);
    }

    /** The string value (not a key) covering {@code offset}, filling {@code path} with the steps to it. */
    private static StringNode stringAt(JsonNode node, int offset, List<Step> path) {
        switch (node) {
            case ObjectNode object -> {
                for (Member member : object.members()) {
                    JsonNode value = member.value();
                    if (value != null && offset >= value.start() && offset < value.end()) {
                        path.add(new Step(object, member.key().value()));
                        return stringAt(value, offset, path);
                    }
                }
                return null;
            }
            case ArrayNode array -> {
                for (JsonNode item : array.items()) {
                    if (offset >= item.start() && offset < item.end()) {
                        path.add(new Step(array, null));
                        return stringAt(item, offset, path);
                    }
                }
                return null;
            }
            case StringNode string -> {
                return string.quoted() ? string : null;
            }
            default -> {
                return null;
            }
        }
    }

    // ---- text components: objectives, storages, click commands ----

    /** A string of a text component that names something in the project ({@code objective}) or is a command. */
    private record TextString(String key, StringNode string) {

        /** Where the value is inside the quotes, when it is written without escapes; else -1. */
        int valueStart() {
            return string.quoted() && string.end() - string.start() - 2 == string.value().length() ? string.start() + 1 : -1;
        }
    }

    /** The objectives and storages the text components of {@code text} name, and what their click commands name. */
    List<SymbolUse> symbols(String text) {
        List<SymbolUse> uses = new ArrayList<>();
        if (!ComponentReferences.mayName(text)) {
            return uses;
        }
        for (TextString found : textStrings(documents.parse(text))) {
            int start = found.valueStart();
            if (start < 0) {
                continue;
            }
            String value = found.string().value();
            SymbolUse use = ComponentReferences.symbolUse(found.key(), value, start, start + value.length());
            if (use != null) {
                uses.add(use);
            } else if (ComponentReferences.COMMAND.equals(found.key()) && value.indexOf('\n') < 0) {
                commands.symbols(value).forEach(nested -> uses.add(nested.shift(start)));
            }
        }
        return uses;
    }

    /** A link inside a text component's string: an objective or storage, or what its click command names. */
    private Optional<DocumentLink> textLinkAt(JsonDocument document, int offset) {
        for (TextString found : textStrings(document)) {
            StringNode string = found.string();
            int start = found.valueStart();
            if (start < 0 || offset < start || offset >= string.end() - 1) {
                continue;
            }
            String value = string.value();
            SymbolUse use = ComponentReferences.symbolUse(found.key(), value, start, start + value.length());
            if (use != null) {
                return Optional.of(DocumentLink.symbol(use.start(), use.end(), use.key(), false));
            }
            if (ComponentReferences.COMMAND.equals(found.key()) && value.indexOf('\n') < 0) {
                return commands.linkAt(value, offset - start).map(link -> link.shift(start));
            }
        }
        return Optional.empty();
    }

    private List<TextString> textStrings(JsonDocument document) {
        List<TextString> found = new ArrayList<>();
        if (document.root() != null) {
            textStrings(document.root(), shapes.rootShapes(), false, null, found, 0);
        }
        return found;
    }

    private void textStrings(JsonNode node, List<Shape> at, boolean inText, String key, List<TextString> found,
                             int depth) {
        if (depth > 64) {
            return;
        }
        boolean text = inText || at.stream().anyMatch(JsonShapeResolver::isText);
        switch (node) {
            case ObjectNode object -> {
                List<Shape> objects = shapes.objectShapes(at, object, false);
                for (Member member : object.members()) {
                    String name = member.key().value();
                    textStrings(member.value(), fields(objects, name), text, name, found, depth + 1);
                }
            }
            case ArrayNode array -> array.items().forEach(item -> textStrings(item, items(at), text, key, found,
                    depth + 1));
            case StringNode string -> {
                if (text && key != null && (ComponentReferences.namedSymbol(key) != null
                        || ComponentReferences.COMMAND.equals(key))) {
                    found.add(new TextString(key, string));
                }
            }
            default -> {
            }
        }
    }
}

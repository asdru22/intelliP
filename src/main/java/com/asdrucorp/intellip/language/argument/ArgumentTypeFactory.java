package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.BlockStates;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.GameKnowledge;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.component.ComponentChecker;
import com.asdrucorp.intellip.language.component.ComponentInfo;
import com.asdrucorp.intellip.language.nbt.NbtChecker;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Maps a {@code commands.json} parser id plus its {@code properties} to a Brigadier {@link ArgumentType}.
 * Unknown parsers become a {@link GreedyTokenArgument}; they never fail.
 *
 * <p>Arguments that refer to data pack resources get the resource kind to suggest from (see
 * {@link DataPackLayout}). Most say it themselves: resource parsers carry a {@code registry} property, and
 * {@code function}, {@code loot_table}, {@code loot_predicate}, {@code loot_modifier} and {@code dialog} name it in the
 * parser id. Before 1.20.5 the game used a plain {@code resource_location} with a server-side suggestion provider
 * that the report does not record; for those, the argument's name in the tree decides ({@link #LEGACY_NAMED_KINDS}).
 *
 * <p>What a parser accepts comes from the game when the IDE could read its server jar ({@link GameArgumentInfo}): the
 * words it suggests (slot names, team colors, scoreboard display slots, enum values …) and the registry it reads ids of
 * ({@code loot_table}, {@code feature}, {@code slot_source} …). The lists written here are only the defaults for the
 * bundled grammar and jars the IDE cannot read. A parser the IDE has no case for but the game describes still gets its
 * suggestions and links; one nobody describes reads as a {@link GreedyTokenArgument}.
 */
public final class ArgumentTypeFactory {

    private static final List<String> COLORS = List.of(
            "aqua", "black", "blue", "dark_aqua", "dark_blue", "dark_gray", "dark_green", "dark_purple",
            "dark_red", "gold", "gray", "green", "light_purple", "red", "reset", "white", "yellow");
    private static final List<String> SWIZZLE_ALL = List.of(
            "x", "y", "z", "xy", "yx", "xz", "zx", "yz", "zy", "xyz", "xzy", "yxz", "yzx", "zxy", "zyx");
    private static final String NUMBER = "-?\\d+(\\.\\d+)?";
    private static final String INT = "-?\\d+";

    /**
     * Resource kinds of {@code minecraft:resource_location} arguments by their name in the command tree, for the
     * versions where advancements, recipes, loot tables, predicates and item modifiers had no dedicated parser or
     * registry property ({@code advancement grant <targets> only <advancement>}, {@code place template <template>}).
     */
    private static final Map<String, String> LEGACY_NAMED_KINDS = Map.of(
            "advancement", "minecraft:advancement",
            "recipe", "minecraft:recipe",
            "loot_table", "minecraft:loot_table",
            "predicate", "minecraft:predicate",
            "modifier", "minecraft:item_modifier",
            "template", DataPackLayout.STRUCTURE,
            "function", DataPackLayout.FUNCTION);

    /**
     * Registries whose entries {@code minecraft:resource_location} arguments of that name are, where the game names no
     * registry: {@code playsound <sound>} and {@code stopsound … <sound>} suggest the sound events the client knows
     * ({@code SuggestionProviders.AVAILABLE_SOUNDS}, a suggestion provider {@code commands.json} does not record). Any id
     * is accepted, as resource packs add sound events; the project's own come from its {@code sounds.json} files
     * (symbols).
     */
    private static final Map<String, String> NAMED_REGISTRIES = Map.of("sound", "minecraft:sound_event");

    /**
     * Resource pack folders whose files {@code minecraft:resource_location} arguments of that name are: the game names
     * neither a registry nor a parser for them, as the client reads these files ({@code waypoint modify … style set
     * <style>} names {@code assets/<ns>/waypoint_style/<style>.json}, {@code posteffect add <targets> <posteffect>}
     * {@code assets/<ns>/post_effect/<posteffect>.json}). Any id is accepted: completed and linked from the project's
     * resource packs, then the client jar.
     */
    private static final Map<String, String> ASSET_NAMED_KINDS = Map.of(
            "style", "assets/waypoint_style",
            "posteffect", "assets/post_effect");

    private final RegistryData registries;
    private final Map<String, GameArgumentInfo> game;
    private final BlockStates blocks;
    private final ComponentChecker components;
    private final ComponentInfo componentInfo;
    private final NbtChecker nbt;
    private final SelectorOptions selectorOptions;

    /**
     * @param game what the IDE learned from the version: its registries, what the game's code says about each parser
     *             ({@link GameKnowledge#arguments}), block states, text components and entity NBT. Each part left empty
     *             turns off what it feeds (block {@code [states]}, {@code component} checks, SNBT and NBT paths).
     */
    public ArgumentTypeFactory(GameKnowledge game) {
        this.registries = game.registries();
        this.game = game.arguments();
        this.blocks = game.blocks();
        this.components = new ComponentChecker(game.components());
        this.componentInfo = game.components();
        this.nbt = game.nbt().isEmpty() ? null : new NbtChecker(game.nbt(), this.components);
        this.selectorOptions = game.selectorOptions();
    }

    public boolean isKnown(ArgumentType<?> type) {
        return !(type instanceof GreedyTokenArgument);
    }

    /**
     * @param name       the argument's name in the command tree, e.g. {@code targets} or {@code advancement}
     * @param parser     the parser id, e.g. {@code minecraft:entity}
     * @param properties the parser's properties, may be null
     */
    public ArgumentType<?> create(String name, String parser, JsonObject properties) {
        JsonObject props = properties == null ? new JsonObject() : properties;
        String registry = stringProp(props, "registry", "");
        GameArgumentInfo info = game.get(parser);
        return switch (parser) {
            // Brigadier's own types
            case "brigadier:bool" -> BoolArgumentType.bool();
            case "brigadier:integer" -> IntegerArgumentType.integer(
                    intProp(props, "min", Integer.MIN_VALUE), intProp(props, "max", Integer.MAX_VALUE));
            case "brigadier:long" -> LongArgumentType.longArg(
                    props.has("min") ? props.get("min").getAsLong() : Long.MIN_VALUE,
                    props.has("max") ? props.get("max").getAsLong() : Long.MAX_VALUE);
            case "brigadier:float" -> FloatArgumentType.floatArg(
                    props.has("min") ? props.get("min").getAsFloat() : -Float.MAX_VALUE,
                    props.has("max") ? props.get("max").getAsFloat() : Float.MAX_VALUE);
            case "brigadier:double" -> DoubleArgumentType.doubleArg(
                    props.has("min") ? props.get("min").getAsDouble() : -Double.MAX_VALUE,
                    props.has("max") ? props.get("max").getAsDouble() : Double.MAX_VALUE);
            case "brigadier:string" -> switch (stringProp(props, "type", "word")) {
                case "greedy" -> StringArgumentType.greedyString();
                case "phrase" -> StringArgumentType.string();
                default -> StringArgumentType.word();
            };

            // Entities
            // before 26.4 {"amount": "single", "type": "players"}; 26.4+ {"single_result": true, "players_only": true}
            // and, for score holders, {"multiple": false}
            case "minecraft:entity" -> EntityArgument.entity(
                    "single".equals(stringProp(props, "amount", "")) || boolProp(props, "single_result", false),
                    "players".equals(stringProp(props, "type", "")) || boolProp(props, "players_only", false),
                    registries.entries("minecraft:entity_type"), selectorOptions);
            case "minecraft:game_profile" -> EntityArgument.gameProfile(registries.entries("minecraft:entity_type"),
                    selectorOptions);
            case "minecraft:score_holder" -> EntityArgument.scoreHolder(
                    "single".equals(stringProp(props, "amount", "")) || !boolProp(props, "multiple", true),
                    registries.entries("minecraft:entity_type"), selectorOptions);

            // Coordinates
            case "minecraft:block_pos" -> new CoordinatesArgument(3, true, true);
            case "minecraft:vec3" -> new CoordinatesArgument(3, true, false);
            case "minecraft:vec2", "minecraft:rotation" -> new CoordinatesArgument(2, false, false);
            case "minecraft:column_pos" -> new CoordinatesArgument(2, false, true);
            case "minecraft:angle" -> WordArgument.matching(TokenKind.COORDINATE, "an angle", "~?(" + NUMBER + ")?", List.of("~"));

            // Resource locations
            case "minecraft:resource", "minecraft:resource_key" ->
                    ResourceArgument.id(false, registries.entries(registry), registryKind(registry));
            case "minecraft:resource_or_tag", "minecraft:resource_or_tag_key", "minecraft:resource_selector" ->
                    ResourceArgument.id(true, registries.entries(registry), registryKind(registry));
            case "minecraft:resource_location" -> NAMED_REGISTRIES.containsKey(name)
                    ? ResourceArgument.id(false, registries.entries(NAMED_REGISTRIES.get(name)), null)
                    : ResourceArgument.id(false, List.of(),
                    ASSET_NAMED_KINDS.getOrDefault(name, LEGACY_NAMED_KINDS.get(name)));
            case "minecraft:loot_table" -> idOrInline(parser, info, "minecraft:loot_table");
            case "minecraft:loot_predicate" -> idOrInline(parser, info, "minecraft:predicate");
            case "minecraft:loot_modifier" -> idOrInline(parser, info, "minecraft:item_modifier");
            case "minecraft:dialog" -> idOrInline(parser, info, "minecraft:dialog");
            case "minecraft:function" -> ResourceArgument.id(true, List.of(), DataPackLayout.FUNCTION);
            case "minecraft:dimension" -> ResourceArgument.id(false, DataResources.BUILT_IN_DIMENSIONS, "minecraft:dimension");
            case "minecraft:entity_summon" ->
                    ResourceArgument.id(false, registries.entries(NbtTargets.ENTITY_TYPE), NbtTargets.ENTITY_TYPE);
            case "minecraft:mob_effect" -> ResourceArgument.id(false, registries.entries("minecraft:mob_effect"));
            case "minecraft:item_stack" -> ResourceArgument.item(false, registries.entries("minecraft:item"), null,
                    componentNames(false), componentInfo.items(), components).withRegistries(registries::entries);
            case "minecraft:item_predicate" -> ResourceArgument.item(true, registries.entries("minecraft:item"),
                    "minecraft:item", componentNames(true), componentInfo.items(), components)
                    .withRegistries(registries::entries);
            case "minecraft:block_state" ->
                    ResourceArgument.withData(false, false, true, true, registries.entries("minecraft:block"), null, blocks, nbt)
                    .withRegistries(registries::entries);
            case "minecraft:block_predicate" -> ResourceArgument.withData(true, false, true, true,
                    registries.entries("minecraft:block"), "minecraft:block", blocks, nbt)
                    .withRegistries(registries::entries);
            case "minecraft:particle" ->
                    ResourceArgument.withData(false, false, false, true, registries.entries("minecraft:particle_type"));

            // SNBT and text
            case "minecraft:nbt_compound_tag" -> new SnbtArgument(true, false, SnbtArgument.Role.NBT, null, nbt,
                    registries::entries);
            case "minecraft:style" -> new SnbtArgument(true, false, SnbtArgument.Role.STYLE, components, null,
                    registries::entries);
            case "minecraft:nbt_tag" -> new SnbtArgument(false, false, SnbtArgument.Role.NBT, null, nbt,
                    registries::entries);
            case "minecraft:component" -> new SnbtArgument(false, false, SnbtArgument.Role.COMPONENT, components,
                    null, registries::entries);
            case "minecraft:nbt_path" -> new SnbtArgument(false, true, SnbtArgument.Role.NBT, null, nbt);
            case "minecraft:message" -> new MessageArgument();

            // Words
            case "minecraft:objective", "minecraft:team" -> WordArgument.any(TokenKind.IDENTIFIER, "a name", List.of());
            case "minecraft:objective_criteria" -> WordArgument.any(TokenKind.IDENTIFIER, "a criterion", values(info,
                    List.of("dummy", "trigger", "deathCount", "playerKillCount", "totalKillCount", "health", "xp", "level", "food", "air", "armor")));
            case "minecraft:operation" ->
                    WordArgument.oneOf(TokenKind.OPERATOR, values(info, List.of("=", "+=", "-=", "*=", "/=", "%=", "<", ">", "><")));
            case "minecraft:entity_anchor" -> WordArgument.oneOf(TokenKind.LITERAL, values(info, List.of("eyes", "feet")));
            case "minecraft:gamemode" ->
                    WordArgument.oneOf(TokenKind.LITERAL, values(info, List.of("adventure", "creative", "spectator", "survival")));
            case "minecraft:heightmap" -> WordArgument.oneOf(TokenKind.LITERAL, values(info, List.of(
                    "motion_blocking", "motion_blocking_no_leaves", "ocean_floor", "world_surface")));
            case "minecraft:template_mirror" ->
                    WordArgument.oneOf(TokenKind.LITERAL, values(info, List.of("none", "front_back", "left_right")));
            case "minecraft:template_rotation" -> WordArgument.oneOf(TokenKind.LITERAL,
                    values(info, List.of("none", "clockwise_90", "counterclockwise_90", "180")));
            case "minecraft:color", "minecraft:team_color" -> WordArgument.oneOf(TokenKind.LITERAL, values(info, COLORS));
            case "minecraft:swizzle" -> WordArgument.oneOf(TokenKind.LITERAL, SWIZZLE_ALL, List.of("x", "y", "z", "xy", "xz", "yz", "xyz"));
            case "minecraft:scoreboard_slot" -> WordArgument.any(TokenKind.LITERAL, "a display slot",
                    values(info, List.of("list", "sidebar", "below_name")));
            case "minecraft:item_slot", "minecraft:item_slots" -> WordArgument.any(TokenKind.IDENTIFIER, "a slot", values(info,
                    List.of("weapon.mainhand", "weapon.offhand", "armor.head", "armor.chest", "armor.legs", "armor.feet", "container.0", "hotbar.0", "inventory.0")));
            case "minecraft:int_range" -> WordArgument.matching(TokenKind.NUMBER, "an integer range",
                    "(" + INT + ")?(\\.\\.(" + INT + ")?)?", List.of());
            case "minecraft:float_range" -> WordArgument.matching(TokenKind.NUMBER, "a range",
                    "(" + NUMBER + ")?(\\.\\.(" + NUMBER + ")?)?", List.of());
            case "minecraft:time" -> WordArgument.matching(TokenKind.NUMBER, "a time (e.g. 20, 5s, 1d)",
                    "\\d+(\\.\\d+)?[dst]?", List.of());
            case "minecraft:uuid" -> WordArgument.matching(TokenKind.IDENTIFIER, "a UUID",
                    "[0-9a-fA-F]{1,8}-[0-9a-fA-F]{1,4}-[0-9a-fA-F]{1,4}-[0-9a-fA-F]{1,4}-[0-9a-fA-F]{1,12}", List.of());
            case "minecraft:hex_color" -> WordArgument.matching(TokenKind.NUMBER, "a hex color", "#?[0-9a-fA-F]{6}", List.of());

            default -> fromGame(parser, registry, info);
        };
    }

    /**
     * A parser without a case here: a {@code registry} property or the game's description decides; with neither it is a
     * {@link GreedyTokenArgument}. New Minecraft versions add parsers all the time ({@code slot_source},
     * {@code swing_animation}, {@code context_int_provider} …); this is what keeps them highlighted and completed.
     */
    private ArgumentType<?> fromGame(String parser, String registry, GameArgumentInfo info) {
        String kind = !registry.isEmpty() ? registryKind(registry) : info == null ? null : info.registry();
        List<String> words = info == null ? List.of() : clean(info.values());
        if (kind == null && words.isEmpty()) {
            return new GreedyTokenArgument();
        }
        if (info != null && info.codec() != null && kind != null) {
            // a registry next to the codec of its values: the game's ResourceOrIdArgument (an id or the value inline),
            // tried after the parser's own words when it has any (slot_source: slot names first)
            return (words.isEmpty() ? ResourceArgument.idOrInline(registries.entries(kind), kind)
                    : ResourceArgument.wordsOrIdOrInline(words, registries.entries(kind), kind)).withParser(parser);
        }
        if (info != null && info.closed() && kind == null) {
            // only the names of an enum: the game rejects any other word (swing_animation)
            return WordArgument.oneOf(TokenKind.LITERAL, words);
        }
        return ResourceArgument.lenient(words, kind == null ? List.of() : registries.entries(kind), kind)
                .withParser(parser);
    }

    /** An id or inline value of the registry the game names for this parser, else of {@code fallbackKind}. */
    private ResourceArgument idOrInline(String parser, GameArgumentInfo info, String fallbackKind) {
        String kind = info != null && info.registry() != null ? info.registry() : fallbackKind;
        return ResourceArgument.idOrInline(registries.entries(kind), kind).withParser(parser);
    }

    /** The words the game suggests for a parser, or {@code fallback} when the jar could not tell. */
    private static List<String> values(GameArgumentInfo info, List<String> fallback) {
        List<String> words = info == null ? List.of() : clean(info.values());
        return words.isEmpty() ? fallback : words;
    }

    /** Drops constant-style duplicates ({@code FEET} next to {@code feet}) that reading enum code can pick up. */
    private static List<String> clean(List<String> values) {
        Set<String> all = new LinkedHashSet<>(values);
        all.removeIf(value -> !value.equals(value.toLowerCase(Locale.ROOT))
                && value.equals(value.toUpperCase(Locale.ROOT)) && all.contains(value.toLowerCase(Locale.ROOT)));
        return List.copyOf(all);
    }

    /**
     * The item component names of the game's registries, without namespace. Predicates also take the names of the
     * component predicate types ({@code damage}, {@code enchantments}).
     */
    private List<String> componentNames(boolean predicate) {
        Set<String> names = new LinkedHashSet<>();
        registries.entries("minecraft:data_component_type").forEach(name -> names.add(strip(name)));
        if (predicate && !names.isEmpty()) {
            registries.entries("minecraft:data_component_predicate_type").forEach(name -> names.add(strip(name)));
        }
        return List.copyOf(names);
    }

    private static String strip(String id) {
        return id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
    }

    private static String registryKind(String registry) {
        return registry.isEmpty() ? null : RegistryData.normalize(registry);
    }

    private static int intProp(JsonObject props, String key, int fallback) {
        return props.has(key) ? props.get(key).getAsInt() : fallback;
    }

    private static boolean boolProp(JsonObject props, String key, boolean fallback) {
        return props.has(key) && props.get(key).isJsonPrimitive() ? props.get(key).getAsBoolean() : fallback;
    }

    private static String stringProp(JsonObject props, String key, String fallback) {
        return props.has(key) ? props.get(key).getAsString() : fallback;
    }
}

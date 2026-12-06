package com.asdrucorp.intellip.structure;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Turns block states into the quads the game would draw for them, read the way the game's model loader reads resource
 * packs: the block's {@code blockstates/<block>.json} picks models ({@code variants}: the first entry whose properties
 * match, first of a list; {@code multipart}: every part whose {@code when} holds), each model follows its
 * {@code parent} chain for {@code elements} and {@code textures} ({@code #name} references resolved, child wins), and
 * every element face becomes a {@link Quad}: default UVs from the element's box, face {@code rotation}, element
 * {@code rotation} (axis and angle with {@code rescale}, or {@code x}/{@code y}/{@code z} angles), then the variant's
 * {@code x}/{@code y} rotation around the block's centre. {@code uvlock} is not applied.
 *
 * <p>What models do not say is guessed: fluids are drawn as their still texture, blocks drawn by the game's code
 * (chests, signs, beds: models with no elements) as a slightly smaller box of their particle texture, invisible blocks
 * (air, barriers, structure voids, light) not at all, and a block with no block state file as a missing-texture cube.
 * Tints are the plains biome's colours.
 *
 * <p>Not thread-safe; reads files through its {@link AssetSource} as they are first needed.
 */
public final class BlockModels {

    /**
     * What one block state draws.
     *
     * @param quads    in block units, 0 to 1 across the block
     * @param fullCube a single unrotated element filling the whole block with all six faces: hides its neighbours'
     *                 faces that touch it, when all its textures are opaque
     * @param missing  no block state file or model was found: drawn as a missing-texture cube
     */
    public record BlockModel(List<Quad> quads, boolean fullCube, boolean missing) {

        public BlockModel {
            quads = List.copyOf(quads);
        }

        /** The textures its quads use (null left out). */
        public Set<String> textures() {
            Set<String> textures = new LinkedHashSet<>();
            quads.forEach(quad -> {
                if (quad.texture() != null) {
                    textures.add(quad.texture());
                }
            });
            return textures;
        }
    }

    /** Blocks the game never draws. */
    private static final Set<String> INVISIBLE = Set.of("air", "cave_air", "void_air", "structure_void", "barrier",
            "light", "moving_piston");
    private static final int MAX_PARENTS = 32;
    private static final int WHITE = 0xFFFFFF;
    static final int GRASS = 0x91BD59;
    static final int FOLIAGE = 0x77AB2F;
    static final int WATER = 0x3F76E4;

    private final AssetSource assets;
    private final Map<String, Optional<JsonObject>> files = new HashMap<>();
    private final Map<String, BlockModel> byState = new HashMap<>();

    public BlockModels(AssetSource assets) {
        this.assets = assets;
    }

    /** What {@code state} draws; the same object for equal states. */
    public BlockModel of(StructureTemplate.BlockState state) {
        return byState.computeIfAbsent(state.toString(), _ -> build(state));
    }

    private BlockModel build(StructureTemplate.BlockState state) {
        String id = location(state.name());
        String namespace = namespace(id);
        String path = path(id);
        if (INVISIBLE.contains(path) && namespace.equals("minecraft")) {
            return new BlockModel(List.of(), false, false);
        }
        if (namespace.equals("minecraft") && (path.equals("water") || path.equals("lava"))) {
            return fluid(path);
        }
        Optional<JsonObject> blockstate = json("assets/" + namespace + "/blockstates/" + path + ".json");
        if (blockstate.isEmpty()) {
            return missing();
        }
        List<JsonObject> variants = variants(blockstate.get(), state.properties());
        if (variants.isEmpty()) {
            return missing();
        }
        List<Quad> quads = new ArrayList<>();
        boolean fullCube = variants.size() == 1;
        boolean drawn = false;
        for (JsonObject variant : variants) {
            String modelId = string(variant, "model");
            if (modelId == null) {
                continue;
            }
            Optional<Model> model = model(location(modelId));
            if (model.isEmpty()) {
                return missing();
            }
            drawn = true;
            int x = Math.floorMod(integer(variant, "x"), 360);
            int y = Math.floorMod(integer(variant, "y"), 360);
            if (model.get().elements == null || model.get().elements.isEmpty()) {
                // drawn by the game's code (chests, signs, beds, banners, heads …): a box of its particle texture
                String particle = model.get().texture("#particle");
                quads.addAll(box(new float[]{1, 0, 1}, new float[]{15, 14, 15}, particle, WHITE));
                fullCube = false;
                continue;
            }
            int tint = tint(path, state.properties());
            for (JsonElement element : model.get().elements) {
                if (element instanceof JsonObject object) {
                    element(object, model.get(), x, y, tint, quads);
                }
            }
            fullCube &= x % 90 == 0 && y % 90 == 0 && isFullCube(model.get().elements);
        }
        if (!drawn) {
            return missing();
        }
        return new BlockModel(quads, fullCube, false);
    }

    /** The variants that apply to {@code properties}: one for {@code variants}, any number for {@code multipart}. */
    private static List<JsonObject> variants(JsonObject blockstate, Map<String, String> properties) {
        List<JsonObject> applied = new ArrayList<>();
        if (blockstate.get("variants") instanceof JsonObject variants) {
            for (Map.Entry<String, JsonElement> entry : variants.entrySet()) {
                if (matches(entry.getKey(), properties)) {
                    first(entry.getValue()).ifPresent(applied::add);
                    break;
                }
            }
        } else if (blockstate.get("multipart") instanceof JsonArray parts) {
            for (JsonElement part : parts) {
                if (part instanceof JsonObject object
                        && (!(object.get("when") instanceof JsonObject when) || holds(when, properties))) {
                    first(object.get("apply")).ifPresent(applied::add);
                }
            }
        }
        return applied;
    }

    /** A variant key ({@code facing=north,half=top}, {@code ""}) matches when every property it names has that value. */
    static boolean matches(String key, Map<String, String> properties) {
        if (key.isBlank() || key.equals("normal")) {
            return true;
        }
        for (String pair : key.split(",")) {
            int equals = pair.indexOf('=');
            if (equals < 0) {
                continue;
            }
            String value = properties.get(pair.substring(0, equals).strip());
            if (value == null || !value.equals(pair.substring(equals + 1).strip())) {
                return false;
            }
        }
        return true;
    }

    /** A multipart {@code when}: {@code OR} / {@code AND} lists, else every property one of its {@code |} values. */
    static boolean holds(JsonObject when, Map<String, String> properties) {
        if (when.get("OR") instanceof JsonArray any) {
            for (JsonElement condition : any) {
                if (condition instanceof JsonObject object && holds(object, properties)) {
                    return true;
                }
            }
            return false;
        }
        if (when.get("AND") instanceof JsonArray all) {
            for (JsonElement condition : all) {
                if (condition instanceof JsonObject object && !holds(object, properties)) {
                    return false;
                }
            }
            return true;
        }
        for (Map.Entry<String, JsonElement> entry : when.entrySet()) {
            String actual = properties.get(entry.getKey());
            String expected = entry.getValue().isJsonPrimitive() ? entry.getValue().getAsString() : "";
            boolean negated = expected.startsWith("!");
            boolean any = false;
            for (String value : (negated ? expected.substring(1) : expected).split("\\|")) {
                any |= value.equals(actual);
            }
            if (any == negated) {
                return false;
            }
        }
        return true;
    }

    private static Optional<JsonObject> first(JsonElement variant) {
        if (variant instanceof JsonObject object) {
            return Optional.of(object);
        }
        if (variant instanceof JsonArray list && !list.isEmpty() && list.get(0) instanceof JsonObject object) {
            return Optional.of(object);
        }
        return Optional.empty();
    }

    /** A model with its parents' textures merged in and the elements of the nearest model that has some. */
    private static final class Model {
        final Map<String, String> textures = new HashMap<>();
        JsonArray elements;

        /** The texture {@code reference} ({@code #all}, or a location as is) resolves to, or null. */
        String texture(String reference) {
            String current = reference;
            for (int depth = 0; depth < 16 && current != null; depth++) {
                if (!current.startsWith("#")) {
                    return location(current);
                }
                current = textures.get(current.substring(1));
            }
            return null;
        }
    }

    private final Map<String, Optional<Model>> models = new HashMap<>();

    private Optional<Model> model(String id) {
        Optional<Model> known = models.get(id);
        if (known != null) {
            return known;
        }
        List<JsonObject> chain = new ArrayList<>();
        String current = id;
        for (int depth = 0; depth < MAX_PARENTS && current != null; depth++) {
            if (path(current).startsWith("builtin/")) {
                break;
            }
            Optional<JsonObject> json = json("assets/" + namespace(current) + "/models/" + path(current) + ".json");
            if (json.isEmpty()) {
                if (depth == 0) {
                    models.put(id, Optional.empty());
                    return Optional.empty();
                }
                break;
            }
            chain.add(json.get());
            String parent = string(json.get(), "parent");
            current = parent == null ? null : location(parent);
        }
        Model model = new Model();
        for (int i = chain.size() - 1; i >= 0; i--) {
            JsonObject json = chain.get(i);
            if (json.get("textures") instanceof JsonObject textures) {
                for (Map.Entry<String, JsonElement> entry : textures.entrySet()) {
                    JsonElement value = entry.getValue();
                    if (value.isJsonPrimitive()) {
                        model.textures.put(entry.getKey(), value.getAsString());
                    } else if (value instanceof JsonObject sprite && string(sprite, "sprite") != null) {
                        model.textures.put(entry.getKey(), string(sprite, "sprite"));
                    }
                }
            }
        }
        for (JsonObject json : chain) {
            if (json.get("elements") instanceof JsonArray elements) {
                model.elements = elements;
                break;
            }
        }
        Optional<Model> result = Optional.of(model);
        models.put(id, result);
        return result;
    }

    private void element(JsonObject element, Model model, int variantX, int variantY, int tint, List<Quad> out) {
        float[] from = vector(element.get("from"));
        float[] to = vector(element.get("to"));
        if (from == null || to == null || !(element.get("faces") instanceof JsonObject faces)) {
            return;
        }
        boolean shade = !(element.get("shade") != null && element.get("shade").isJsonPrimitive()
                && !element.get("shade").getAsBoolean());
        Direction shadeOverride = Direction.of(string(element, "shade_direction_override"));
        for (Map.Entry<String, JsonElement> entry : faces.entrySet()) {
            Direction direction = Direction.of(entry.getKey());
            if (direction == null || !(entry.getValue() instanceof JsonObject face)) {
                continue;
            }
            float[] uv = vector4(face.get("uv"));
            if (uv == null) {
                uv = defaultUv(direction, from, to);
            }
            float[] xyz = corners(direction, from, to);
            float[] uvs = uvCorners(uv, integer(face, "rotation"));
            if (element.get("rotation") instanceof JsonObject rotation) {
                rotateElement(xyz, rotation);
            }
            rotateVariant(xyz, variantX, variantY);
            for (int i = 0; i < 12; i++) {
                xyz[i] /= 16f;
            }
            Direction cull = Direction.of(string(face, "cullface"));
            if (cull != null) {
                cull = rotate(cull, variantX, variantY);
            }
            String textureRef = string(face, "texture");
            String texture = textureRef == null ? null : model.texture(textureRef);
            int color = face.get("tintindex") != null && integer(face, "tintindex") >= 0 ? tint : WHITE;
            float light;
            if (!shade) {
                light = 1f;
            } else if (shadeOverride != null) {
                Direction turned = rotate(shadeOverride, variantX, variantY);
                light = shade(turned.dx, turned.dy, turned.dz);
            } else {
                float[] normal = normal(xyz);
                light = shade(normal[0], normal[1], normal[2]);
            }
            out.add(new Quad(xyz, uvs, texture, multiply(color, light), cull));
        }
    }

    /** The game's directional shading: full light from above, half from below, 0.8 north/south, 0.6 east/west. */
    static float shade(double x, double y, double z) {
        double length = Math.sqrt(x * x + y * y + z * z);
        if (length == 0) {
            return 1;
        }
        x /= length;
        y /= length;
        z /= length;
        return (float) (x * x * 0.6 + z * z * 0.8 + y * y * (y > 0 ? 1.0 : 0.5));
    }

    /** The outward normal of a quad whose corners are top-left, top-right, bottom-right, bottom-left from outside. */
    static float[] normal(float[] xyz) {
        float ax = xyz[9] - xyz[0], ay = xyz[10] - xyz[1], az = xyz[11] - xyz[2]; // down the left edge
        float bx = xyz[3] - xyz[0], by = xyz[4] - xyz[1], bz = xyz[5] - xyz[2]; // along the top edge
        return new float[]{ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx};
    }

    /** The UVs the game gives a face with none: the element's box seen from that side. */
    static float[] defaultUv(Direction direction, float[] from, float[] to) {
        return switch (direction) {
            case DOWN -> new float[]{from[0], 16 - to[2], to[0], 16 - from[2]};
            case UP -> new float[]{from[0], from[2], to[0], to[2]};
            case NORTH -> new float[]{16 - to[0], 16 - to[1], 16 - from[0], 16 - from[1]};
            case SOUTH -> new float[]{from[0], 16 - to[1], to[0], 16 - from[1]};
            case WEST -> new float[]{from[2], 16 - to[1], to[2], 16 - from[1]};
            case EAST -> new float[]{16 - to[2], 16 - to[1], 16 - from[2], 16 - from[1]};
        };
    }

    /** The face's corners, top-left, top-right, bottom-right, bottom-left as seen from outside. */
    static float[] corners(Direction direction, float[] f, float[] t) {
        return switch (direction) {
            case DOWN -> new float[]{f[0], f[1], t[2], t[0], f[1], t[2], t[0], f[1], f[2], f[0], f[1], f[2]};
            case UP -> new float[]{f[0], t[1], f[2], t[0], t[1], f[2], t[0], t[1], t[2], f[0], t[1], t[2]};
            case NORTH -> new float[]{t[0], t[1], f[2], f[0], t[1], f[2], f[0], f[1], f[2], t[0], f[1], f[2]};
            case SOUTH -> new float[]{f[0], t[1], t[2], t[0], t[1], t[2], t[0], f[1], t[2], f[0], f[1], t[2]};
            case WEST -> new float[]{f[0], t[1], f[2], f[0], t[1], t[2], f[0], f[1], t[2], f[0], f[1], f[2]};
            case EAST -> new float[]{t[0], t[1], t[2], t[0], t[1], f[2], t[0], f[1], f[2], t[0], f[1], t[2]};
        };
    }

    /** Corner UVs (0 to 1) of a face, its texture turned clockwise by {@code rotation} degrees. */
    static float[] uvCorners(float[] uv, int rotation) {
        float[] base = {uv[0], uv[1], uv[2], uv[1], uv[2], uv[3], uv[0], uv[3]};
        int steps = Math.floorMod(rotation / 90, 4);
        float[] turned = new float[8];
        for (int corner = 0; corner < 4; corner++) {
            int source = Math.floorMod(corner - steps, 4);
            turned[corner * 2] = base[source * 2] / 16f;
            turned[corner * 2 + 1] = base[source * 2 + 1] / 16f;
        }
        return turned;
    }

    private static void rotateElement(float[] xyz, JsonObject rotation) {
        float[] origin = vector(rotation.get("origin"));
        if (origin == null) {
            origin = new float[]{8, 8, 8};
        }
        String axis = string(rotation, "axis");
        if (axis != null) {
            double angle = Math.toRadians(number(rotation, "angle"));
            if (angle == 0) {
                return;
            }
            boolean rescale = rotation.get("rescale") != null && rotation.get("rescale").isJsonPrimitive()
                    && rotation.get("rescale").getAsBoolean();
            float scale = rescale ? (float) (1 / Math.cos(angle)) : 1;
            int a = switch (axis) {
                case "x" -> 0;
                case "y" -> 1;
                default -> 2;
            };
            rotate(xyz, origin, a, angle);
            if (rescale) {
                for (int i = 0; i < 12; i += 3) {
                    for (int k = 0; k < 3; k++) {
                        if (k != a) {
                            xyz[i + k] = origin[k] + (xyz[i + k] - origin[k]) * scale;
                        }
                    }
                }
            }
            return;
        }
        // {x, y, z} angles in degrees, applied in that order
        for (int a = 0; a < 3; a++) {
            double angle = Math.toRadians(number(rotation, "xyz".substring(a, a + 1)));
            if (angle != 0) {
                rotate(xyz, origin, a, angle);
            }
        }
    }

    /** Turns the corners {@code angle} radians around {@code axis} (0 x, 1 y, 2 z) through {@code origin}, right-handed. */
    private static void rotate(float[] xyz, float[] origin, int axis, double angle) {
        double cos = Math.cos(angle), sin = Math.sin(angle);
        int p = (axis + 1) % 3, q = (axis + 2) % 3;
        for (int i = 0; i < 12; i += 3) {
            double u = xyz[i + p] - origin[p], v = xyz[i + q] - origin[q];
            xyz[i + p] = (float) (origin[p] + u * cos - v * sin);
            xyz[i + q] = (float) (origin[q] + u * sin + v * cos);
        }
    }

    /** A variant's rotation: {@code x} degrees around the x axis, then {@code y} around the y axis, both clockwise. */
    static void rotateVariant(float[] xyz, int x, int y) {
        float[] centre = {8, 8, 8};
        if (x != 0) {
            rotate(xyz, centre, 0, Math.toRadians(-x));
        }
        if (y != 0) {
            rotate(xyz, centre, 1, Math.toRadians(-y));
        }
    }

    private static Direction rotate(Direction direction, int x, int y) {
        float[] point = {8 + direction.dx, 8 + direction.dy, 8 + direction.dz, 8, 8, 8, 8, 8, 8, 8, 8, 8};
        rotateVariant(point, x, y);
        return Direction.nearest(point[0] - 8, point[1] - 8, point[2] - 8);
    }

    private static boolean isFullCube(JsonArray elements) {
        if (elements.size() != 1 || !(elements.get(0) instanceof JsonObject element)) {
            return false;
        }
        float[] from = vector(element.get("from"));
        float[] to = vector(element.get("to"));
        if (from == null || to == null || element.get("rotation") instanceof JsonObject rotation
                && (number(rotation, "angle") != 0 || number(rotation, "x") != 0 || number(rotation, "y") != 0
                || number(rotation, "z") != 0)) {
            return false;
        }
        if (!(element.get("faces") instanceof JsonObject faces) || faces.size() < 6) {
            return false;
        }
        for (int i = 0; i < 3; i++) {
            if (from[i] != 0 || to[i] != 16) {
                return false;
            }
        }
        return true;
    }

    /** The colour the game tints a block's tinted faces with, in the plains biome. */
    static int tint(String block, Map<String, String> properties) {
        switch (block) {
            case "redstone_wire" -> {
                int power = parse(properties.get("power"));
                float f = power / 15f;
                int red = (int) ((f * 0.6f + (f > 0 ? 0.4f : 0.3f)) * 255);
                int green = (int) (Math.max(0, f * f * 0.7f - 0.5f) * 255);
                int blue = (int) (Math.max(0, f * f * 0.6f - 0.7f) * 255);
                return red << 16 | green << 8 | blue;
            }
            case "birch_leaves" -> {
                return 0x80A755;
            }
            case "spruce_leaves" -> {
                return 0x619961;
            }
        }
        if (block.contains("leaves") || block.equals("vine")) {
            return FOLIAGE;
        }
        if (block.equals("lily_pad")) {
            return 0x208030;
        }
        if (block.contains("water") || block.equals("bubble_column")) {
            return WATER;
        }
        if (block.endsWith("_stem")) {
            int age = parse(properties.get("age"));
            return (age * 32) << 16 | (255 - age * 8) << 8 | age * 4;
        }
        if (block.equals("attached_melon_stem") || block.equals("attached_pumpkin_stem")) {
            return 0xE0C71C;
        }
        return GRASS;
    }

    private static int parse(String value) {
        try {
            return value == null ? 0 : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static BlockModel fluid(String fluid) {
        String texture = "minecraft:block/" + fluid + "_still";
        // a whole block, so fluid next to the same fluid hides the faces between them (StructureScene)
        return new BlockModel(box(new float[]{0, 0, 0}, new float[]{16, 16, 16}, texture,
                fluid.equals("water") ? WATER : WHITE), true, false);
    }

    private static BlockModel missing() {
        return new BlockModel(box(new float[]{0, 0, 0}, new float[]{16, 16, 16}, null, WHITE), true, true);
    }

    /** A box with the same texture on every face, each face culled against its neighbour when it touches it. */
    static List<Quad> box(float[] from, float[] to, String texture, int color) {
        List<Quad> quads = new ArrayList<>();
        for (Direction direction : Direction.values()) {
            float[] xyz = corners(direction, from, to);
            float[] uvs = uvCorners(defaultUv(direction, from, to), 0);
            for (int i = 0; i < 12; i++) {
                xyz[i] /= 16f;
            }
            boolean touches = switch (direction) {
                case DOWN -> from[1] == 0;
                case UP -> to[1] == 16;
                case NORTH -> from[2] == 0;
                case SOUTH -> to[2] == 16;
                case WEST -> from[0] == 0;
                case EAST -> to[0] == 16;
            };
            quads.add(new Quad(xyz, uvs, texture,
                    multiply(color, shade(direction.dx, direction.dy, direction.dz)), touches ? direction : null));
        }
        return quads;
    }

    private static int multiply(int color, float light) {
        int r = Math.round((color >> 16 & 0xFF) * light);
        int g = Math.round((color >> 8 & 0xFF) * light);
        int b = Math.round((color & 0xFF) * light);
        return r << 16 | g << 8 | b;
    }

    private Optional<JsonObject> json(String path) {
        return files.computeIfAbsent(path, _ -> {
            try {
                byte[] bytes = assets.read(path);
                if (bytes == null) {
                    return Optional.empty();
                }
                return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)) instanceof JsonObject object
                        ? Optional.of(object) : Optional.empty();
            } catch (IOException | RuntimeException e) {
                return Optional.empty();
            }
        });
    }

    /** {@code block/stone} → {@code minecraft:block/stone}. */
    static String location(String id) {
        return id.indexOf(':') < 0 ? "minecraft:" + id : id;
    }

    static String namespace(String location) {
        return location.substring(0, location.indexOf(':'));
    }

    static String path(String location) {
        return location.substring(location.indexOf(':') + 1);
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }

    private static int integer(JsonObject object, String key) {
        return (int) number(object, key);
    }

    private static double number(JsonObject object, String key) {
        JsonElement value = object.get(key);
        try {
            return value != null && value.isJsonPrimitive() ? value.getAsDouble() : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static float[] vector(JsonElement element) {
        return floats(element, 3);
    }

    private static float[] vector4(JsonElement element) {
        return floats(element, 4);
    }

    private static float[] floats(JsonElement element, int count) {
        if (!(element instanceof JsonArray array) || array.size() < count) {
            return null;
        }
        float[] values = new float[count];
        for (int i = 0; i < count; i++) {
            try {
                values[i] = array.get(i).getAsFloat();
            } catch (RuntimeException e) {
                return null;
            }
        }
        return values;
    }
}

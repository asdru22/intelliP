package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.nbt.NbtCompletion;
import com.asdrucorp.intellip.language.nbt.NbtSchemas;
import com.asdrucorp.intellip.language.nbt.NbtType;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whose NBT an SNBT value or NBT path of a command is, from what comes before it: the entity type of {@code summon},
 * the target of {@code data … entity <target>} (its selector's {@code type=}, a player for {@code @a}/{@code @p}/{@code @r}
 * and names), any block entity for {@code data … block <pos>}, nothing for {@code storage}. A value set at a path
 * ({@code data modify entity @s Pos set value …}) is what the path names.
 */
final class NbtTargets {

    private static final Pattern TYPE = Pattern.compile("[\\[,]\\s*type\\s*=\\s*(!?)\\s*(#?)([a-z0-9_.:/-]+)");
    private static final List<String> ELEMENT_MODES = List.of("append", "prepend", "insert");
    static final String ENTITY_TYPE = "minecraft:entity_type";

    /**
     * What a value is read as and whose it is ({@code minecraft:zombie}; null when only "any entity" is known).
     */
    record Target(NbtType type, String owner) {
    }

    private NbtTargets() {
    }

    /** The target of an SNBT value or path after {@code context}; null when nothing is known (storage, macros …). */
    static Target find(ArgumentContext context, NbtSchemas schemas, boolean path) {
        List<ArgumentContext.Parsed> before = context.before();
        for (int i = before.size() - 1; i >= 0; i--) {
            ArgumentContext.Parsed parsed = before.get(i);
            Target root = null;
            if (parsed.type() instanceof ResourceArgument resource && ENTITY_TYPE.equals(resource.resourceKind())) {
                String id = parsed.text();
                NbtType.Compound entity = schemas.entity(id);
                root = entity != null ? new Target(entity, RegistryData.normalize(id)) : new Target(schemas.anyEntity(), null);
            } else if (parsed.type() instanceof EntityArgument && i > 0 && before.get(i - 1).isLiteral("entity")) {
                root = selector(parsed.text(), schemas);
            } else if (parsed.isLiteral("block") && i + 1 < before.size()
                    && before.get(i + 1).type() instanceof CoordinatesArgument) {
                root = new Target(schemas.anyBlockEntity(), null);
            } else if (parsed.isLiteral("storage")) {
                return null;
            }
            if (root != null) {
                return path ? root : atPath(root, before.subList(i + 1, before.size()), schemas);
            }
        }
        return null;
    }

    /** A value written after an NBT path ({@code set value}, {@code append value}) is what the path names. */
    private static Target atPath(Target root, List<ArgumentContext.Parsed> after, NbtSchemas schemas) {
        String pathText = null;
        boolean element = false;
        for (ArgumentContext.Parsed parsed : after) {
            if (parsed.type() instanceof SnbtArgument snbt && snbt.isPath()) {
                pathText = parsed.text();
                element = false;
            } else if (pathText != null && parsed.type() == null && ELEMENT_MODES.contains(parsed.text())) {
                element = true;
            }
        }
        if (pathText == null) {
            return root;
        }
        NbtType type = NbtCompletion.typeAt(pathText, root.type(), schemas);
        if (element && NbtType.listForm(type) instanceof NbtType.ListOf(NbtType elementType, boolean _)) {
            type = elementType;
        }
        return type == null ? null : new Target(type, root.owner());
    }

    /** The entity a selector or name stands for. */
    private static Target selector(String text, NbtSchemas schemas) {
        if (!text.startsWith("@")) {
            // a player name; a UUID can be anything
            return text.contains("-") ? new Target(schemas.anyEntity(), null) : player(schemas);
        }
        Matcher type = TYPE.matcher(text);
        if (type.find() && type.group(1).isEmpty() && type.group(2).isEmpty()) {
            NbtType.Compound entity = schemas.entity(type.group(3));
            if (entity != null) {
                return new Target(entity, RegistryData.normalize(type.group(3)));
            }
        } else if (text.length() >= 2 && "apr".indexOf(text.charAt(1)) >= 0) {
            return player(schemas);
        }
        return new Target(schemas.anyEntity(), null);
    }

    private static Target player(NbtSchemas schemas) {
        NbtType.Compound player = schemas.entity("minecraft:player");
        return player == null ? new Target(schemas.anyEntity(), null) : new Target(player, "minecraft:player");
    }
}

package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.BlockStates;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.json.JsonNode.Member;
import com.asdrucorp.intellip.language.json.JsonNode.ObjectNode;
import com.asdrucorp.intellip.language.json.JsonNode.StringNode;

import java.util.List;
import java.util.Map;

/** The properties a block may have, for {@code block} (null: a tag, any property some block has). */
record BlockProperties(String block, Map<String, List<String>> allowed) {

    /**
     * The block states that the object {@code parent} holds in its member {@code key}, if {@code key} is one of the
     * places the game keeps them: {@code Name} + {@code Properties} (a block state), {@code block} + {@code properties}
     * (a loot table condition) or {@code blocks} + {@code state} (a block predicate); null otherwise or for an unknown
     * block.
     */
    static BlockProperties at(BlockStates blocks, ObjectNode parent, String key) {
        String nameKey = switch (key) {
            case "Properties" -> "Name";
            case "properties" -> "block";
            case "state" -> "blocks";
            default -> null;
        };
        if (blocks.isEmpty() || nameKey == null) {
            return null;
        }
        for (Member member : parent.members()) {
            if (member.key().value().equals(nameKey) && member.value() instanceof StringNode name) {
                String id = name.value();
                if (id.startsWith("#")) {
                    return new BlockProperties(null, blocks.anyBlock());
                }
                return blocks.knows(id) ? new BlockProperties(RegistryData.normalize(id), blocks.properties(id)) : null;
            }
        }
        return null;
    }
}

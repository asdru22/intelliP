/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.network.chat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

import java.util.HashMap;
import java.util.Map;

public final class TextColor {

    public static final Codec<TextColor> CODEC = Codec.STRING.comapFlatMap(TextColor::parseColor, TextColor::serialize);
    private static final Map<String, TextColor> NAMED_COLORS = new HashMap<>();
    public static final TextColor BLACK = named("black", 0);
    public static final TextColor GOLD = named("gold", 0xFFAA00);

    private final int value;
    private final String name;

    private TextColor(int value, String name) {
        this.value = value;
        this.name = name;
    }

    private static TextColor named(String name, int value) {
        TextColor color = new TextColor(value, name);
        NAMED_COLORS.put(name, color);
        return color;
    }

    public String serialize() {
        return name != null ? name : String.format("#%06X", value);
    }

    public static DataResult<TextColor> parseColor(String color) {
        if (color.startsWith("#")) {
            return DataResult.success(new TextColor(Integer.parseInt(color.substring(1), 16), null));
        }
        TextColor named = NAMED_COLORS.get(color);
        return named == null ? DataResult.error(() -> "Invalid color name: " + color) : DataResult.success(named);
    }
}

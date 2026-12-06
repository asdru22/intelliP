/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.commands.arguments;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import net.minecraft.core.registries.Registries;

/** 26.4 shape: the registry key is passed in the constructor of an object the argument creates. */
public class ContextIntProviderArgument implements ArgumentType<String> {

    public static final Object TYPE = new Object();

    private final RawArgument raw;

    public ContextIntProviderArgument() {
        this.raw = new RawArgument();
    }

    @Override
    public String parse(StringReader reader) {
        return raw.parse(reader);
    }

    static class RawArgument extends ResourceOrIdArgument {

        RawArgument() {
            super(Registries.CONTEXT_INT_PROVIDER);
        }
    }
}

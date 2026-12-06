package com.asdrucorp.intellip.language.argument;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

import java.util.ArrayList;
import java.util.List;

/**
 * What came before an argument on its command line, in order: the literals and arguments Brigadier parsed, with their
 * text. Argument types read it to learn what their value belongs to ({@code summon zombie ~ ~ ~ {…}}: the compound is a
 * zombie's). {@code execute … run} chains are included, so the nearest node wins.
 */
public record ArgumentContext(List<Parsed> before) {

    /** A parsed literal ({@code type} null, {@code text} the literal) or argument. */
    public record Parsed(ArgumentType<?> type, String text) {

        public boolean isLiteral(String literal) {
            return type == null && text.equals(literal);
        }
    }

    public ArgumentContext {
        before = List.copyOf(before);
    }

    /** The nodes of {@code context} (and its {@code run} children) that end at or before {@code offset} in {@code input}. */
    public static <S> ArgumentContext of(CommandContextBuilder<S> context, String input, int offset) {
        List<Parsed> found = new ArrayList<>();
        for (CommandContextBuilder<S> current = context; current != null; current = current.getChild()) {
            add(current.getNodes(), input, offset, found);
        }
        return new ArgumentContext(found);
    }

    /** Like {@link #of(CommandContextBuilder, String, int)} for a built context (completion). */
    public static <S> ArgumentContext of(CommandContext<S> context, int offset) {
        List<Parsed> found = new ArrayList<>();
        for (CommandContext<S> current = context; current != null; current = current.getChild()) {
            add(current.getNodes(), context.getInput(), offset, found);
        }
        return new ArgumentContext(found);
    }

    private static <S> void add(List<ParsedCommandNode<S>> nodes, String input, int offset, List<Parsed> found) {
        for (ParsedCommandNode<S> parsed : nodes) {
            if (parsed.getRange().getEnd() > offset || parsed.getRange().getEnd() > input.length()) {
                continue;
            }
            String text = parsed.getRange().get(input);
            switch (parsed.getNode()) {
                case LiteralCommandNode<S> literal -> found.add(new Parsed(null, literal.getLiteral()));
                case ArgumentCommandNode<S, ?> argument -> found.add(new Parsed(argument.getType(), text));
                default -> {
                }
            }
        }
    }
}

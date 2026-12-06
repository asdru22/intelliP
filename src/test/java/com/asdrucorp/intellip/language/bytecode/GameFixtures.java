package com.asdrucorp.intellip.language.bytecode;

import static java.util.Objects.requireNonNull;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The compiled test stand-ins for game classes ({@code src/test/java/net/minecraft/**}) as a {@link ClassIndex}, the way
 * {@code MinecraftDataService} builds one from the server jar.
 */
final class GameFixtures {

    private GameFixtures() {
    }

    static ClassIndex classes() {
        try {
            Path root = Path.of(requireNonNull(GameFixtures.class.getResource("/net/minecraft")).toURI()).getParent().getParent();
            Map<String, byte[]> classes = new HashMap<>();
            try (Stream<Path> files = Files.walk(root.resolve("net/minecraft"))) {
                for (Path file : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                    String name = root.relativize(file).toString().replace('\\', '/');
                    classes.put(name.substring(0, name.length() - ".class".length()), Files.readAllBytes(file));
                }
            }
            return new ClassIndex(classes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}

package com.asdrucorp.intellip.language.bytecode;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.MethodModel;
import java.lang.reflect.AccessFlag;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The classes of a game jar, read on demand with the JDK's class file API: nothing is loaded into the JVM and no
 * Minecraft code runs. Each method is {@linkplain Interpreter interpreted} at most once.
 *
 * <p>Built from class bytes by internal name ({@code net/minecraft/advancements/AdvancementRewards}); the
 * {@code minecraft} package reads them out of the server jar, tests hand in classes of their own.
 */
public final class ClassIndex {

    private final Map<String, byte[]> classes;
    private final Map<String, Optional<ClassModel>> models = new ConcurrentHashMap<>();
    private final Map<String, Interpreter.Facts> facts = new ConcurrentHashMap<>();

    public ClassIndex(Map<String, byte[]> classes) {
        this.classes = Map.copyOf(classes);
    }

    /** Internal names of every class. */
    public Collection<String> names() {
        return classes.keySet();
    }

    public boolean isEmpty() {
        return classes.isEmpty();
    }

    /** Whether the class file mentions {@code text} anywhere in its constant pool: a cheap filter before parsing. */
    public boolean mentions(String className, String text) {
        byte[] bytes = classes.get(className);
        return bytes != null && indexOf(bytes, text.getBytes(StandardCharsets.UTF_8)) >= 0;
    }

    public Optional<ClassModel> model(String className) {
        return models.computeIfAbsent(className, name -> {
            byte[] bytes = classes.get(name);
            if (bytes == null) {
                return Optional.empty();
            }
            try {
                return Optional.of(ClassFile.of().parse(bytes));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        });
    }

    public List<MethodModel> methods(String className) {
        return model(className).map(ClassModel::methods).orElse(List.of());
    }

    public boolean isEnum(String className) {
        return model(className).map(model -> model.flags().has(AccessFlag.ENUM)).orElse(false);
    }

    public Optional<String> superclass(String className) {
        return model(className).flatMap(ClassModel::superclass).map(ClassEntry::asInternalName);
    }

    /** The interfaces a class implements directly, by internal name. */
    public List<String> interfaces(String className) {
        return model(className).map(model -> model.interfaces().stream().map(ClassEntry::asInternalName).toList())
                .orElse(List.of());
    }

    /** Whether {@code className} is {@code ancestor} or extends it, through superclasses. */
    public boolean extendsClass(String className, String ancestor) {
        String current = className;
        for (int depth = 0; current != null && depth < 32; depth++) {
            if (current.equals(ancestor)) {
                return true;
            }
            current = superclass(current).orElse(null);
        }
        return false;
    }

    /** What {@code owner.name} with {@code descriptor} does, looking up superclasses; empty facts when unknown. */
    public Interpreter.Facts facts(String owner, String name, String descriptor) {
        String className = owner;
        for (int depth = 0; className != null && depth < 16; depth++) {
            for (MethodModel method : methods(className)) {
                if (method.methodName().equalsString(name) && method.methodType().equalsString(descriptor)) {
                    return facts(className, method);
                }
            }
            className = superclass(className).orElse(null);
        }
        return Interpreter.Facts.EMPTY;
    }

    public Interpreter.Facts facts(String owner, MethodModel method) {
        String key = owner + "." + method.methodName().stringValue() + method.methodType().stringValue();
        return facts.computeIfAbsent(key, k -> {
            try {
                return Interpreter.run(method);
            } catch (RuntimeException e) {
                return Interpreter.Facts.EMPTY;
            }
        });
    }

    /** The static initializer's facts of a class. */
    public Interpreter.Facts staticInit(String className) {
        return facts(className, "<clinit>", "()V");
    }

    /** The value the static initializer of {@code owner} stores in its field {@code name}, or {@link Value#UNKNOWN}. */
    public Value staticValue(String owner, String name) {
        Value value = staticValue(owner, name, 0);
        return value == null ? Value.UNKNOWN : value;
    }

    /**
     * The field as the JVM finds it: declared by {@code owner}, else by its interfaces, else by its superclass
     * ({@code DialogListDialog.WIDTH_CODEC} is {@code Dialog}'s).
     */
    private Value staticValue(String owner, String name, int depth) {
        Value value = staticInit(owner).statics().get(owner + "." + name);
        if (value != null || depth > 6 || model(owner).isEmpty()) {
            return value;
        }
        for (String type : interfaces(owner)) {
            Value inherited = staticValue(type, name, depth + 1);
            if (inherited != null) {
                return inherited;
            }
        }
        return superclass(owner).map(type -> staticValue(type, name, depth + 1)).orElse(null);
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }
}

/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.provider;

import java.util.EnumMap;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.core.Registry;

/**
 * Types registered in loops: {@code DensityFunctions.bootstrap} over {@code SimpleDensityFunction.values()} (getters)
 * and {@code UnaryFunction.Type.values()} (fields), {@code ActionTypes.bootstrap} over a map built from
 * {@code ClickEvent.Action.class.getEnumConstants()}, guarded by a check the reader does not follow.
 */
public final class LoopedTypes {

    public enum Rounding {
        FLOOR("floor"),
        CEIL("ceil");

        private final String id;
        private final Object codec;

        Rounding(String id) {
            this.id = id;
            this.codec = Constant.CODEC;
        }

        public String id() {
            return id;
        }

        public Object codec() {
            return codec;
        }
    }

    public enum Unary {
        ABS("abs");

        final String id;
        final Object codec;

        Unary(String id) {
            this.id = id;
            this.codec = Constant.CODEC;
        }
    }

    public enum Action {
        OPEN_URL("open_url", true),
        OPEN_FILE("open_file", false);

        private final String name;
        private final boolean allowFromServer;
        private final Object codec;

        Action(String name, boolean allowFromServer) {
            this.name = name;
            this.allowFromServer = allowFromServer;
            this.codec = Constant.CODEC;
        }

        public String getSerializedName() {
            return name;
        }

        public boolean isAllowedFromServer() {
            return allowFromServer;
        }

        public Object valueCodec() {
            return codec;
        }
    }

    public static final Map<Action, Object> WRAPPED_CODECS = Util.make(() -> {
        Map<Action, Object> map = new EnumMap<>(Action.class);
        for (Action action : Action.class.getEnumConstants()) {
            if (action.isAllowedFromServer()) {
                map.put(action, action.valueCodec());
            }
        }
        return map;
    });

    public static Object bootstrap(Registry<Object> registry) {
        for (Rounding rounding : Rounding.values()) {
            register(registry, rounding.id(), rounding.codec());
        }
        for (Unary unary : Unary.values()) {
            Registry.register(registry, unary.id, unary.codec);
        }
        return null;
    }

    public static Object actions(Registry<Object> registry) {
        WRAPPED_CODECS.forEach((action, codec) -> Registry.register(registry, action.getSerializedName(), codec));
        return null;
    }

    private static Object register(Registry<Object> registry, String name, Object codec) {
        return Registry.register(registry, name, codec);
    }
}

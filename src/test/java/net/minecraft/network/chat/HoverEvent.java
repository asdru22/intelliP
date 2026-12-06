/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.network.chat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public interface HoverEvent {

    Codec<HoverEvent> CODEC = Action.CODEC.dispatch("action", HoverEvent::action, Action::codec);

    Action action();

    enum Action {
        SHOW_TEXT("show_text", ShowText.CODEC);

        public static final Codec<Action> CODEC = new Codec<>() { };

        private final String name;
        private final MapCodec<? extends HoverEvent> codec;

        Action(String name, MapCodec<? extends HoverEvent> codec) {
            this.name = name;
            this.codec = codec;
        }

        public MapCodec<? extends HoverEvent> codec() {
            return codec;
        }
    }

    record ShowText(Object value) implements HoverEvent {

        public static final MapCodec<ShowText> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ComponentSerialization.CODEC.fieldOf("value").forGetter(ShowText::value)));

        @Override
        public Action action() {
            return Action.SHOW_TEXT;
        }
    }
}

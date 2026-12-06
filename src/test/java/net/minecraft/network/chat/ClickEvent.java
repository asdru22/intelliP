/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.network.chat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public interface ClickEvent {

    Codec<ClickEvent> CODEC = Action.CODEC.dispatch("action", ClickEvent::action, Action::codec);

    Action action();

    enum Action {
        OPEN_URL("open_url", OpenUrl.CODEC),
        RUN_COMMAND("run_command", RunCommand.CODEC);

        public static final Codec<Action> CODEC = new Codec<>() { };

        private final String name;
        private final MapCodec<? extends ClickEvent> codec;

        Action(String name, MapCodec<? extends ClickEvent> codec) {
            this.name = name;
            this.codec = codec;
        }

        public MapCodec<? extends ClickEvent> codec() {
            return codec;
        }
    }

    record OpenUrl(String url) implements ClickEvent {

        public static final MapCodec<OpenUrl> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("url").forGetter(OpenUrl::url)));

        @Override
        public Action action() {
            return Action.OPEN_URL;
        }
    }

    record RunCommand(String command) implements ClickEvent {

        public static final MapCodec<RunCommand> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("command").forGetter(RunCommand::command)));

        @Override
        public Action action() {
            return Action.RUN_COMMAND;
        }
    }
}

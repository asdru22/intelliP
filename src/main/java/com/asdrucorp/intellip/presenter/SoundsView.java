package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.sounds.SoundEntry;
import com.asdrucorp.intellip.language.sounds.SoundEvent;

import java.util.List;

/**
 * A passive, structured view of a resource pack's {@code sounds.json}, shown instead of the editor in Structured mode:
 * the file's sound events as a list to filter, the selected one's subtitle and sounds as a form, and a + button that
 * builds a new event (name, subtitle, sounds picked from the project and the game) before it is written. It renders what
 * it is told and reports every edit as a whole event.
 */
public interface SoundsView {

    /** How {@code sounds.json} is shown: its raw JSON in the editor, or the structured view. */
    enum Mode { RAW, STRUCTURED }

    /** A sound the picker offers. */
    record SoundChoice(String name, Source source, String detail) {

        /** Where it comes from, which also says whether it is a file or an event. */
        public enum Source {
            PROJECT_FILE("Project file"), PROJECT_EVENT("Project event"),
            VANILLA_FILE("Vanilla file"), VANILLA_EVENT("Vanilla event");

            private final String label;

            Source(String label) {
                this.label = label;
            }

            public String label() {
                return label;
            }

            public boolean event() {
                return this == PROJECT_EVENT || this == VANILLA_EVENT;
            }
        }

        /** What it becomes in a {@code sounds} list. */
        public SoundEntry entry() {
            return SoundEntry.of(name, source.event());
        }
    }

    /**
     * What the event forms complete.
     *
     * @param namespace           the open file's namespace
     * @param eventNames          names a new event of this file may take: the vanilla events, when the file is
     *                            {@code minecraft}'s (redefining them); else empty
     * @param projectTranslations translation keys the project's resource packs translate
     * @param vanillaTranslations the game's own subtitle keys
     */
    record Suggestions(String namespace, List<String> eventNames, List<String> projectTranslations,
                       List<String> vanillaTranslations) {

        public static final Suggestions EMPTY = new Suggestions("", List.of(), List.of(), List.of());
    }

    interface Listener {
        void onModeSelected(Mode mode);

        /** What is wrong with {@code name} as the name of an event that was {@code original} (null: a new one), or null. */
        String nameProblem(String name, String original);

        /** The user built a new event with the + button. */
        void onEventCreated(SoundEvent event);

        /** The user edited the event that was named {@code original} (it may be renamed too). */
        void onEventChanged(String original, SoundEvent event);

        /** The user asked to delete the event named {@code name}. */
        void onEventDeleted(String name);

        /** Play {@code sound} (a file, or one of an event's sounds); whatever plays stops. */
        void onPreview(SoundEntry sound);

        void onStopPreview();

        /** Open the translation of the subtitle {@code key}, or add one if the project has none. */
        void onTranslationRequested(String key);

        /** Show the event named {@code name} in the raw JSON. */
        void onShowInRaw(String name);
    }

    void setListener(Listener listener);

    /** Shows or hides the Raw / Structured switch; {@code description} names the file, for its tooltip. */
    void setModeSwitch(boolean visible, String description);

    /** Lays out the editor area and selects {@code mode} in the switch. */
    void showMode(Mode mode);

    /**
     * Shows the file's events, keeping the selection on the same event where it still exists.
     *
     * @param editable false while the file has JSON errors: everything is shown, nothing can be changed
     */
    void showEvents(List<SoundEvent> events, boolean editable);

    /** Selects the event named {@code name} and shows its form. */
    void select(String name);

    /** A short line above the events, e.g. that the file has JSON errors; null hides it. */
    void setNotice(String notice);

    void setSuggestions(Suggestions suggestions);

    /**
     * What the sound picker offers.
     *
     * @param status null once loaded; else what is still missing, shown in the picker ("Reading the game's sounds…")
     */
    void setSoundChoices(List<SoundChoice> choices, String status);

    /** {@code sound} is playing now (its play button shows stop); null when nothing plays. */
    void showPreviewing(SoundEntry sound);

    /** Asks a yes/no question; blocks until answered. */
    boolean confirm(String title, String message, String confirmLabel);

    void applyTheme(Theme theme);
}

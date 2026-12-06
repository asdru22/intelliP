package com.asdrucorp.intellip.language.sounds;

import java.util.List;

/**
 * One sound event of a {@code sounds.json}: its name (the key, without namespace: the file's folder is the namespace)
 * and what the game reads under it.
 *
 * @param name     the event's name, {@code entity.demo.roar}
 * @param replace  whether it replaces the sounds lower resource packs define for the event instead of adding to them
 * @param subtitle the translation key of its subtitle, or null for none
 * @param sounds   the files and events it plays, one picked at random by weight
 */
public record SoundEvent(String name, boolean replace, String subtitle, List<SoundEntry> sounds) {

    public SoundEvent {
        name = name == null ? "" : name;
        subtitle = subtitle == null || subtitle.isBlank() ? null : subtitle;
        sounds = List.copyOf(sounds);
    }

    public SoundEvent withName(String newName) {
        return new SoundEvent(newName, replace, subtitle, sounds);
    }

    public SoundEvent withReplace(boolean newReplace) {
        return new SoundEvent(name, newReplace, subtitle, sounds);
    }
}

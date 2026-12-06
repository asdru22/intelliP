package com.asdrucorp.intellip.language.sounds;

/**
 * One element of a sound event's {@code sounds} list in {@code sounds.json}: a sound file, or another sound event, with
 * the settings the game reads for it. A field left null is not written, so the game uses its default.
 *
 * @param name                the sound file below {@code assets/<namespace>/sounds/} without {@code .ogg}
 *                            ({@code minecraft:mob/zombie/say1}), or a sound event ({@code minecraft:entity.zombie.ambient})
 * @param event               whether {@code name} is a sound event ({@code "type": "event"}) rather than a file
 * @param volume              0 to 1, default 1
 * @param pitch               default 1
 * @param weight              how likely this one is picked among the event's sounds, default 1
 * @param stream              whether the game streams it from disk (long sounds, music), default false
 * @param attenuationDistance how far away it is heard, in blocks, default 16
 * @param preload             whether the game loads it with the resource pack rather than on first play, default false
 */
public record SoundEntry(String name, boolean event, Double volume, Double pitch, Integer weight, Boolean stream,
                         Integer attenuationDistance, Boolean preload) {

    public SoundEntry {
        name = name == null ? "" : name;
    }

    /** A sound file, or an event, with every setting at the game's default. */
    public static SoundEntry of(String name, boolean event) {
        return new SoundEntry(name, event, null, null, null, null, null, null);
    }

    /** Whether nothing but a file's name is set, so it is written as a plain string. */
    public boolean plain() {
        return !event && volume == null && pitch == null && weight == null && stream == null
                && attenuationDistance == null && preload == null;
    }

    public SoundEntry withName(String newName) {
        return new SoundEntry(newName, event, volume, pitch, weight, stream, attenuationDistance, preload);
    }

    public SoundEntry withEvent(boolean newEvent) {
        return new SoundEntry(name, newEvent, volume, pitch, weight, stream, attenuationDistance, preload);
    }

    public SoundEntry withVolume(Double newVolume) {
        return new SoundEntry(name, event, newVolume, pitch, weight, stream, attenuationDistance, preload);
    }

    public SoundEntry withPitch(Double newPitch) {
        return new SoundEntry(name, event, volume, newPitch, weight, stream, attenuationDistance, preload);
    }

    public SoundEntry withWeight(Integer newWeight) {
        return new SoundEntry(name, event, volume, pitch, newWeight, stream, attenuationDistance, preload);
    }

    public SoundEntry withStream(Boolean newStream) {
        return new SoundEntry(name, event, volume, pitch, weight, newStream, attenuationDistance, preload);
    }

    public SoundEntry withAttenuationDistance(Integer distance) {
        return new SoundEntry(name, event, volume, pitch, weight, stream, distance, preload);
    }

    public SoundEntry withPreload(Boolean newPreload) {
        return new SoundEntry(name, event, volume, pitch, weight, stream, attenuationDistance, newPreload);
    }
}

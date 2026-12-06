/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.inventory;

import net.minecraft.Util;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

public final class SlotRanges {

    private static final List<String> SLOTS = Util.make(new ArrayList<>(), list -> {
        addSingleSlot(list, "contents", 0);
        addSlotRange(list, "hotbar.", 0, 9);
        addSingleSlot(list, "weapon.mainhand", 98);
    });

    private static void addSingleSlot(List<String> list, String name, int slot) {
        list.add(name);
    }

    private static void addSlotRange(List<String> list, String prefix, int start, int size) {
        for (int i = 0; i < size; i++) {
            list.add(prefix + i);
        }
        list.add(prefix + "*");
    }

    public static Stream<String> allNames() {
        return SLOTS.stream();
    }

    public static Stream<String> singleSlotNames() {
        return SLOTS.stream().filter(name -> !name.endsWith("*"));
    }
}

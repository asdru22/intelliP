/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.server.level;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.ValueInput;

public class ServerPlayer extends Player {

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        input.getString("playerGameType");
    }
}

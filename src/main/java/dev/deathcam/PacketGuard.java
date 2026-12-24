package dev.deathcam;

import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.world.InteractionResult;

/**
 * While you are a ghost / freecam, your real (dead) player must not talk to the server about what you do here. Clicking
 * would otherwise send "attack block", "attack entity", "use block" and "use entity" packets for a player the server
 * knows is dead, aimed at blocks you only broke locally and at ghost entities (whose ids do not exist on the server).
 * Those are exactly the odd packets an anti-cheat looks for. Everything this mod does stays on your screen, so these
 * vanilla actions are cancelled before they are sent.
 */
public final class PacketGuard {
    private PacketGuard() {}

    public static void init() {
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) ->
                level.isClientSide() && DeathCam.isActive() ? InteractionResult.FAIL : InteractionResult.PASS);
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                level.isClientSide() && DeathCam.isActive() ? InteractionResult.FAIL : InteractionResult.PASS);
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                level.isClientSide() && DeathCam.isActive() ? InteractionResult.FAIL : InteractionResult.PASS);
        // Right click at thin air. Without this, vanilla also used the item on the dead player while the button was
        // held: armor you had just swapped off was put on the hidden body, and eating lost its animation.
        UseItemCallback.EVENT.register((player, level, hand) ->
                level.isClientSide() && DeathCam.isActive() ? InteractionResult.FAIL : InteractionResult.PASS);
        UseBlockCallback.EVENT.register((player, level, hand, hit) ->
                level.isClientSide() && DeathCam.isActive() ? InteractionResult.FAIL : InteractionResult.PASS);
    }
}

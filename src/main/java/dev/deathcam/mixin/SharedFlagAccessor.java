package dev.deathcam.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Entity.class)
public interface SharedFlagAccessor {
	@Invoker("setSharedFlag")
	void deathcam$setSharedFlag(int flag, boolean on);
}

package dev.deathcam.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntity.class)
public interface UseItemAccessor {
	@Accessor("useItemRemaining")
	void deathcam$setUseRemaining(int ticks);

	@Invoker("setLivingEntityFlag")
	void deathcam$setFlag(int bit, boolean on);
}

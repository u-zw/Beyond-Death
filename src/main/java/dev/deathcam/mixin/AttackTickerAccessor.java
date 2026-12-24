package dev.deathcam.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LivingEntity.class)
public interface AttackTickerAccessor {
	@Accessor("attackStrengthTicker")
	int deathcam$getAttackTicker();

	@Accessor("attackStrengthTicker")
	void deathcam$setAttackTicker(int ticks);
}

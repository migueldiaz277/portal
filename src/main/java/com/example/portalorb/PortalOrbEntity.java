package com.example.portalorb;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;

/**
 * Bola portal. Memakai tipe entity Snowball bawaan (jadi tidak perlu renderer sendiri),
 * tapi tampil sebagai item Portal Orb dan menjalankan logika portal saat kena sesuatu.
 */
public class PortalOrbEntity extends Snowball {
	public PortalOrbEntity(ServerLevel level, LivingEntity owner, ItemStack stack) {
		super(level, owner, stack);
	}

	@Override
	protected void onHit(HitResult hitResult) {
		if (this.level() instanceof ServerLevel serverLevel && this.getOwner() instanceof ServerPlayer player) {
			PortalManager.handleHit(serverLevel, player, hitResult, this.getDeltaMovement());
		}
		super.onHit(hitResult);
	}
}

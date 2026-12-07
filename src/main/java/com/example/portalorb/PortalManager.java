package com.example.portalorb;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Logika portal per pemain:
 *  lemparan 1 -> buka portal 1 (biru)
 *  lemparan 2 -> buka portal 2 (oranye), terhubung ke portal 1
 *  lemparan 3 -> portal 1 ditutup (portal 2 tetap ada dan jadi "portal pertama" berikutnya)
 *  lemparan 4 -> buka portal baru yang terhubung ke portal yang tersisa, dst.
 */
public final class PortalManager {
	/** Setengah lebar dan setengah tinggi portal (total sekitar 2.3 x 3.4 blok). */
	static final double HW = 1.15;
	static final double HH = 1.7;
	static final int TELEPORT_COOLDOWN = 30;

	public record Portal(ResourceKey<Level> dim, Vec3 base, double nx, double nz) {
		Vec3 center() {
			return base.add(0.0, HH, 0.0);
		}
	}

	static final class PortalPair {
		Portal first;
		Portal second;
	}

	private static final Map<UUID, PortalPair> PAIRS = new HashMap<>();
	private static final Map<UUID, Long> LAST_TELEPORT = new HashMap<>();

	private PortalManager() {
	}

	public static void clear() {
		PAIRS.clear();
		LAST_TELEPORT.clear();
	}

	// ------------------------------------------------------------ lemparan kena sesuatu

	public static void handleHit(ServerLevel level, ServerPlayer owner, HitResult hit, Vec3 velocity) {
		PortalPair pair = PAIRS.computeIfAbsent(owner.getUUID(), k -> new PortalPair());
		MinecraftServer server = level.getServer();

		if (pair.first != null && pair.second != null) {
			// Lemparan ketiga: tutup portal 1.
			ServerLevel oldLevel = server.getLevel(pair.first.dim());
			if (oldLevel != null) {
				closeEffect(oldLevel, pair.first);
			}
			pair.first = pair.second;
			pair.second = null;
			return;
		}

		Portal portal = createPortal(level, hit, velocity);
		if (portal == null) {
			return;
		}
		if (pair.first == null) {
			pair.first = portal;
		} else {
			pair.second = portal;
		}
		openEffect(level, portal);
	}

	private static Portal createPortal(ServerLevel level, HitResult hit, Vec3 velocity) {
		Vec3 loc = hit.getLocation();

		if (hit instanceof BlockHitResult blockHit && blockHit.getDirection().getAxis().isHorizontal()) {
			// Kena dinding: portal menempel di dinding, berdiri di tanah di bawahnya.
			Direction face = blockHit.getDirection();
			double nx = face.getStepX();
			double nz = face.getStepZ();
			Vec3 pos = loc.add(nx * 0.05, 0.0, nz * 0.05);

			BlockPos front = BlockPos.containing(pos.x + nx * 0.5, loc.y, pos.z + nz * 0.5);
			int y = front.getY();
			for (int i = 0; i < 6; i++) {
				BlockPos below = new BlockPos(front.getX(), y - 1, front.getZ());
				if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
					break;
				}
				y--;
			}
			return new Portal(level.dimension(), new Vec3(pos.x, y, pos.z), nx, nz);
		}

		// Kena lantai, langit-langit, atau makhluk: portal berdiri menghadap pelempar.
		double hx = -velocity.x;
		double hz = -velocity.z;
		double len = Math.sqrt(hx * hx + hz * hz);
		if (len < 1.0E-4) {
			hx = 0.0;
			hz = 1.0;
			len = 1.0;
		}
		double y = loc.y;
		if (hit instanceof BlockHitResult blockHit && blockHit.getDirection() == Direction.DOWN) {
			y = loc.y - 2.0 * HH;
		}
		return new Portal(level.dimension(), new Vec3(loc.x, y, loc.z), hx / len, hz / len);
	}

	// ------------------------------------------------------------ tick (gambar + teleport)

	public static void tick(MinecraftServer server) {
		int tick = server.getTickCount();

		if (tick % 3 == 0) {
			for (PortalPair pair : PAIRS.values()) {
				drawPortal(server, pair.first, true, tick);
				drawPortal(server, pair.second, false, tick);
			}
		}

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.isSpectator()) {
				continue;
			}
			Long last = LAST_TELEPORT.get(player.getUUID());
			if (last != null && tick - last < TELEPORT_COOLDOWN) {
				continue;
			}
			for (PortalPair pair : PAIRS.values()) {
				if (pair.first == null || pair.second == null) {
					continue;
				}
				if (tryEnter(server, player, pair.first, pair.second, tick)
						|| tryEnter(server, player, pair.second, pair.first, tick)) {
					break;
				}
			}
		}
	}

	private static boolean tryEnter(MinecraftServer server, ServerPlayer player, Portal from, Portal to, int tick) {
		if (!player.level().dimension().equals(from.dim())) {
			return false;
		}
		Vec3 c = from.center();
		double rx = player.getX() - c.x;
		double rz = player.getZ() - c.z;
		double dn = rx * from.nx() + rz * from.nz();
		double dt = rx * -from.nz() + rz * from.nx();
		double dv = player.getY() + player.getBbHeight() * 0.5 - c.y;

		if (Math.abs(dn) > 0.6) {
			return false;
		}
		double e = (dt / HW) * (dt / HW) + (dv / HH) * (dv / HH);
		if (e > 1.0) {
			return false;
		}

		ServerLevel target = server.getLevel(to.dim());
		if (target == null) {
			return false;
		}

		Vec3 dest = to.base().add(to.nx() * 1.0, 0.0, to.nz() * 1.0);
		float yaw = (float) Math.toDegrees(Math.atan2(-to.nx(), to.nz()));

		ServerLevel fromLevel = server.getLevel(from.dim());
		if (fromLevel != null) {
			fromLevel.playSound(null, c.x, c.y, c.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.5F, 1.3F);
		}
		player.teleportTo(target, dest.x, dest.y, dest.z, Set.of(), yaw, player.getXRot(), true);
		target.playSound(null, dest.x, dest.y + 1.0, dest.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, 1.2F);
		LAST_TELEPORT.put(player.getUUID(), (long) tick);
		return true;
	}

	// ------------------------------------------------------------ visual

	private static void drawPortal(MinecraftServer server, Portal portal, boolean blue, int tick) {
		if (portal == null) {
			return;
		}
		ServerLevel level = server.getLevel(portal.dim());
		if (level == null) {
			return;
		}

		ParticleOptions rim = blue ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.FLAME;
		ParticleOptions glow = blue ? ParticleTypes.END_ROD : ParticleTypes.WAX_ON;
		double t = tick * 0.05;
		Vec3 c = portal.center();
		double tx = -portal.nz();
		double tz = portal.nx();

		// Bingkai luar: bentuk "bunga" 6 lekukan besar, lebar dan tinggi.
		int n = 44;
		for (int i = 0; i < n; i++) {
			double a = 2.0 * Math.PI * i / n;
			double r = 1.0 + 0.14 * Math.cos(6.0 * a);
			put(level, rim, c, tx, tz, HW * r * Math.cos(a), HH * r * Math.sin(a));
		}

		// Cincin dalam bergelombang yang berputar pelan.
		int m = 22;
		for (int i = 0; i < m; i++) {
			double a = 2.0 * Math.PI * i / m;
			double r = 0.60 + 0.10 * Math.cos(3.0 * a - t * 2.0);
			put(level, glow, c, tx, tz, HW * r * Math.cos(a), HH * r * Math.sin(a));
		}

		// Dua lengan spiral santai di tengah.
		for (int arm = 0; arm < 2; arm++) {
			for (int k = 0; k < 8; k++) {
				double s = 0.12 + k * 0.05;
				double a = t * 1.5 + s * 5.0 + arm * Math.PI;
				put(level, glow, c, tx, tz, HW * s * Math.cos(a), HH * s * Math.sin(a));
			}
		}
	}

	private static void put(ServerLevel level, ParticleOptions type, Vec3 c, double tx, double tz, double u, double v) {
		level.sendParticles(type, c.x + tx * u, c.y + v, c.z + tz * u, 1, 0.0, 0.0, 0.0, 0.0);
	}

	private static void openEffect(ServerLevel level, Portal portal) {
		Vec3 c = portal.center();
		level.sendParticles(ParticleTypes.END_ROD, c.x, c.y, c.z, 40, HW * 0.5, HH * 0.5, HW * 0.5, 0.02);
		level.playSound(null, c.x, c.y, c.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 0.8F);
		level.playSound(null, c.x, c.y, c.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.4F, 1.5F);
	}

	private static void closeEffect(ServerLevel level, Portal portal) {
		Vec3 c = portal.center();
		level.sendParticles(ParticleTypes.POOF, c.x, c.y, c.z, 30, HW * 0.5, HH * 0.5, HW * 0.5, 0.02);
		level.playSound(null, c.x, c.y, c.z, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.6F, 1.6F);
	}
}

package org.cloudandx.cubic_bigint.mixin.light;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectList;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.util.thread.ConsecutiveExecutor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.light.CubicLevelLightEngine;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.cloudandx.cubic_bigint.mc.CubicLevelLightAccess;
import org.cloudandx.cubic_bigint.mc.CubicThreadedLightAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Registers non-empty extra vertical sections during initializeLight and drains light tasks on origin rebase. */
@Mixin(ThreadedLevelLightEngine.class)
public abstract class ThreadedLevelLightEngineMixin implements CubicThreadedLightAccess {
	@Shadow
	@Final
	private ConsecutiveExecutor consecutiveExecutor;

	@Shadow
	@Final
	private ObjectList<?> lightTasks;

	@Shadow
	@Final
	private AtomicBoolean scheduled;

	@Shadow
	public abstract void updateSectionStatus(SectionPos pos, boolean sectionEmpty);

	@Inject(method = "initializeLight", at = @At("HEAD"))
	private void cubicBigInt$initializeExtraSections(
		ChunkAccess chunk,
		boolean lighted,
		CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir
	) {
		Int2ObjectMap<LevelChunkSection> extra = CubicChunkAccess.of(chunk).cubicBigInt$extraSectionsView();
		if (extra.isEmpty()) {
			return;
		}
		ChunkPos pos = chunk.getPos();
		for (Int2ObjectMap.Entry<LevelChunkSection> entry : extra.int2ObjectEntrySet()) {
			LevelChunkSection section = entry.getValue();
			if (section != null && !section.hasOnlyAir()) {
				int sectionY = chunk.getSectionYFromSectionIndex(entry.getIntKey());
				this.updateSectionStatus(SectionPos.of(pos, sectionY), false);
			}
		}
	}

	@Override
	public void cubicBigInt$drainAndClearForOriginRebase() {
		CubicLevelLightEngine cubicLight = CubicLevelLightAccess.of((LevelLightEngine) (Object) this);
		CompletableFuture<Void> done = new CompletableFuture<>();
		this.consecutiveExecutor.schedule(() -> {
			try {
				this.lightTasks.clear();
				if (cubicLight != null) {
					cubicLight.clearAll();
				}
				this.scheduled.set(false);
			} finally {
				done.complete(null);
			}
		});
		try {
			done.get(5L, TimeUnit.SECONDS);
		} catch (Exception ex) {
			CubicBigInt.LOGGER.warn("Timed out draining light executor during origin rebase; forcing clear", ex);
			if (cubicLight != null) {
				cubicLight.clearAll();
			}
		}
	}
}

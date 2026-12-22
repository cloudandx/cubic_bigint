package org.cloudandx.cubic_bigint.mixin.chunk;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.FileUtil;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionFileStorage;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.mc.CubicRegionFileStorageAccess;
import org.cloudandx.cubic_bigint.storage.BigRegionFileNaming;
import org.cloudandx.cubic_bigint.storage.ChunkNbtRebaser;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Routes RegionFileStorage I/O to big-coord region files under a non-zero origin and rebases chunk NBT. */
@Mixin(RegionFileStorage.class)
public abstract class RegionFileStorageMixin implements CubicRegionFileStorageAccess {
	@Unique
	private static final int MAX_BIG_REGION_CACHE = 64;

	@Shadow
	@Final
	private Long2ObjectLinkedOpenHashMap<Optional<RegionFile>> regionCache;

	@Shadow
	@Final
	private RegionStorageInfo info;

	@Shadow
	@Final
	private Path folder;

	@Shadow
	@Final
	private boolean sync;

	@Unique
	private final LinkedHashMap<BigRegionFileNaming.SparseRegionKey, Optional<RegionFile>> cubicBigInt$bigRegionCache =
		new LinkedHashMap<>(32, 0.75F, true);

	@Inject(method = "getRegionFile", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getRebasedRegionFile(
		ChunkPos pos,
		boolean create,
		CallbackInfoReturnable<@Nullable RegionFile> cir
	) throws IOException {
		BigOriginAnchor origin = BigOriginManager.getServerOrigin(this.info.dimension());
		if (origin.isZero()) {
			return;
		}
		SparseBigInt realRx = origin.toWorldSparseRegionX(pos.getRegionX());
		SparseBigInt realRy = origin.sparseOriginRegionY();
		SparseBigInt realRz = origin.toWorldSparseRegionZ(pos.getRegionZ());
		BigRegionFileNaming.SparseRegionKey cacheKey = BigRegionFileNaming.sparseRegionKey(realRx, realRy, realRz);

		Optional<RegionFile> cached = this.cubicBigInt$bigRegionCache.get(cacheKey);
		if (cached != null) {
			if (cached.isPresent()) {
				cir.setReturnValue(cached.get());
				return;
			}
			if (!create) {
				cir.setReturnValue(null);
				return;
			}
		}

		Path path = BigRegionFileNaming.resolveRegionPath(this.folder, realRx, realRy, realRz);
		if (!create && !Files.isRegularFile(path)) {
			cubicBigInt$cacheBigRegion(cacheKey, Optional.empty());
			cir.setReturnValue(null);
			return;
		}

		Path externalDir = path.getParent() != null ? path.getParent() : this.folder;
		FileUtil.createDirectoriesSafe(externalDir);
		RegionFile created = new RegionFile(this.info, path, externalDir, this.sync);
		cubicBigInt$cacheBigRegion(cacheKey, Optional.of(created));
		cir.setReturnValue(created);
	}

	@Inject(method = "write", at = @At("HEAD"))
	private void cubicBigInt$tagRealChunkCoordsOnWrite(
		ChunkPos pos,
		@Nullable CompoundTag value,
		CallbackInfo ci
	) {
		if (value == null) {
			return;
		}
		BigOriginAnchor origin = BigOriginManager.getServerOrigin(this.info.dimension());
		ChunkNbtRebaser.tagOnWrite(value, pos, origin);
	}

	@Inject(method = "read", at = @At("RETURN"), cancellable = true)
	private void cubicBigInt$rebaseChunkCoordsOnRead(
		ChunkPos pos,
		CallbackInfoReturnable<@Nullable CompoundTag> cir
	) {
		CompoundTag tag = cir.getReturnValue();
		if (tag == null) {
			return;
		}
		BigOriginAnchor currentOrigin = BigOriginManager.getServerOrigin(this.info.dimension());
		if (!ChunkNbtRebaser.rebaseOnRead(tag, pos, currentOrigin)) {
			cir.setReturnValue(null);
		}
	}

	@Inject(method = "flush", at = @At("TAIL"))
	private void cubicBigInt$flushBigRegions(CallbackInfo ci) throws IOException {
		for (Optional<RegionFile> entry : this.cubicBigInt$bigRegionCache.values()) {
			if (entry.isPresent()) {
				entry.get().flush();
			}
		}
	}

	@Inject(method = "close", at = @At("TAIL"))
	private void cubicBigInt$closeBigRegions(CallbackInfo ci) throws IOException {
		IOException firstError = cubicBigInt$closeEntries(this.cubicBigInt$bigRegionCache.values());
		this.cubicBigInt$bigRegionCache.clear();
		if (firstError != null) {
			throw firstError;
		}
	}

	@Override
	public void cubicBigInt$closeAndClearCaches() throws IOException {
		IOException firstError = cubicBigInt$closeEntries(this.cubicBigInt$bigRegionCache.values());
		this.cubicBigInt$bigRegionCache.clear();
		IOException vanillaError = cubicBigInt$closeEntries(this.regionCache.values());
		this.regionCache.clear();
		if (firstError == null) {
			firstError = vanillaError;
		} else if (vanillaError != null) {
			firstError.addSuppressed(vanillaError);
		}
		if (firstError != null) {
			throw firstError;
		}
	}

	@Unique
	private static @Nullable IOException cubicBigInt$closeEntries(Iterable<Optional<RegionFile>> entries) {
		IOException firstError = null;
		for (Optional<RegionFile> entry : entries) {
			if (entry.isPresent()) {
				try {
					entry.get().close();
				} catch (IOException ex) {
					if (firstError == null) {
						firstError = ex;
					} else {
						firstError.addSuppressed(ex);
					}
				}
			}
		}
		return firstError;
	}

	@Unique
	private void cubicBigInt$cacheBigRegion(
		BigRegionFileNaming.SparseRegionKey key,
		Optional<RegionFile> entry
	) throws IOException {
		this.cubicBigInt$bigRegionCache.put(key, entry);
		while (this.cubicBigInt$bigRegionCache.size() > MAX_BIG_REGION_CACHE) {
			Iterator<Map.Entry<BigRegionFileNaming.SparseRegionKey, Optional<RegionFile>>> it =
				this.cubicBigInt$bigRegionCache.entrySet().iterator();
			if (!it.hasNext()) {
				break;
			}
			Map.Entry<BigRegionFileNaming.SparseRegionKey, Optional<RegionFile>> eldest = it.next();
			it.remove();
			if (eldest.getValue().isPresent()) {
				eldest.getValue().get().close();
			}
		}
	}
}

package org.cloudandx.cubic_bigint.mc;

import java.util.List;

import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import org.jspecify.annotations.Nullable;

/** Duck interface for syncing extra out-of-range vertical light sections in ClientboundLightUpdatePacketData. */
public interface CubicLightPacketAccess {
	/** Serialized light data for one out-of-range section; null data means an all-zero layer. */
	record ExtraLightEntry(int sectionY, byte @Nullable [] data) {
	}

	List<ExtraLightEntry> cubicBigInt$extraSkySections();

	List<ExtraLightEntry> cubicBigInt$extraBlockSections();

	void cubicBigInt$setExtraSections(List<ExtraLightEntry> sky, List<ExtraLightEntry> block);

	static CubicLightPacketAccess of(ClientboundLightUpdatePacketData data) {
		return (CubicLightPacketAccess) (Object) data;
	}

	/** Thread-local filter override used by ChunkHolderMixin for incremental out-of-range light updates. */
	final class ExtraFilterContext {
		private static final ThreadLocal<PendingFilter> CURRENT = new ThreadLocal<>();

		public record PendingFilter(@Nullable IntSet extraSkyYs, @Nullable IntSet extraBlockYs) {
		}

		private ExtraFilterContext() {
		}

		public static void push(@Nullable IntSet extraSkyYs, @Nullable IntSet extraBlockYs) {
			CURRENT.set(new PendingFilter(extraSkyYs, extraBlockYs));
		}

		public static @Nullable PendingFilter current() {
			return CURRENT.get();
		}

		public static void clear() {
			CURRENT.remove();
		}
	}
}

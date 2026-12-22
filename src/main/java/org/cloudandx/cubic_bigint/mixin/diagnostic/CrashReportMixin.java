package org.cloudandx.cubic_bigint.mixin.diagnostic;

import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.diagnostic.ChunkDiagnosticTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Appends a Cubic BigInt diagnostic snapshot category whenever a CrashReport is created. */
@Mixin(CrashReport.class)
public abstract class CrashReportMixin {
	@Unique
	private static final ThreadLocal<Boolean> CUBIC_BIGINT_IN_DIAGNOSTIC = ThreadLocal.withInitial(() -> Boolean.FALSE);

	@Shadow
	public abstract CrashReportCategory addCategory(String title);

	@Inject(method = "<init>", at = @At("TAIL"))
	private void cubicBigInt$attachDiagnostics(String title, Throwable throwable, CallbackInfo ci) {
		if (Boolean.TRUE.equals(CUBIC_BIGINT_IN_DIAGNOSTIC.get())) {
			return;
		}
		CUBIC_BIGINT_IN_DIAGNOSTIC.set(Boolean.TRUE);
		try {
			String reportText = ChunkDiagnosticTracker.buildDiagnosticReport("CRASH: " + title, 16);
			CubicBigInt.LOGGER.error("\n{}", reportText);
			CrashReportCategory category = this.addCategory("Cubic BigInt Diagnostics");
			category.setDetail("Crash Time", ChunkDiagnosticTracker.formatWallTime(System.currentTimeMillis()));
			category.setDetail("Snapshot", "\n" + reportText);
		} catch (Throwable ignored) {
			// Never interfere with vanilla crash report generation.
		} finally {
			CUBIC_BIGINT_IN_DIAGNOSTIC.set(Boolean.FALSE);
		}
	}
}

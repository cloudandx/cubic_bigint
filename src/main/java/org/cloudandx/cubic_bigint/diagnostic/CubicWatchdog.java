package org.cloudandx.cubic_bigint.diagnostic;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.coord.BigCoordFormat;

/** Daemon watchdog thread that logs diagnostic snapshots and stack traces on server freezes or chunk worker stalls. */
public final class CubicWatchdog {
	private static final long POLL_INTERVAL_MS = 500L;
	private static final long SERVER_FREEZE_THRESHOLD_MS = 3_000L;
	private static final long WORKER_STALL_THRESHOLD_MS = 3_000L;
	private static final long REPORT_COOLDOWN_MS = 5_000L;

	private static final AtomicBoolean STARTED = new AtomicBoolean(false);
	private static volatile long lastFreezeReportMonoMs = 0L;
	private static volatile long lastWorkerStallReportMonoMs = 0L;

	private CubicWatchdog() {
	}

	public static void startIfNeeded() {
		if (!STARTED.compareAndSet(false, true)) {
			return;
		}
		Thread watcher = new Thread(CubicWatchdog::watchLoop, "CubicBigInt-Watchdog");
		watcher.setDaemon(true);
		watcher.setPriority(Thread.MIN_PRIORITY + 1);
		watcher.start();
	}

	private static void watchLoop() {
		while (true) {
			try {
				Thread.sleep(POLL_INTERVAL_MS);
				inspectOnce(ChunkDiagnosticTracker.monotonicMs());
			} catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				return;
			} catch (Throwable t) {
				CubicBigInt.LOGGER.warn("CubicWatchdog poll error", t);
			}
		}
	}

	/** Checks for freeze or worker-stall conditions at nowMonoMs; returns the logged report or null if healthy. */
	public static String inspectOnce(long nowMonoMs) {
		if (!ChunkDiagnosticTracker.isServerRunning() || ChunkDiagnosticTracker.isServerPaused()) {
			return null;
		}

		long lastTickMono = ChunkDiagnosticTracker.lastServerTickMonoMs();
		long serverStallMs = lastTickMono > 0L ? (nowMonoMs - lastTickMono) : 0L;
		if (serverStallMs >= SERVER_FREEZE_THRESHOLD_MS
			&& (nowMonoMs - lastFreezeReportMonoMs) >= REPORT_COOLDOWN_MS) {
			lastFreezeReportMonoMs = nowMonoMs;
			String report = buildFreezeReport("SERVER_FREEZE " + serverStallMs + "ms", nowMonoMs);
			CubicBigInt.LOGGER.error("\n{}", report);
			return report;
		}

		List<ChunkDiagnosticTracker.InFlightOp> active = ChunkDiagnosticTracker.snapshotInFlight();
		ChunkDiagnosticTracker.InFlightOp worst = null;
		long worstElapsed = 0L;
		for (ChunkDiagnosticTracker.InFlightOp op : active) {
			long elapsed = nowMonoMs - op.startMonoMs();
			if (elapsed > worstElapsed) {
				worstElapsed = elapsed;
				worst = op;
			}
		}
		if (worst != null
			&& worstElapsed >= WORKER_STALL_THRESHOLD_MS
			&& (nowMonoMs - lastWorkerStallReportMonoMs) >= REPORT_COOLDOWN_MS) {
			lastWorkerStallReportMonoMs = nowMonoMs;
			String report = buildFreezeReport(
				"CHUNK_WORKER_STALL " + worstElapsed + "ms on " + worst.targetStatus()
					+ " (" + worst.chunkType() + ") world=("
					+ BigCoordFormat.formatSparseInteger(worst.worldChunkX()) + ","
					+ BigCoordFormat.formatSparseInteger(worst.worldChunkZ()) + ")",
				nowMonoMs
			);
			CubicBigInt.LOGGER.error("\n{}", report);
			return report;
		}
		return null;
	}

	public static String buildFreezeReport(String reason, long nowMonoMs) {
		StringBuilder sb = new StringBuilder(2048);
		sb.append(ChunkDiagnosticTracker.buildDiagnosticReport(reason, 20));

		Thread server = ChunkDiagnosticTracker.serverThread();
		if (server != null && server.isAlive()) {
			appendThreadStack(sb, "Server thread", server);
		}

		Set<Long> workerIds = new HashSet<>();
		for (ChunkDiagnosticTracker.InFlightOp op : ChunkDiagnosticTracker.snapshotInFlight()) {
			if ((nowMonoMs - op.startMonoMs()) >= 1_000L) {
				workerIds.add(op.threadId());
			}
		}
		if (!workerIds.isEmpty()) {
			for (Thread t : Thread.getAllStackTraces().keySet()) {
				if (workerIds.contains(t.threadId()) && t != server) {
					appendThreadStack(sb, "Stalled worker thread", t);
				}
			}
		}
		return sb.toString();
	}

	private static void appendThreadStack(StringBuilder sb, String label, Thread thread) {
		sb.append(label).append(" '").append(thread.getName()).append("' [").append(thread.getState()).append("]:\n");
		StackTraceElement[] stack = thread.getStackTrace();
		int limit = Math.min(stack.length, 24);
		for (int i = 0; i < limit; i++) {
			sb.append("    at ").append(stack[i]).append('\n');
		}
		if (stack.length > limit) {
			sb.append("    ... ").append(stack.length - limit).append(" more frames\n");
		}
	}

	public static void resetCooldownsForTesting() {
		lastFreezeReportMonoMs = 0L;
		lastWorkerStallReportMonoMs = 0L;
	}
}

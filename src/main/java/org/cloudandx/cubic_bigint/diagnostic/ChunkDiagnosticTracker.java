package org.cloudandx.cubic_bigint.diagnostic;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.cloudandx.cubic_bigint.coord.BigCoordFormat;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.jspecify.annotations.Nullable;

/** Ring buffer and in-flight tracker for chunk operations, origin rebases, teleports, and tick heartbeats. */
public final class ChunkDiagnosticTracker {
	private static final int HISTORY_CAPACITY = 64;
	private static final DateTimeFormatter TIME_FMT =
		DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.ROOT).withZone(ZoneId.systemDefault());

	public record InFlightOp(
		long id,
		String kind,
		String dimension,
		int localChunkX,
		int localChunkZ,
		SparseBigInt worldChunkX,
		SparseBigInt worldChunkZ,
		String targetStatus,
		String chunkType,
		String persistedStatus,
		String threadName,
		long threadId,
		long startWallMs,
		long startMonoMs
	) {
		public String format(long nowMonoMs) {
			long elapsedMs = Math.max(0L, nowMonoMs - this.startMonoMs);
			return String.format(
				Locale.ROOT,
				"[%s] %s %s local=(%d,%d) world=(%s,%s) status=%s type=%s persisted=%s thread=%s elapsed=%dms (started %s)",
				this.dimension,
				this.kind,
				this.targetStatus,
				this.localChunkX,
				this.localChunkZ,
				BigCoordFormat.formatSparseInteger(this.worldChunkX),
				BigCoordFormat.formatSparseInteger(this.worldChunkZ),
				this.targetStatus,
				this.chunkType,
				this.persistedStatus,
				this.threadName,
				elapsedMs,
				formatWallTime(this.startWallMs)
			);
		}
	}

	public record CompletedEvent(
		long wallMs,
		String summary
	) {
		public String format() {
			return "[" + formatWallTime(this.wallMs) + "] " + this.summary;
		}
	}

	private static final AtomicLong OP_IDS = new AtomicLong(1L);
	private static final ConcurrentHashMap<Long, InFlightOp> IN_FLIGHT = new ConcurrentHashMap<>();
	private static final CompletedEvent[] HISTORY = new CompletedEvent[HISTORY_CAPACITY];
	private static final AtomicInteger HISTORY_WRITE_IDX = new AtomicInteger(0);

	private static final ConcurrentHashMap<String, String> PLAYER_SNAPSHOTS = new ConcurrentHashMap<>();
	private static volatile long lastServerTickWallMs = 0L;
	private static volatile long lastServerTickMonoMs = 0L;
	private static volatile @Nullable Thread serverThread;
	private static volatile boolean serverRunning;
	private static volatile boolean serverPaused;

	private ChunkDiagnosticTracker() {
	}

	public static void markServerRunning(boolean running, @Nullable Thread thread) {
		serverRunning = running;
		serverPaused = false;
		if (running) {
			serverThread = thread;
			long nowWall = System.currentTimeMillis();
			long nowMono = monotonicMs();
			lastServerTickWallMs = nowWall;
			lastServerTickMonoMs = nowMono;
			recordEvent("SERVER_START thread=" + (thread != null ? thread.getName() : "unknown"));
		} else {
			recordEvent("SERVER_STOP");
			IN_FLIGHT.clear();
			PLAYER_SNAPSHOTS.clear();
			serverThread = null;
		}
	}

	public static void recordServerTickHeartbeat(Thread currentThread) {
		serverThread = currentThread;
		serverRunning = true;
		serverPaused = false;
		lastServerTickWallMs = System.currentTimeMillis();
		lastServerTickMonoMs = monotonicMs();
	}

	public static void setServerPaused(boolean paused) {
		serverPaused = paused;
		if (paused) {
			lastServerTickWallMs = System.currentTimeMillis();
			lastServerTickMonoMs = monotonicMs();
		}
	}

	public static boolean isServerPaused() {
		return serverPaused;
	}

	public static void recordPlayerPosition(
		String playerName,
		ResourceKey<Level> dimension,
		BigVec3 bigPos,
		double localX,
		double localY,
		double localZ,
		BigOriginAnchor origin
	) {
		recordPlayerSparsePosition(playerName, dimension, SparseVec3.of(bigPos), localX, localY, localZ, origin);
	}

	public static void recordPlayerSparsePosition(
		String playerName,
		ResourceKey<Level> dimension,
		SparseVec3 sparsePos,
		double localX,
		double localY,
		double localZ,
		BigOriginAnchor origin
	) {
		PLAYER_SNAPSHOTS.put(
			playerName,
			String.format(
				Locale.ROOT,
				"%s dim=%s big=%s local=(%.2f, %.2f, %.2f) origin=%s",
				playerName,
				dimension.identifier(),
				BigCoordFormat.formatSparseVec3(sparsePos),
				localX,
				localY,
				localZ,
				origin.toCompactString()
			)
		);
	}

	public static long beginChunkStep(
		ResourceKey<Level> dimension,
		ChunkPos localPos,
		ChunkStatus targetStatus,
		@Nullable ChunkAccess existingChunk
	) {
		long id = OP_IDS.getAndIncrement();
		BigOriginAnchor origin = BigOriginManager.getServerOrigin(dimension);
		Thread current = Thread.currentThread();
		String chunkType = describeChunkType(existingChunk);
		String persisted = existingChunk != null ? existingChunk.getPersistedStatus().getName() : "none";
		InFlightOp op = new InFlightOp(
			id,
			"STEP",
			dimension.identifier().toString(),
			localPos.x(),
			localPos.z(),
			origin.toWorldSparseChunkX(localPos.x()),
			origin.toWorldSparseChunkZ(localPos.z()),
			targetStatus.getName(),
			chunkType,
			persisted,
			current.getName(),
			current.threadId(),
			System.currentTimeMillis(),
			monotonicMs()
		);
		IN_FLIGHT.put(id, op);
		return id;
	}

	public static void endChunkStep(long opId, @Nullable ChunkAccess resultChunk, @Nullable Throwable error) {
		InFlightOp op = IN_FLIGHT.remove(opId);
		if (op == null) {
			return;
		}
		long elapsed = Math.max(0L, monotonicMs() - op.startMonoMs());
		String outType = resultChunk != null ? describeChunkType(resultChunk) : op.chunkType();
		if (error != null) {
			recordEvent(String.format(
				Locale.ROOT,
				"STEP_FAILED dim=%s local=(%d,%d) world=(%s,%s) status=%s type=%s elapsed=%dms thread=%s error=%s",
				op.dimension(),
				op.localChunkX(),
				op.localChunkZ(),
				BigCoordFormat.formatSparseInteger(op.worldChunkX()),
				BigCoordFormat.formatSparseInteger(op.worldChunkZ()),
				op.targetStatus(),
				outType,
				elapsed,
				op.threadName(),
				error.getClass().getSimpleName() + ": " + error.getMessage()
			));
		} else {
			recordEvent(String.format(
				Locale.ROOT,
				"STEP_OK dim=%s local=(%d,%d) world=(%s,%s) status=%s type=%s elapsed=%dms thread=%s",
				op.dimension(),
				op.localChunkX(),
				op.localChunkZ(),
				BigCoordFormat.formatSparseInteger(op.worldChunkX()),
				BigCoordFormat.formatSparseInteger(op.worldChunkZ()),
				op.targetStatus(),
				outType,
				elapsed,
				op.threadName()
			));
		}
	}

	public static void recordEvent(String summary) {
		int slot = Math.floorMod(HISTORY_WRITE_IDX.getAndIncrement(), HISTORY_CAPACITY);
		HISTORY[slot] = new CompletedEvent(System.currentTimeMillis(), summary);
	}

	/** Drops tracked in-flight chunk ops for dimension when an origin rebase cancels outgoing tasks. */
	public static void clearInFlightForDimension(ResourceKey<Level> dimension) {
		String dimId = dimension.identifier().toString();
		IN_FLIGHT.entrySet().removeIf(entry -> dimId.equals(entry.getValue().dimension()));
	}

	public static boolean isServerRunning() {
		return serverRunning;
	}

	public static long lastServerTickWallMs() {
		return lastServerTickWallMs;
	}

	public static long lastServerTickMonoMs() {
		return lastServerTickMonoMs;
	}

	public static @Nullable Thread serverThread() {
		return serverThread;
	}

	public static List<InFlightOp> snapshotInFlight() {
		List<InFlightOp> list = new ArrayList<>(IN_FLIGHT.values());
		list.sort(Comparator.comparingLong(InFlightOp::startMonoMs));
		return list;
	}

	public static List<CompletedEvent> snapshotRecentEvents(int maxCount) {
		int totalWritten = HISTORY_WRITE_IDX.get();
		int count = Math.min(maxCount, Math.min(totalWritten, HISTORY_CAPACITY));
		List<CompletedEvent> out = new ArrayList<>(count);
		for (int i = count; i >= 1; i--) {
			int idx = Math.floorMod(totalWritten - i, HISTORY_CAPACITY);
			CompletedEvent ev = HISTORY[idx];
			if (ev != null) {
				out.add(ev);
			}
		}
		return out;
	}

	public static String buildDiagnosticReport(String reason, int recentLimit) {
		long nowWall = System.currentTimeMillis();
		long nowMono = monotonicMs();
		StringBuilder sb = new StringBuilder(1024);
		sb.append("=== Cubic BigInt Diagnostic Snapshot (").append(reason).append(") ===\n");
		sb.append("Captured at: ").append(formatWallTime(nowWall)).append('\n');
		if (lastServerTickWallMs > 0L) {
			long sinceTick = Math.max(0L, nowMono - lastServerTickMonoMs);
			sb.append("Last server tick: ")
				.append(formatWallTime(lastServerTickWallMs))
				.append(" (")
				.append(sinceTick)
				.append("ms ago)\n");
		}
		if (!PLAYER_SNAPSHOTS.isEmpty()) {
			sb.append("Players:\n");
			for (Map.Entry<String, String> entry : PLAYER_SNAPSHOTS.entrySet()) {
				sb.append("  - ").append(entry.getValue()).append('\n');
			}
		}
		List<InFlightOp> active = snapshotInFlight();
		sb.append("In-flight chunk operations (").append(active.size()).append("):\n");
		if (active.isEmpty()) {
			sb.append("  (none)\n");
		} else {
			int limit = Math.min(active.size(), 24);
			for (int i = 0; i < limit; i++) {
				sb.append("  * ").append(active.get(i).format(nowMono)).append('\n');
			}
			if (active.size() > limit) {
				sb.append("  ... and ").append(active.size() - limit).append(" more\n");
			}
		}
		List<CompletedEvent> recent = snapshotRecentEvents(recentLimit);
		sb.append("Recent chunk & world events (last ").append(recent.size()).append("):\n");
		if (recent.isEmpty()) {
			sb.append("  (none)\n");
		} else {
			for (CompletedEvent ev : recent) {
				sb.append("  - ").append(ev.format()).append('\n');
			}
		}
		return sb.toString();
	}

	public static void resetForTesting() {
		IN_FLIGHT.clear();
		PLAYER_SNAPSHOTS.clear();
		for (int i = 0; i < HISTORY_CAPACITY; i++) {
			HISTORY[i] = null;
		}
		HISTORY_WRITE_IDX.set(0);
		lastServerTickWallMs = 0L;
		lastServerTickMonoMs = 0L;
		serverRunning = false;
		serverPaused = false;
		serverThread = null;
	}

	public static String describeChunkType(@Nullable ChunkAccess chunk) {
		if (chunk == null) {
			return "null";
		}
		return chunk.getClass().getSimpleName();
	}

	public static String formatWallTime(long wallMs) {
		return TIME_FMT.format(Instant.ofEpochMilli(wallMs));
	}

	public static long monotonicMs() {
		return System.nanoTime() / 1_000_000L;
	}
}

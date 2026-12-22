package org.cloudandx.cubic_bigint.client.gui.worldgen;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.world.level.block.Blocks;
import org.cloudandx.cubic_bigint.worldgen.config.BigSeed;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.GeneratorMode;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicTerrainSampler;
import org.cloudandx.cubic_bigint.worldgen.noise.HistoricalFarLandsNoise;
import org.cloudandx.cubic_bigint.worldgen.noise.ModernNoiseRouterPreviewSampler;

/**
 * Pure headless, multi-threaded ARGB terrain renderer supporting four studio view modes:
 * 3D Perspective Orbit DDA raycaster, 2.5D Orthographic HD Isometric DDA raycaster,
 * 2D Cross-Section (X x Y), and Top-Down Shaded Relief (X x Z).
 *
 * <p>3D and 2.5D modes raycast against a cached {@link VoxelDioramaVolume} with procedural 16x16
 * block micro-texels, cast directional sun shadows, smooth 4-corner voxel ambient occlusion, and
 * Beer-Lambert translucent underwater visibility, allowing 360-degree camera orbiting with zero noise
 * resampling.
 */
public final class TerrainPreviewRenderer {
	private static final String[] PREVIEW_BIOMES = {
		"plains",
		"jagged_peaks",
		"desert",
		"cherry_grove",
		"forest",
		"taiga",
		"swamp",
		"snowy_slopes",
		"mushroom_fields",
		"badlands",
		"ocean"
	};

	private static final int[] BADLANDS_TERRACOTTA = {
		0xFFB66936, 0xFF9F4E29, 0xFF8E3D2E, 0xFFCFAF9B,
		0xFFA45224, 0xFFBA8632, 0xFF9E532C, 0xFF5B3B2B,
		0xFFC47A42, 0xFFD2C1B4, 0xFF913E2D, 0xFFB06A38,
		0xFF813928, 0xFFC59042, 0xFFA2522B, 0xFF6B4230
	};

	private static final BigInteger FRINGE_ANCHOR_X = BigInteger.valueOf(675L).multiply(BigInteger.TEN.pow(46));
	private static final BigInteger FRINGE_DETECT_THRESHOLD = BigInteger.TEN.pow(45);
	private static final double DEFAULT_BLOCKS_PER_PIXEL = 2.0;
	private static final double MIN_BLOCKS_PER_PIXEL = 0.25;
	private static final double MAX_BLOCKS_PER_PIXEL = 128.0;
	private static final double PAN_FOLD_LIMIT = 1_000_000.0;

	private static final double DEFAULT_CAMERA_YAW = 128.0;
	private static final double DEFAULT_CAMERA_PITCH = 30.0;
	private static final double DEFAULT_ISO_YAW = 135.0;
	private static final double ISO_PITCH_DEG = 35.264389682754654;
	private static final double MIN_PITCH_DEG = 8.0;
	private static final double MAX_PITCH_DEG = 82.0;
	private static final double MIN_ORBIT_ZOOM = 0.45;
	private static final double MAX_ORBIT_ZOOM = 2.8;

	// Warm golden high-angle directional sunlight vector (normalized)
	private static final double SUN_RAW_X = 0.48;
	private static final double SUN_RAW_Y = 0.88;
	private static final double SUN_RAW_Z = 0.34;
	private static final double SUN_LEN = Math.sqrt(SUN_RAW_X * SUN_RAW_X + SUN_RAW_Y * SUN_RAW_Y + SUN_RAW_Z * SUN_RAW_Z);
	private static final double SUN_X = SUN_RAW_X / SUN_LEN;
	private static final double SUN_Y = SUN_RAW_Y / SUN_LEN;
	private static final double SUN_Z = SUN_RAW_Z / SUN_LEN;

	private static final int WORKER_THREADS = Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors() - 1));
	private static final AtomicInteger WORKER_ID = new AtomicInteger(1);
	private static final ExecutorService RENDER_POOL = Executors.newFixedThreadPool(WORKER_THREADS, r -> {
		Thread t = new Thread(r, "CubicStudio-Worker-" + WORKER_ID.getAndIncrement());
		t.setDaemon(true);
		t.setPriority(Thread.NORM_PRIORITY - 1);
		return t;
	});

	public enum ViewMode {
		PERSPECTIVE_3D(
			"gui.cubic_bigint.worldgen.preview.mode.perspective_3d",
			"gui.cubic_bigint.worldgen.preview.mode.perspective_3d_short"
		),
		ISOMETRIC_3D(
			"gui.cubic_bigint.worldgen.preview.mode.isometric",
			"gui.cubic_bigint.worldgen.preview.mode.isometric_short"
		),
		CROSS_SECTION(
			"gui.cubic_bigint.worldgen.preview.mode.cross_section",
			"gui.cubic_bigint.worldgen.preview.mode.cross_section_short"
		),
		TOP_DOWN(
			"gui.cubic_bigint.worldgen.preview.mode.top_down",
			"gui.cubic_bigint.worldgen.preview.mode.top_down_short"
		);

		private final String langKey;
		private final String shortLangKey;

		ViewMode(String langKey, String shortLangKey) {
			this.langKey = langKey;
			this.shortLangKey = shortLangKey;
		}

		public String langKey() {
			return this.langKey;
		}

		public String shortLangKey() {
			return this.shortLangKey;
		}
	}

	public enum JumpTarget {
		ORIGIN(BigInteger.ZERO, BigInteger.valueOf(64L), BigInteger.ZERO, "gui.cubic_bigint.worldgen.preview.jump.origin"),
		FAR_LANDS(BigInteger.valueOf(12_550_824L), BigInteger.valueOf(64L), BigInteger.ZERO, "gui.cubic_bigint.worldgen.preview.jump.far_lands"),
		FURTHER_LANDS(BigInteger.valueOf(1_004_065_920L), BigInteger.valueOf(64L), BigInteger.ZERO, "gui.cubic_bigint.worldgen.preview.jump.further_lands"),
		FRINGE_LANDS(FRINGE_ANCHOR_X, BigInteger.valueOf(64L), BigInteger.ZERO, "gui.cubic_bigint.worldgen.preview.jump.fringe_lands"),
		SKY_FAR_LANDS(BigInteger.ZERO, BigInteger.valueOf(25_101_648L), BigInteger.ZERO, "gui.cubic_bigint.worldgen.preview.jump.sky_far_lands");

		private final BigInteger anchorX;
		private final BigInteger anchorY;
		private final BigInteger anchorZ;
		private final String langKey;

		JumpTarget(BigInteger anchorX, BigInteger anchorY, BigInteger anchorZ, String langKey) {
			this.anchorX = anchorX;
			this.anchorY = anchorY;
			this.anchorZ = anchorZ;
			this.langKey = langKey;
		}

		public BigInteger anchorX() {
			return this.anchorX;
		}

		public BigInteger anchorY() {
			return this.anchorY;
		}

		public BigInteger anchorZ() {
			return this.anchorZ;
		}

		public String langKey() {
			return this.langKey;
		}
	}

	public enum MaterialKind {
		AIR,
		WATER,
		LAVA,
		SOLID,
		CAVE,
		NAN
	}

	public record TerrainHealth(Status status, double solidRatio, double airRatio, double fluidRatio, double nanRatio) {
		public enum Status {
			OK,
			EMPTY_VOID,
			SOLID_WALL,
			EXTREME_NAN
		}

		public static final TerrainHealth OK_DEFAULT = new TerrainHealth(Status.OK, 0.5, 0.45, 0.05, 0.0);
	}

	public record ProbeResult(
		BigInteger x,
		BigInteger y,
		BigInteger z,
		String biomeName,
		double density,
		MaterialKind material
	) {
	}

	public record BiomeBand(int startPx, int endPx, String biomeId, String displayName) {
	}

	public record RenderResult(
		int width,
		int height,
		int[] pixels,
		TerrainHealth health,
		List<BiomeBand> biomeBands
	) {
	}

	/** Atomic snapshot of camera position/scale for crisp GPU UV-shifted 2D dragging. */
	public record CameraState(
		ViewMode viewMode,
		BigInteger anchorX,
		BigInteger anchorY,
		BigInteger anchorZ,
		double panX,
		double panY,
		double panZ,
		double blocksPerPixel
	) {
	}

	private record VolumeKey(
		long settingsRevision,
		BigSeed bigSeed,
		BigInteger anchorX,
		BigInteger anchorY,
		BigInteger anchorZ,
		long panXQuant,
		long panYQuant,
		long panZQuant,
		long bpvQuant,
		long biomeSizeQuant,
		long biomeOffsetQuant,
		boolean viewingFringeLands
	) {
	}

	private record RenderSnapshot(
		CustomCubicSettings settings,
		CubicTerrainSampler sampler,
		ModernNoiseRouterPreviewSampler modernSampler,
		BigSeed bigSeed,
		ViewMode viewMode,
		BigInteger anchorX,
		BigInteger anchorY,
		BigInteger anchorZ,
		double panX,
		double panY,
		double panZ,
		double blocksPerPixel,
		double biomeSize,
		double biomeOffset,
		double cameraYaw,
		double cameraPitch,
		double isometricYaw,
		double orbitZoom,
		boolean viewingFringeLands,
		VolumeKey volumeKey
	) {
		boolean useModernRouter() {
			return this.settings.generatorMode == GeneratorMode.MODERN_NOISE_ROUTER
				&& !HistoricalFarLandsNoise.hasRegisteredEngine(this.settings.farLandsMode);
		}
	}

	private final Object stateLock = new Object();
	private final AtomicLong settingsRevision = new AtomicLong(1L);

	private CustomCubicSettings settings;
	private BigSeed bigSeed;
	private CubicTerrainSampler sampler;
	private ModernNoiseRouterPreviewSampler modernSampler;

	private ViewMode viewMode = ViewMode.PERSPECTIVE_3D;
	private JumpTarget activeJumpTarget = JumpTarget.ORIGIN;

	private BigInteger anchorX = JumpTarget.ORIGIN.anchorX();
	private BigInteger anchorY = JumpTarget.ORIGIN.anchorY();
	private BigInteger anchorZ = JumpTarget.ORIGIN.anchorZ();
	private double panX = 0.0;
	private double panY = 0.0;
	private double panZ = 0.0;
	private double blocksPerPixel = DEFAULT_BLOCKS_PER_PIXEL;
	private double biomeSize = 64.0;
	private double biomeOffset = 0.0;

	private double cameraYaw = DEFAULT_CAMERA_YAW;
	private double cameraPitch = DEFAULT_CAMERA_PITCH;
	private double isometricYaw = DEFAULT_ISO_YAW;
	private double orbitZoom = 1.0;

	private volatile TerrainHealth lastHealth = TerrainHealth.OK_DEFAULT;

	// Cached 3D voxel diorama shared across camera orbits, rotations, and zooms
	private final Object volumeLock = new Object();
	private volatile VolumeKey cachedVolumeKey;
	private volatile VoxelDioramaVolume cachedVolume;

	public TerrainPreviewRenderer(CustomCubicSettings settings) {
		this(BigSeed.ofLong(42L), settings);
	}

	public TerrainPreviewRenderer(long seed, CustomCubicSettings settings) {
		this(BigSeed.ofLong(seed), settings);
	}

	public TerrainPreviewRenderer(BigSeed seed, CustomCubicSettings settings) {
		this.bigSeed = Objects.requireNonNull(seed, "seed");
		this.settings = Objects.requireNonNull(settings, "settings").copy();
		this.sampler = new CubicTerrainSampler(this.bigSeed, this.settings);
		this.modernSampler = new ModernNoiseRouterPreviewSampler(this.bigSeed, this.settings);
	}

	public static ExecutorService renderPool() {
		return RENDER_POOL;
	}

	public void updateSettings(CustomCubicSettings settings) {
		Objects.requireNonNull(settings, "settings");
		synchronized (this.stateLock) {
			this.settings = settings.copy();
			this.sampler = new CubicTerrainSampler(this.bigSeed, this.settings);
			this.modernSampler = new ModernNoiseRouterPreviewSampler(this.bigSeed, this.settings);
			this.settingsRevision.incrementAndGet();
		}
	}

	public void rebuildSampler() {
		synchronized (this.stateLock) {
			this.sampler = new CubicTerrainSampler(this.bigSeed, this.settings);
			this.modernSampler = new ModernNoiseRouterPreviewSampler(this.bigSeed, this.settings);
			this.settingsRevision.incrementAndGet();
		}
	}

	public CustomCubicSettings settings() {
		synchronized (this.stateLock) {
			return this.settings;
		}
	}

	public CubicTerrainSampler sampler() {
		synchronized (this.stateLock) {
			return this.sampler;
		}
	}

	public ModernNoiseRouterPreviewSampler modernSampler() {
		synchronized (this.stateLock) {
			return this.modernSampler;
		}
	}

	public BigSeed bigSeed() {
		synchronized (this.stateLock) {
			return this.bigSeed;
		}
	}

	public void setBigSeed(BigSeed seed) {
		Objects.requireNonNull(seed, "seed");
		synchronized (this.stateLock) {
			if (!this.bigSeed.equals(seed)) {
				this.bigSeed = seed;
				this.sampler = new CubicTerrainSampler(this.bigSeed, this.settings);
				this.modernSampler = new ModernNoiseRouterPreviewSampler(this.bigSeed, this.settings);
			}
		}
	}

	public BigSeed randomBigSeed() {
		BigSeed next = BigSeed.randomBigInt(128);
		setBigSeed(next);
		return next;
	}

	public long seed() {
		return bigSeed().toVanillaLong();
	}

	public void setSeed(long seed) {
		setBigSeed(BigSeed.ofLong(seed));
	}

	public long nextSeed() {
		long z = seed() + 0x9E3779B97F4A7C15L;
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		long next = z ^ (z >>> 31);
		setSeed(next);
		return next;
	}

	public ViewMode viewMode() {
		synchronized (this.stateLock) {
			return this.viewMode;
		}
	}

	public void setViewMode(ViewMode viewMode) {
		Objects.requireNonNull(viewMode, "viewMode");
		synchronized (this.stateLock) {
			this.viewMode = viewMode;
		}
	}

	public JumpTarget activeJumpTarget() {
		synchronized (this.stateLock) {
			return this.activeJumpTarget;
		}
	}

	public void jumpTo(JumpTarget target) {
		Objects.requireNonNull(target, "target");
		synchronized (this.stateLock) {
			this.activeJumpTarget = target;
			this.anchorX = target.anchorX();
			this.anchorY = target.anchorY();
			this.anchorZ = target.anchorZ();
			this.panX = 0.0;
			this.panY = 0.0;
			this.panZ = 0.0;
		}
	}

	public void resetView() {
		synchronized (this.stateLock) {
			this.activeJumpTarget = JumpTarget.ORIGIN;
			this.anchorX = JumpTarget.ORIGIN.anchorX();
			this.anchorY = JumpTarget.ORIGIN.anchorY();
			this.anchorZ = JumpTarget.ORIGIN.anchorZ();
			this.panX = 0.0;
			this.panY = 0.0;
			this.panZ = 0.0;
			this.blocksPerPixel = DEFAULT_BLOCKS_PER_PIXEL;
			this.cameraYaw = DEFAULT_CAMERA_YAW;
			this.cameraPitch = DEFAULT_CAMERA_PITCH;
			this.isometricYaw = DEFAULT_ISO_YAW;
			this.orbitZoom = 1.0;
		}
	}

	public BigInteger anchorX() {
		synchronized (this.stateLock) {
			return this.anchorX;
		}
	}

	public BigInteger anchorY() {
		synchronized (this.stateLock) {
			return this.anchorY;
		}
	}

	public BigInteger anchorZ() {
		synchronized (this.stateLock) {
			return this.anchorZ;
		}
	}

	public double panX() {
		synchronized (this.stateLock) {
			return this.panX;
		}
	}

	public double panY() {
		synchronized (this.stateLock) {
			return this.panY;
		}
	}

	public double panZ() {
		synchronized (this.stateLock) {
			return this.panZ;
		}
	}

	public void setAnchor(BigInteger x, BigInteger y, BigInteger z) {
		setCenterCoordinates(x, y, z);
	}

	/**
	 * Moves the preview center directly to exact arbitrary-precision {@link BigInteger} world
	 * coordinates, clearing accumulated pan offsets.
	 */
	public void setCenterCoordinates(BigInteger x, BigInteger y, BigInteger z) {
		Objects.requireNonNull(x, "x");
		Objects.requireNonNull(y, "y");
		Objects.requireNonNull(z, "z");
		synchronized (this.stateLock) {
			this.anchorX = x;
			this.anchorY = y;
			this.anchorZ = z;
			this.panX = 0.0;
			this.panY = 0.0;
			this.panZ = 0.0;
			this.activeJumpTarget = detectJumpTargetLocked();
		}
	}

	public BigInteger centerX() {
		synchronized (this.stateLock) {
			return this.anchorX.add(BigInteger.valueOf(Math.round(this.panX)));
		}
	}

	public BigInteger centerY() {
		synchronized (this.stateLock) {
			return this.anchorY.add(BigInteger.valueOf(Math.round(this.panY)));
		}
	}

	public BigInteger centerZ() {
		synchronized (this.stateLock) {
			return this.anchorZ.add(BigInteger.valueOf(Math.round(this.panZ)));
		}
	}

	public CameraState cameraState() {
		synchronized (this.stateLock) {
			return new CameraState(
				this.viewMode,
				this.anchorX,
				this.anchorY,
				this.anchorZ,
				this.panX,
				this.panY,
				this.panZ,
				this.blocksPerPixel
			);
		}
	}

	public double blocksPerPixel() {
		synchronized (this.stateLock) {
			return this.blocksPerPixel;
		}
	}

	public void setBlocksPerPixel(double blocksPerPixel) {
		if (Double.isFinite(blocksPerPixel)) {
			synchronized (this.stateLock) {
				this.blocksPerPixel = Math.max(MIN_BLOCKS_PER_PIXEL, Math.min(MAX_BLOCKS_PER_PIXEL, blocksPerPixel));
			}
		}
	}

	public double biomeSize() {
		synchronized (this.stateLock) {
			return this.biomeSize;
		}
	}

	public void setBiomeSize(double biomeSize) {
		if (Double.isFinite(biomeSize)) {
			synchronized (this.stateLock) {
				this.biomeSize = Math.max(8.0, biomeSize);
			}
		}
	}

	public double biomeOffset() {
		synchronized (this.stateLock) {
			return this.biomeOffset;
		}
	}

	public void setBiomeOffset(double biomeOffset) {
		if (Double.isFinite(biomeOffset)) {
			synchronized (this.stateLock) {
				this.biomeOffset = biomeOffset;
			}
		}
	}

	public double cameraYaw() {
		synchronized (this.stateLock) {
			return this.cameraYaw;
		}
	}

	public double cameraPitch() {
		synchronized (this.stateLock) {
			return this.cameraPitch;
		}
	}

	public double isometricYaw() {
		synchronized (this.stateLock) {
			return this.isometricYaw;
		}
	}

	public double orbitZoom() {
		synchronized (this.stateLock) {
			return this.orbitZoom;
		}
	}

	public void orbitBy(double dYawDeg, double dPitchDeg) {
		if (!Double.isFinite(dYawDeg) || !Double.isFinite(dPitchDeg)) {
			return;
		}
		synchronized (this.stateLock) {
			this.cameraYaw = wrapDegrees(this.cameraYaw + dYawDeg);
			this.cameraPitch = Math.max(MIN_PITCH_DEG, Math.min(MAX_PITCH_DEG, this.cameraPitch + dPitchDeg));
		}
	}

	public void rotateIsometricBy(double dYawDeg) {
		if (!Double.isFinite(dYawDeg)) {
			return;
		}
		synchronized (this.stateLock) {
			this.isometricYaw = wrapDegrees(this.isometricYaw + dYawDeg);
		}
	}

	public void zoomCamera(double factor) {
		if (!Double.isFinite(factor) || factor <= 0.0) {
			return;
		}
		synchronized (this.stateLock) {
			if (this.viewMode == ViewMode.PERSPECTIVE_3D || this.viewMode == ViewMode.ISOMETRIC_3D) {
				this.orbitZoom = Math.max(MIN_ORBIT_ZOOM, Math.min(MAX_ORBIT_ZOOM, this.orbitZoom * factor));
			} else {
				this.blocksPerPixel = Math.max(MIN_BLOCKS_PER_PIXEL, Math.min(MAX_BLOCKS_PER_PIXEL, this.blocksPerPixel / factor));
			}
		}
	}

	public void setCameraOrbit(double yawDeg, double pitchDeg, double zoom) {
		synchronized (this.stateLock) {
			if (Double.isFinite(yawDeg)) {
				this.cameraYaw = wrapDegrees(yawDeg);
			}
			if (Double.isFinite(pitchDeg)) {
				this.cameraPitch = Math.max(MIN_PITCH_DEG, Math.min(MAX_PITCH_DEG, pitchDeg));
			}
			if (Double.isFinite(zoom)) {
				this.orbitZoom = Math.max(MIN_ORBIT_ZOOM, Math.min(MAX_ORBIT_ZOOM, zoom));
			}
		}
	}

	public void setIsometricYaw(double yawDeg) {
		if (Double.isFinite(yawDeg)) {
			synchronized (this.stateLock) {
				this.isometricYaw = wrapDegrees(yawDeg);
			}
		}
	}

	public TerrainHealth lastHealth() {
		return this.lastHealth;
	}

	public boolean isViewingFringeLands() {
		synchronized (this.stateLock) {
			return isViewingFringeLandsLocked();
		}
	}

	private boolean isViewingFringeLandsLocked() {
		return this.activeJumpTarget == JumpTarget.FRINGE_LANDS
			|| this.anchorX.abs().compareTo(FRINGE_DETECT_THRESHOLD) >= 0
			|| this.anchorZ.abs().compareTo(FRINGE_DETECT_THRESHOLD) >= 0
			|| this.anchorY.abs().compareTo(FRINGE_DETECT_THRESHOLD) >= 0;
	}

	public void copyCameraFrom(TerrainPreviewRenderer other) {
		if (other == null || other == this) {
			return;
		}
		RenderSnapshot snap = other.captureSnapshot();
		JumpTarget otherTarget = other.activeJumpTarget();
		synchronized (this.stateLock) {
			this.bigSeed = snap.bigSeed();
			this.viewMode = snap.viewMode();
			this.activeJumpTarget = otherTarget;
			this.anchorX = snap.anchorX();
			this.anchorY = snap.anchorY();
			this.anchorZ = snap.anchorZ();
			this.panX = snap.panX();
			this.panY = snap.panY();
			this.panZ = snap.panZ();
			this.blocksPerPixel = snap.blocksPerPixel();
			this.biomeSize = snap.biomeSize();
			this.biomeOffset = snap.biomeOffset();
			this.cameraYaw = snap.cameraYaw();
			this.cameraPitch = snap.cameraPitch();
			this.isometricYaw = snap.isometricYaw();
			this.orbitZoom = snap.orbitZoom();
			this.sampler = new CubicTerrainSampler(this.bigSeed, this.settings);
			this.modernSampler = new ModernNoiseRouterPreviewSampler(this.bigSeed, this.settings);
			if (this.settings.equals(snap.settings())) {
				VoxelDioramaVolume otherVol = other.cachedVolume;
				VolumeKey otherKey = other.cachedVolumeKey;
				if (otherVol != null && otherKey != null) {
					this.cachedVolume = otherVol;
					this.cachedVolumeKey = new VolumeKey(
						this.settingsRevision.get(),
						otherKey.bigSeed(),
						otherKey.anchorX(),
						otherKey.anchorY(),
						otherKey.anchorZ(),
						otherKey.panXQuant(),
						otherKey.panYQuant(),
						otherKey.panZQuant(),
						otherKey.bpvQuant(),
						otherKey.biomeSizeQuant(),
						otherKey.biomeOffsetQuant(),
						otherKey.viewingFringeLands()
					);
				}
			}
		}
	}

	/**
	 * Pans the camera in world space according to the active ViewMode.
	 */
	public void panByPixels(double dxPx, double dyPx) {
		synchronized (this.stateLock) {
			switch (this.viewMode) {
				case CROSS_SECTION -> {
					this.panX -= dxPx * this.blocksPerPixel;
					this.panY += dyPx * this.blocksPerPixel;
				}
				case TOP_DOWN -> {
					this.panX -= dxPx * this.blocksPerPixel;
					this.panZ -= dyPx * this.blocksPerPixel;
				}
				case PERSPECTIVE_3D, ISOMETRIC_3D -> {
					double yawDeg = this.viewMode == ViewMode.PERSPECTIVE_3D ? this.cameraYaw : this.isometricYaw;
					double yawRad = Math.toRadians(yawDeg);
					double rightX = Math.cos(yawRad);
					double rightZ = -Math.sin(yawRad);
					double fwdFlatX = -Math.sin(yawRad);
					double fwdFlatZ = -Math.cos(yawRad);
					double scale = Math.max(0.4, 0.9 / this.orbitZoom);
					this.panX += (-dxPx * rightX + dyPx * fwdFlatX) * scale;
					this.panZ += (-dxPx * rightZ + dyPx * fwdFlatZ) * scale;
				}
			}
			foldLargePanOffsetsLocked();
		}
	}

	/**
	 * Zooms around normalized cursor coordinates (normX, normY in [0, 1]) for 2D modes, or zooms
	 * camera distance smoothly in 3D / 2.5D modes without rebuilding the voxel cache.
	 */
	public void zoomAt(double normX, double normY, double factor, int plotWidth, int plotHeight) {
		double clampedFactor = Math.max(0.25, Math.min(4.0, factor));
		synchronized (this.stateLock) {
			if (this.viewMode == ViewMode.PERSPECTIVE_3D || this.viewMode == ViewMode.ISOMETRIC_3D) {
				// factor < 1 means zoom in (matching 2D blocksPerPixel convention)
				this.orbitZoom = Math.max(MIN_ORBIT_ZOOM, Math.min(MAX_ORBIT_ZOOM, this.orbitZoom / clampedFactor));
				return;
			}
			double oldBpp = this.blocksPerPixel;
			double newBpp = Math.max(MIN_BLOCKS_PER_PIXEL, Math.min(MAX_BLOCKS_PER_PIXEL, oldBpp * clampedFactor));
			if (Math.abs(newBpp - oldBpp) < 1.0e-9) {
				return;
			}
			double dxFromCenter = (Math.max(0.0, Math.min(1.0, normX)) - 0.5) * plotWidth;
			double dyFromCenter = (Math.max(0.0, Math.min(1.0, normY)) - 0.5) * plotHeight;
			double deltaBpp = oldBpp - newBpp;
			if (this.viewMode == ViewMode.CROSS_SECTION) {
				this.panX += dxFromCenter * deltaBpp;
				this.panY -= dyFromCenter * deltaBpp;
			} else if (this.viewMode == ViewMode.TOP_DOWN) {
				this.panX += dxFromCenter * deltaBpp;
				this.panZ += dyFromCenter * deltaBpp;
			}
			this.blocksPerPixel = newBpp;
			foldLargePanOffsetsLocked();
		}
	}

	private void foldLargePanOffsetsLocked() {
		if (Math.abs(this.panX) > PAN_FOLD_LIMIT) {
			long whole = (long) this.panX;
			this.anchorX = this.anchorX.add(BigInteger.valueOf(whole));
			this.panX -= whole;
		}
		if (Math.abs(this.panY) > PAN_FOLD_LIMIT) {
			long whole = (long) this.panY;
			this.anchorY = this.anchorY.add(BigInteger.valueOf(whole));
			this.panY -= whole;
		}
		if (Math.abs(this.panZ) > PAN_FOLD_LIMIT) {
			long whole = (long) this.panZ;
			this.anchorZ = this.anchorZ.add(BigInteger.valueOf(whole));
			this.panZ -= whole;
		}
	}

	private JumpTarget detectJumpTargetLocked() {
		for (JumpTarget target : JumpTarget.values()) {
			if (this.anchorX.equals(target.anchorX())
				&& this.anchorY.equals(target.anchorY())
				&& this.anchorZ.equals(target.anchorZ())) {
				return target;
			}
		}
		return this.activeJumpTarget;
	}

	private RenderSnapshot captureSnapshot() {
		synchronized (this.stateLock) {
			boolean fringe = isViewingFringeLandsLocked();
			double bpv = dioramaBlocksPerVoxel(this.blocksPerPixel);
			VolumeKey key = new VolumeKey(
				this.settingsRevision.get(),
				this.bigSeed,
				this.anchorX,
				this.anchorY,
				this.anchorZ,
				Math.round(this.panX * 4.0),
				Math.round(this.panY * 4.0),
				Math.round(this.panZ * 4.0),
				Math.round(bpv * 100.0),
				Math.round(this.biomeSize * 10.0),
				Math.round(this.biomeOffset * 10.0),
				fringe
			);
			return new RenderSnapshot(
				this.settings,
				this.sampler,
				this.modernSampler,
				this.bigSeed,
				this.viewMode,
				this.anchorX,
				this.anchorY,
				this.anchorZ,
				this.panX,
				this.panY,
				this.panZ,
				this.blocksPerPixel,
				this.biomeSize,
				this.biomeOffset,
				this.cameraYaw,
				this.cameraPitch,
				this.isometricYaw,
				this.orbitZoom,
				fringe,
				key
			);
		}
	}

	private static double dioramaBlocksPerVoxel(double bpp) {
		return Math.max(1.0, Math.min(3.5, bpp * 0.75));
	}

	private VoxelDioramaVolume getOrBuildVolume(RenderSnapshot snap, AtomicBoolean cancelled) {
		VolumeKey key = snap.volumeKey();
		VoxelDioramaVolume existing = this.cachedVolume;
		if (existing != null && key.equals(this.cachedVolumeKey)) {
			return existing;
		}
		synchronized (this.volumeLock) {
			if (this.cachedVolume != null && key.equals(this.cachedVolumeKey)) {
				return this.cachedVolume;
			}
			double bpvXZ = dioramaBlocksPerVoxel(snap.blocksPerPixel());
			double bpvY = Math.max(1.5, bpvXZ * 1.62);
			VoxelDioramaVolume built = VoxelDioramaVolume.build(
				snap.sampler(),
				snap.modernSampler(),
				snap.settings(),
				snap.bigSeed(),
				snap.anchorX(),
				snap.anchorY(),
				snap.anchorZ(),
				snap.panX(),
				snap.panY(),
				snap.panZ(),
				bpvXZ,
				bpvY,
				snap.biomeSize(),
				snap.biomeOffset(),
				snap.viewingFringeLands(),
				RENDER_POOL,
				cancelled
			);
			if (built == null) {
				return null;
			}
			this.cachedVolume = built;
			this.cachedVolumeKey = key;
			return built;
		}
	}

	/**
	 * Renders the active ViewMode at exact {@code width x height} pixels across worker threads.
	 */
	public RenderResult render(int width, int height) {
		return renderCancellable(width, height, width, height, null);
	}

	/**
	 * Renders the active ViewMode at reduced buffer scale ({@code ceil(w/scale) x ceil(h/scale)}).
	 */
	public RenderResult renderScaled(int plotWidth, int plotHeight, int pixelScale) {
		int scale = Math.max(1, pixelScale);
		int safeW = Math.max(1, plotWidth);
		int safeH = Math.max(1, plotHeight);
		int bufW = Math.max(1, (safeW + scale - 1) / scale);
		int bufH = Math.max(1, (safeH + scale - 1) / scale);
		return renderCancellable(bufW, bufH, safeW, safeH, null);
	}

	/**
	 * Renders the active ViewMode at exact {@code renderWidth x renderHeight} native pixels while
	 * keeping 2D world framing consistent with logical {@code logicalWidth x logicalHeight} units.
	 * Returns {@code null} promptly if {@code cancelled} is triggered mid-frame.
	 */
	public RenderResult renderCancellable(
		int renderWidth,
		int renderHeight,
		int logicalWidth,
		int logicalHeight,
		AtomicBoolean cancelled
	) {
		int bufW = Math.max(1, renderWidth);
		int bufH = Math.max(1, renderHeight);
		int logW = Math.max(1, logicalWidth);
		int logH = Math.max(1, logicalHeight);
		RenderSnapshot snap = captureSnapshot();

		double effBppX = snap.blocksPerPixel() * ((double) logW / bufW);
		double effBppY = snap.blocksPerPixel() * ((double) logH / bufH);

		RenderResult result = switch (snap.viewMode()) {
			case PERSPECTIVE_3D -> renderPerspective3D(snap, bufW, bufH, cancelled);
			case ISOMETRIC_3D -> renderIsometric3D(snap, bufW, bufH, cancelled);
			case CROSS_SECTION -> renderCrossSection(snap, bufW, bufH, logW, effBppX, effBppY, cancelled);
			case TOP_DOWN -> renderTopDown(snap, bufW, bufH, effBppX, effBppY, cancelled);
		};
		if (result != null) {
			this.lastHealth = result.health();
		}
		return result;
	}

	// ---- ViewMode 1 & 2: Razor-Sharp Amanatides-Woo 3D DDA Voxel Raycaster ----

	private record CameraBasis(
		double cx, double cy, double cz,
		double camX, double camY, double camZ,
		double fwdX, double fwdY, double fwdZ,
		double rightX, double rightZ,
		double upX, double upY, double upZ,
		double aspect,
		double scaleFactor,
		boolean orthographic
	) {
	}

	private static CameraBasis buildPerspectiveCamera(VoxelDioramaVolume vol, RenderSnapshot snap, int w, int h) {
		double cx = vol.sizeX() * 0.5;
		double cy = vol.sizeY() * 0.39;
		double cz = vol.sizeZ() * 0.5;

		double yawRad = Math.toRadians(snap.cameraYaw());
		double pitchRad = Math.toRadians(snap.cameraPitch());
		double cosP = Math.cos(pitchRad);
		double sinP = Math.sin(pitchRad);
		double sinY = Math.sin(yawRad);
		double cosY = Math.cos(yawRad);

		double baseRadius = Math.hypot(vol.sizeX(), vol.sizeZ()) * 1.50;
		double dist = baseRadius / snap.orbitZoom();

		double camX = cx + dist * cosP * sinY;
		double camY = cy + dist * sinP;
		double camZ = cz + dist * cosP * cosY;

		double fwdX = -cosP * sinY;
		double fwdY = -sinP;
		double fwdZ = -cosP * cosY;
		double rightX = cosY;
		double rightZ = -sinY;
		double upX = -sinP * sinY;
		double upY = cosP;
		double upZ = -sinP * cosY;

		double aspect = (double) w / Math.max(1, h);
		double fovTan = Math.tan(Math.toRadians(22.5));
		if (aspect < 1.35) {
			fovTan /= Math.max(0.55, aspect / 1.35);
		}
		return new CameraBasis(cx, cy, cz, camX, camY, camZ, fwdX, fwdY, fwdZ, rightX, rightZ, upX, upY, upZ, aspect, fovTan, false);
	}

	private static CameraBasis buildIsometricCamera(VoxelDioramaVolume vol, RenderSnapshot snap, int w, int h) {
		double cx = vol.sizeX() * 0.5;
		double cy = vol.sizeY() * 0.44;
		double cz = vol.sizeZ() * 0.5;

		double yawRad = Math.toRadians(snap.isometricYaw());
		double pitchRad = Math.toRadians(ISO_PITCH_DEG);
		double cosP = Math.cos(pitchRad);
		double sinP = Math.sin(pitchRad);
		double sinY = Math.sin(yawRad);
		double cosY = Math.cos(yawRad);

		double fwdX = -cosP * sinY;
		double fwdY = -sinP;
		double fwdZ = -cosP * cosY;
		double rightX = cosY;
		double rightZ = -sinY;
		double upX = -sinP * sinY;
		double upY = cosP;
		double upZ = -sinP * cosY;

		double pullBack = (vol.sizeX() + vol.sizeY() + vol.sizeZ()) * 1.1;
		double camX = cx - fwdX * pullBack;
		double camY = cy - fwdY * pullBack;
		double camZ = cz - fwdZ * pullBack;

		double aspect = (double) w / Math.max(1, h);
		double halfW = (vol.sizeX() * 0.65) / snap.orbitZoom();
		double halfH = (vol.sizeX() * 0.37 + vol.sizeY() * 0.46) / snap.orbitZoom();
		double fitHalfH = Math.max(halfH, halfW / Math.max(0.35, aspect));

		return new CameraBasis(cx, cy, cz, camX, camY, camZ, fwdX, fwdY, fwdZ, rightX, rightZ, upX, upY, upZ, aspect, fitHalfH, true);
	}

	private RenderResult renderPerspective3D(RenderSnapshot snap, int bufW, int bufH, AtomicBoolean cancelled) {
		VoxelDioramaVolume vol = getOrBuildVolume(snap, cancelled);
		if (vol == null) {
			return null;
		}
		CameraBasis cam = buildPerspectiveCamera(vol, snap, bufW, bufH);
		return raycastVolumeParallel(vol, cam, bufW, bufH, cancelled);
	}

	private RenderResult renderIsometric3D(RenderSnapshot snap, int bufW, int bufH, AtomicBoolean cancelled) {
		VoxelDioramaVolume vol = getOrBuildVolume(snap, cancelled);
		if (vol == null) {
			return null;
		}
		CameraBasis cam = buildIsometricCamera(vol, snap, bufW, bufH);
		return raycastVolumeParallel(vol, cam, bufW, bufH, cancelled);
	}

	private RenderResult raycastVolumeParallel(
		VoxelDioramaVolume vol,
		CameraBasis cam,
		int bufW,
		int bufH,
		AtomicBoolean cancelled
	) {
		int[] pixels = new int[bufW * bufH];
		int strips = Math.min(bufH, WORKER_THREADS * 2);
		List<Callable<Void>> jobs = new ArrayList<>(strips);
		double invW = 1.0 / bufW;
		double invH = 1.0 / bufH;

		for (int s = 0; s < strips; s++) {
			int yStart = (bufH * s) / strips;
			int yEnd = (bufH * (s + 1)) / strips;
			if (yStart >= yEnd) {
				continue;
			}
			jobs.add(() -> {
				for (int py = yStart; py < yEnd; py++) {
					if (cancelled != null && cancelled.get()) {
						return null;
					}
					double ndcY = 1.0 - ((py + 0.5) * invH) * 2.0;
					double vFrac = bufH <= 1 ? 0.5 : (double) py / (bufH - 1);
					int rowOff = py * bufW;

					for (int px = 0; px < bufW; px++) {
						double ndcX = ((px + 0.5) * invW) * 2.0 - 1.0;
						double ox, oy, oz, dx, dy, dz;
						if (cam.orthographic()) {
							double offR = ndcX * cam.aspect() * cam.scaleFactor();
							double offU = ndcY * cam.scaleFactor();
							ox = cam.camX() + cam.rightX() * offR + cam.upX() * offU;
							oy = cam.camY() + cam.upY() * offU;
							oz = cam.camZ() + cam.rightZ() * offR + cam.upZ() * offU;
							dx = cam.fwdX();
							dy = cam.fwdY();
							dz = cam.fwdZ();
						} else {
							double offR = ndcX * cam.aspect() * cam.scaleFactor();
							double offU = ndcY * cam.scaleFactor();
							dx = cam.fwdX() + cam.rightX() * offR + cam.upX() * offU;
							dy = cam.fwdY() + cam.upY() * offU;
							dz = cam.fwdZ() + cam.rightZ() * offR + cam.upZ() * offU;
							double invLen = 1.0 / Math.sqrt(dx * dx + dy * dy + dz * dz);
							dx *= invLen;
							dy *= invLen;
							dz *= invLen;
							ox = cam.camX();
							oy = cam.camY();
							oz = cam.camZ();
						}
						pixels[rowOff + px] = traceVoxelRay(vol, ox, oy, oz, dx, dy, dz, vFrac);
					}
				}
				return null;
			});
		}

		if (!runParallel(jobs, cancelled)) {
			return null;
		}
		return new RenderResult(bufW, bufH, pixels, vol.health(), List.of());
	}

	private static int traceVoxelRay(
		VoxelDioramaVolume vol,
		double ox, double oy, double oz,
		double dx, double dy, double dz,
		double screenVFrac
	) {
		int sx = vol.sizeX();
		int sy = vol.sizeY();
		int sz = vol.sizeZ();

		// Slab AABB intersection against [0, sx] x [0, sy] x [0, sz]
		double tMin = -1.0e30;
		double tMax = 1.0e30;
		int entryAxis = 1;
		int entrySign = 1;

		if (Math.abs(dx) < 1.0e-9) {
			if (ox < 0.0 || ox >= sx) {
				return studioBackdropWithDropShadow(ox, oy, oz, dx, dy, dz, sx, sz, screenVFrac);
			}
		} else {
			double inv = 1.0 / dx;
			double t0 = (0.0 - ox) * inv;
			double t1 = (sx - ox) * inv;
			int sign = dx > 0.0 ? -1 : 1;
			if (t0 > t1) {
				double tmp = t0;
				t0 = t1;
				t1 = tmp;
			}
			if (t0 > tMin) {
				tMin = t0;
				entryAxis = 0;
				entrySign = sign;
			}
			tMax = Math.min(tMax, t1);
		}

		if (Math.abs(dy) < 1.0e-9) {
			if (oy < 0.0 || oy >= sy) {
				return studioBackdropWithDropShadow(ox, oy, oz, dx, dy, dz, sx, sz, screenVFrac);
			}
		} else {
			double inv = 1.0 / dy;
			double t0 = (0.0 - oy) * inv;
			double t1 = (sy - oy) * inv;
			int sign = dy > 0.0 ? -1 : 1;
			if (t0 > t1) {
				double tmp = t0;
				t0 = t1;
				t1 = tmp;
			}
			if (t0 > tMin) {
				tMin = t0;
				entryAxis = 1;
				entrySign = sign;
			}
			tMax = Math.min(tMax, t1);
		}

		if (Math.abs(dz) < 1.0e-9) {
			if (oz < 0.0 || oz >= sz) {
				return studioBackdropWithDropShadow(ox, oy, oz, dx, dy, dz, sx, sz, screenVFrac);
			}
		} else {
			double inv = 1.0 / dz;
			double t0 = (0.0 - oz) * inv;
			double t1 = (sz - oz) * inv;
			int sign = dz > 0.0 ? -1 : 1;
			if (t0 > t1) {
				double tmp = t0;
				t0 = t1;
				t1 = tmp;
			}
			if (t0 > tMin) {
				tMin = t0;
				entryAxis = 2;
				entrySign = sign;
			}
			tMax = Math.min(tMax, t1);
		}

		if (tMax < Math.max(0.0, tMin)) {
			return studioBackdropWithDropShadow(ox, oy, oz, dx, dy, dz, sx, sz, screenVFrac);
		}

		double tCur = Math.max(0.0, tMin);
		double startT = tCur + 1.0e-4;
		double px = ox + startT * dx;
		double py = oy + startT * dy;
		double pz = oz + startT * dz;

		int vx = Math.max(0, Math.min(sx - 1, (int) Math.floor(px)));
		int vy = Math.max(0, Math.min(sy - 1, (int) Math.floor(py)));
		int vz = Math.max(0, Math.min(sz - 1, (int) Math.floor(pz)));

		int nx = entryAxis == 0 ? entrySign : 0;
		int ny = entryAxis == 1 ? entrySign : 0;
		int nz = entryAxis == 2 ? entrySign : 0;

		int stepX = dx >= 0.0 ? 1 : -1;
		int stepY = dy >= 0.0 ? 1 : -1;
		int stepZ = dz >= 0.0 ? 1 : -1;

		double tDeltaX = Math.abs(dx) < 1.0e-9 ? 1.0e30 : Math.abs(1.0 / dx);
		double tDeltaY = Math.abs(dy) < 1.0e-9 ? 1.0e30 : Math.abs(1.0 / dy);
		double tDeltaZ = Math.abs(dz) < 1.0e-9 ? 1.0e30 : Math.abs(1.0 / dz);

		double tMaxX = Math.abs(dx) < 1.0e-9 ? 1.0e30 : startT + ((dx >= 0.0 ? (vx + 1.0 - px) : (px - vx)) * tDeltaX);
		double tMaxY = Math.abs(dy) < 1.0e-9 ? 1.0e30 : startT + ((dy >= 0.0 ? (vy + 1.0 - py) : (py - vy)) * tDeltaY);
		double tMaxZ = Math.abs(dz) < 1.0e-9 ? 1.0e30 : startT + ((dz >= 0.0 ? (vz + 1.0 - pz) : (pz - vz)) * tDeltaZ);

		boolean hitWater = false;
		double waterEnterT = 0.0;
		int waterNx = 0;
		int waterNy = 1;
		int waterNz = 0;
		double waterHx = 0.0;
		double waterHy = 0.0;
		double waterHz = 0.0;

		int maxSteps = sx + sy + sz + 8;
		for (int step = 0; step < maxSteps; step++) {
			byte mat = vol.materialAt(vx, vy, vz);
			if (mat == VoxelDioramaVolume.MAT_WATER) {
				if (!hitWater) {
					hitWater = true;
					waterEnterT = tCur;
					waterNx = nx;
					waterNy = ny;
					waterNz = nz;
					waterHx = ox + tCur * dx;
					waterHy = oy + tCur * dy;
					waterHz = oz + tCur * dz;
				}
			} else if (mat != VoxelDioramaVolume.MAT_AIR && mat != VoxelDioramaVolume.MAT_CAVE_AIR) {
				// Solid voxel hit! Compute exact face hit coordinates and UV in [0, 1).
				double hx = ox + tCur * dx;
				double hy = oy + tCur * dy;
				double hz = oz + tCur * dz;
				double u;
				double v;
				if (ny != 0) {
					u = frac01(hx);
					v = frac01(hz);
				} else if (nx != 0) {
					u = frac01(hz);
					v = 1.0 - frac01(hy);
				} else {
					u = frac01(hx);
					v = 1.0 - frac01(hy);
				}

				int solidColor = shadeVoxelHit(vol, mat, vx, vy, vz, nx, ny, nz, hx, hy, hz, u, v);
				if (hitWater) {
					double waterDist = Math.max(0.0, tCur - waterEnterT);
					return compositeWaterOver(
						solidColor, waterDist, waterNx, waterNy, waterNz, waterHx, waterHy, waterHz, dx, dy, dz, false
					);
				}
				return solidColor;
			}

			// Amanatides-Woo DDA step to next voxel boundary
			if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
				tCur = tMaxX;
				tMaxX += tDeltaX;
				vx += stepX;
				nx = -stepX;
				ny = 0;
				nz = 0;
				if (vx < 0 || vx >= sx) {
					break;
				}
			} else if (tMaxY <= tMaxZ) {
				tCur = tMaxY;
				tMaxY += tDeltaY;
				vy += stepY;
				nx = 0;
				ny = -stepY;
				nz = 0;
				if (vy < 0 || vy >= sy) {
					break;
				}
			} else {
				tCur = tMaxZ;
				tMaxZ += tDeltaZ;
				vz += stepZ;
				nx = 0;
				ny = 0;
				nz = -stepZ;
				if (vz < 0 || vz >= sz) {
					break;
				}
			}
		}

		int backdrop = studioBackdropWithDropShadow(ox, oy, oz, dx, dy, dz, sx, sz, screenVFrac);
		if (hitWater) {
			double waterDist = Math.max(0.5, tCur - waterEnterT);
			return compositeWaterOver(
				backdrop, waterDist, waterNx, waterNy, waterNz, waterHx, waterHy, waterHz, dx, dy, dz, true
			);
		}
		return backdrop;
	}

	private static int shadeVoxelHit(
		VoxelDioramaVolume vol,
		byte mat,
		int vx, int vy, int vz,
		int nx, int ny, int nz,
		double hx, double hy, double hz,
		double u, double v
	) {
		int tx = Math.min(15, (int) (u * 16.0));
		int ty = Math.min(15, (int) (v * 16.0));
		String biome = vol.biomeAt(vx, vz);
		int baseRgb = sampleBlockTexel(mat, biome, vx, vy, vz, nx, ny, nz, tx, ty);

		// Self-illuminated glowing molten lava & Fringe Lands telemetry blocks
		if (mat == VoxelDioramaVolume.MAT_LAVA) {
			double faceMul = ny > 0 ? 1.06 : (ny < 0 ? 0.72 : 0.92);
			return shadeColor(baseRgb, faceMul);
		}
		if (mat == VoxelDioramaVolume.MAT_NAN) {
			double faceMul = ny > 0 ? 1.05 : (nx != 0 ? 0.84 : 0.70);
			return shadeColor(baseRgb, faceMul);
		}

		// Face normal + directional warm sunlight
		double sunDot = nx * SUN_X + ny * SUN_Y + nz * SUN_Z;
		double faceAmbient;
		if (ny > 0) {
			faceAmbient = 0.62;
		} else if (ny < 0) {
			faceAmbient = 0.34;
		} else if (nx > 0 || nz > 0) {
			faceAmbient = 0.50;
		} else {
			faceAmbient = 0.42;
		}

		double directSun = Math.max(0.0, sunDot) * 0.54;
		boolean inShadow = false;
		if (directSun > 0.02) {
			inShadow = traceShadowRay(vol, hx + nx * 0.02, hy + ny * 0.02, hz + nz * 0.02);
		}

		// True 4-corner smooth Minecraft voxel ambient occlusion
		double ao = computeFaceCornerAO(vol, vx + nx, vy + ny, vz + nz, nx, ny, nz, u, v);

		// Subtle crisp bevel cue along block face edges when zoomed close
		double edgeCue = (tx == 0 || ty == 0) ? 1.02 : ((tx == 15 || ty == 15) ? 0.985 : 1.0);

		double rLight;
		double gLight;
		double bLight;
		if (inShadow) {
			// Soft cool atmospheric sky-ambient tint inside cast shadows
			double shadowLevel = (faceAmbient + 0.08) * 0.94 * ao * edgeCue;
			rLight = shadowLevel * 0.92;
			gLight = shadowLevel * 0.97;
			bLight = shadowLevel * 1.09;
		} else {
			// Warm sunlight + subtle sky ambient
			double amb = faceAmbient * ao * edgeCue;
			double sun = directSun * (0.48 + 0.52 * ao) * edgeCue;
			rLight = amb * 0.96 + sun * 1.05;
			gLight = amb * 0.99 + sun * 1.02;
			bLight = amb * 1.05 + sun * 0.94;
		}

		// Subtle dark tint for exposed cutaway exterior boundary walls so cross-sections feel crisp
		boolean onCutawayWall = (vx == 0 && nx < 0) || (vx == vol.sizeX() - 1 && nx > 0)
			|| (vz == 0 && nz < 0) || (vz == vol.sizeZ() - 1 && nz > 0);
		if (onCutawayWall) {
			rLight *= 0.94;
			gLight *= 0.94;
			bLight *= 0.95;
		}

		int r = Math.max(0, Math.min(255, (int) Math.round(((baseRgb >>> 16) & 0xFF) * rLight)));
		int g = Math.max(0, Math.min(255, (int) Math.round(((baseRgb >>> 8) & 0xFF) * gLight)));
		int b = Math.max(0, Math.min(255, (int) Math.round((baseRgb & 0xFF) * bLight)));
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}

	private static boolean traceShadowRay(VoxelDioramaVolume vol, double ox, double oy, double oz) {
		int sx = vol.sizeX();
		int sy = vol.sizeY();
		int sz = vol.sizeZ();

		int vx = (int) Math.floor(ox);
		int vy = (int) Math.floor(oy);
		int vz = (int) Math.floor(oz);
		if (vx < 0 || vx >= sx || vy < 0 || vy >= sy || vz < 0 || vz >= sz) {
			return false;
		}

		double tDeltaX = 1.0 / SUN_X;
		double tDeltaY = 1.0 / SUN_Y;
		double tDeltaZ = 1.0 / SUN_Z;
		double tMaxX = (vx + 1.0 - ox) * tDeltaX;
		double tMaxY = (vy + 1.0 - oy) * tDeltaY;
		double tMaxZ = (vz + 1.0 - oz) * tDeltaZ;

		// 34-step integer DDA shadow ray captures mountains, overhangs, and FarLands wall shadows cleanly
		for (int i = 0; i < 34; i++) {
			if (vol.isOpaqueAt(vx, vy, vz)) {
				return true;
			}
			if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
				tMaxX += tDeltaX;
				vx++;
				if (vx >= sx) {
					return false;
				}
			} else if (tMaxY <= tMaxZ) {
				tMaxY += tDeltaY;
				vy++;
				if (vy >= sy) {
					return false;
				}
			} else {
				tMaxZ += tDeltaZ;
				vz++;
				if (vz >= sz) {
					return false;
				}
			}
		}
		return false;
	}

	private static double computeFaceCornerAO(
		VoxelDioramaVolume vol,
		int ax, int ay, int az,
		int nx, int ny, int nz,
		double u, double v
	) {
		int t1x, t1y, t1z;
		int t2x, t2y, t2z;
		if (ny != 0) {
			t1x = 1; t1y = 0; t1z = 0;
			t2x = 0; t2y = 0; t2z = 1;
		} else if (nx != 0) {
			t1x = 0; t1y = 0; t1z = 1;
			t2x = 0; t2y = -1; t2z = 0;
		} else {
			t1x = 1; t1y = 0; t1z = 0;
			t2x = 0; t2y = -1; t2z = 0;
		}

		boolean sNegU = vol.isOpaqueAt(ax - t1x, ay - t1y, az - t1z);
		boolean sPosU = vol.isOpaqueAt(ax + t1x, ay + t1y, az + t1z);
		boolean sNegV = vol.isOpaqueAt(ax - t2x, ay - t2y, az - t2z);
		boolean sPosV = vol.isOpaqueAt(ax + t2x, ay + t2y, az + t2z);

		boolean c00 = vol.isOpaqueAt(ax - t1x - t2x, ay - t1y - t2y, az - t1z - t2z);
		boolean c10 = vol.isOpaqueAt(ax + t1x - t2x, ay + t1y - t2y, az + t1z - t2z);
		boolean c01 = vol.isOpaqueAt(ax - t1x + t2x, ay - t1y + t2y, az - t1z + t2z);
		boolean c11 = vol.isOpaqueAt(ax + t1x + t2x, ay + t1y + t2y, az + t1z + t2z);

		double ao00 = vertexAO(sNegU, sNegV, c00);
		double ao10 = vertexAO(sPosU, sNegV, c10);
		double ao01 = vertexAO(sNegU, sPosV, c01);
		double ao11 = vertexAO(sPosU, sPosV, c11);

		double top = ao00 + (ao10 - ao00) * u;
		double bot = ao01 + (ao11 - ao01) * u;
		return top + (bot - top) * v;
	}

	private static double vertexAO(boolean side1, boolean side2, boolean corner) {
		if (side1 && side2) {
			return 0.56;
		}
		int occ = (side1 ? 1 : 0) + (side2 ? 1 : 0) + (corner ? 1 : 0);
		return 1.0 - occ * 0.14;
	}

	private static int compositeWaterOver(
		int underColor,
		double travelDist,
		int wnx, int wny, int wnz,
		double hx, double hy, double hz,
		double dx, double dy, double dz,
		boolean exitedIntoBackdrop
	) {
		// Physical Beer-Lambert depth attenuation: red absorbs fastest, blue penetrates deepest.
		double d = Math.max(0.3, travelDist);
		double trR = Math.exp(-d * 0.24);
		double trG = Math.exp(-d * 0.105);
		double trB = Math.exp(-d * 0.055);

		double ur = (underColor >>> 16) & 0xFF;
		double ug = (underColor >>> 8) & 0xFF;
		double ub = underColor & 0xFF;

		// Deep scattered ocean tint (brighter turquoise in shallows, rich navy in deep basins)
		double shallow = Math.exp(-d * 0.12);
		double scatterR = 14.0 + shallow * 30.0;
		double scatterG = 66.0 + shallow * 102.0;
		double scatterB = 114.0 + shallow * 98.0;

		double r = ur * trR + scatterR * (1.0 - trR);
		double g = ug * trG + scatterG * (1.0 - trG);
		double b = ub * trB + scatterB * (1.0 - trB);

		if (exitedIntoBackdrop) {
			// Cutaway water volume side/bottom glass appearance
			double glassAlpha = Math.min(0.86, 0.45 + (1.0 - Math.exp(-d * 0.12)) * 0.45);
			r = ur * (1.0 - glassAlpha) + r * glassAlpha;
			g = ug * (1.0 - glassAlpha) + g * glassAlpha;
			b = ub * (1.0 - glassAlpha) + b * glassAlpha;
		}

		// Subtle Fresnel sky reflection & gentle macro ocean swell sheen on water top face
		if (wny > 0) {
			double cosTheta = Math.max(0.0, Math.min(1.0, -(dx * wnx + dy * wny + dz * wnz)));
			double fresnel = 0.14 + 0.34 * Math.pow(1.0 - cosTheta, 3.0);
			double swell = Math.sin(hx * 0.38 + hz * 0.22) * 0.5 + Math.cos(hz * 0.44 - hx * 0.19) * 0.5;
			double sheen = Math.max(0.0, swell) * 0.08;
			r = r * (1.0 - fresnel) + 128.0 * fresnel + sheen * 140.0;
			g = g * (1.0 - fresnel) + 208.0 * fresnel + sheen * 175.0;
			b = b * (1.0 - fresnel) + 242.0 * fresnel + sheen * 200.0;
		} else {
			// Subtle bright glass highlight on exposed cutaway ocean walls
			double sideShade = wnx != 0 ? 0.94 : 0.84;
			r *= sideShade;
			g *= sideShade;
			b = Math.min(255.0, b * sideShade + 10.0);
		}

		int ir = Math.max(0, Math.min(255, (int) Math.round(r)));
		int ig = Math.max(0, Math.min(255, (int) Math.round(g)));
		int ib = Math.max(0, Math.min(255, (int) Math.round(b)));
		return 0xFF000000 | (ir << 16) | (ig << 8) | ib;
	}

	private static int studioBackdropWithDropShadow(
		double ox, double oy, double oz,
		double dx, double dy, double dz,
		int sx, int sz,
		double screenVFrac
	) {
		// Deep studio slate-to-horizon atmospheric backdrop gradient
		int sky;
		if (screenVFrac < 0.55) {
			sky = blendRgb(0xFF0D1522, 0xFF1A2A42, screenVFrac / 0.55);
		} else {
			sky = blendRgb(0xFF1A2A42, 0xFF0D121B, (screenVFrac - 0.55) / 0.45);
		}

		// Subtle soft floating ambient shadow on virtual floor plane y = -7 below the diorama slab
		if (dy < -1.0e-4) {
			double t = (-7.0 - oy) / dy;
			if (t > 0.0) {
				double gx = ox + t * dx;
				double gz = oz + t * dz;
				double distX = Math.max(0.0, Math.max(-gx, gx - sx));
				double distZ = Math.max(0.0, Math.max(-gz, gz - sz));
				double edgeDist = Math.hypot(distX, distZ);
				if (edgeDist < 14.0) {
					double shadow = (1.0 - edgeDist / 14.0);
					shadow = shadow * shadow * 0.42;
					return blendRgb(sky, 0xFF05070B, shadow);
				}
			}
		}
		return sky;
	}

	// ---- Procedural 16x16 Block Micro-Texels ----

	private static int sampleBlockTexel(
		byte mat,
		String biome,
		int vx, int vy, int vz,
		int nx, int ny, int nz,
		int tx, int ty
	) {
		int h = texelHash(vx, vy, vz, tx, ty);
		double fine = ((h & 31) / 31.0) * 2.0 - 1.0; // [-1, +1]

		return switch (mat) {
			case VoxelDioramaVolume.MAT_GRASS -> {
				int grassBase = biomeGrassColor(biome);
				if (ny > 0) {
					yield shadeColor(grassBase, 1.0 + fine * 0.085);
				}
				if (ny < 0) {
					yield shadeColor(0xFF835B3D, 1.0 + fine * 0.10);
				}
				int fringe = 3 + ((texelHash(vx, vy, vz, tx, 0) >>> 2) & 3);
				if (ty < fringe) {
					yield shadeColor(grassBase, 1.0 + fine * 0.075);
				}
				if (ty == fringe) {
					yield shadeColor(0xFF6B482E, 1.0 + fine * 0.08);
				}
				yield shadeColor(0xFF835B3D, 1.0 + fine * 0.11);
			}
			case VoxelDioramaVolume.MAT_DIRT -> shadeColor(0xFF825A3C, 1.0 + fine * 0.11);
			case VoxelDioramaVolume.MAT_MUD -> shadeColor(0xFF474147, 1.0 + fine * 0.09);
			case VoxelDioramaVolume.MAT_STONE -> {
				int hHoriz = texelHash(vx, vy, vz, tx >> 1, ty);
				double grain = (((hHoriz & 15) / 15.0) - 0.5) * 0.13;
				double strata = Math.sin(vy * 0.35 + Math.sin((vx + vz) * 0.05) * 1.6) * 0.04;
				yield shadeColor(0xFF828A94, 1.0 + grain + strata);
			}
			case VoxelDioramaVolume.MAT_DEEPSLATE -> {
				int hHoriz = texelHash(vx, vy, vz, tx >> 1, ty);
				double grain = (((hHoriz & 15) / 15.0) - 0.5) * 0.15;
				double cleavage = (ty == 4 || ty == 11) ? -0.07 : 0.0;
				yield shadeColor(0xFF4A5160, 1.0 + grain + cleavage);
			}
			case VoxelDioramaVolume.MAT_SAND -> {
				double ripple = Math.sin((tx + ty * 0.5) * 0.6) * 0.03;
				yield shadeColor(0xFFE5D69B, 1.0 + fine * 0.055 + ripple);
			}
			case VoxelDioramaVolume.MAT_SANDSTONE -> {
				if (ny != 0) {
					yield shadeColor(0xFFD9C788, 1.0 + fine * 0.06);
				}
				double band = (ty == 3 || ty == 9 || ty == 14) ? -0.08 : 0.02;
				yield shadeColor(0xFFD4C181, 1.0 + fine * 0.06 + band);
			}
			case VoxelDioramaVolume.MAT_RED_SAND -> shadeColor(0xFFC56B36, 1.0 + fine * 0.07);
			case VoxelDioramaVolume.MAT_TERRACOTTA_0 -> shadeColor(0xFFB86B37, 1.0 + fine * 0.05);
			case VoxelDioramaVolume.MAT_TERRACOTTA_1 -> shadeColor(0xFF913E2E, 1.0 + fine * 0.05);
			case VoxelDioramaVolume.MAT_TERRACOTTA_2 -> shadeColor(0xFFD2B49F, 1.0 + fine * 0.045);
			case VoxelDioramaVolume.MAT_TERRACOTTA_3 -> shadeColor(0xFFA75425, 1.0 + fine * 0.05);
			case VoxelDioramaVolume.MAT_TERRACOTTA_4 -> shadeColor(0xFF67402D, 1.0 + fine * 0.06);
			case VoxelDioramaVolume.MAT_SNOW -> {
				int base = (h & 7) == 0 ? 0xFFE1EFFB : 0xFFF2F8FE;
				yield shadeColor(base, 1.0 + fine * 0.025);
			}
			case VoxelDioramaVolume.MAT_ICE -> {
				boolean streak = ((tx + ty) & 7) == 0 || ((tx + ty) & 15) == 1;
				int base = streak ? 0xFFC5EBFB : 0xFF8CD0F2;
				yield shadeColor(base, 1.0 + fine * 0.04);
			}
			case VoxelDioramaVolume.MAT_PODZOL -> {
				if (ny > 0) {
					int base = (h & 5) == 0 ? 0xFF93683B : 0xFF724B2D;
					yield shadeColor(base, 1.0 + fine * 0.09);
				}
				if (ty < 4 && ny == 0) {
					yield shadeColor(0xFF754E2F, 1.0 + fine * 0.08);
				}
				yield shadeColor(0xFF81593B, 1.0 + fine * 0.10);
			}
			case VoxelDioramaVolume.MAT_MYCELIUM -> {
				if (ny > 0) {
					int base = (h & 7) == 0 ? 0xFF9A8A9C : 0xFF806B80;
					yield shadeColor(base, 1.0 + fine * 0.08);
				}
				if (ty < 4 && ny == 0) {
					yield shadeColor(0xFF7F6B7E, 1.0 + fine * 0.08);
				}
				yield shadeColor(0xFF80593D, 1.0 + fine * 0.10);
			}
			case VoxelDioramaVolume.MAT_CHERRY -> {
				if (ny > 0) {
					if ((h & 3) == 0) {
						yield (h & 4) == 0 ? 0xFFF4A9CD : 0xFFE67EB2;
					}
					yield shadeColor(0xFF6FB856, 1.0 + fine * 0.08);
				}
				if (ty < 4 && ny == 0) {
					yield (h & 7) == 0 ? 0xFFEC91BF : shadeColor(0xFF6CB553, 1.0 + fine * 0.08);
				}
				yield shadeColor(0xFF825B3D, 1.0 + fine * 0.10);
			}
			case VoxelDioramaVolume.MAT_BEDROCK -> {
				int b = (h & 3) == 0 ? 0xFF565D6A : ((h & 1) == 0 ? 0xFF282C34 : 0xFF3A404B);
				yield b;
			}
			case VoxelDioramaVolume.MAT_LAVA -> {
				int cell = texelHash(vx, vy, vz, tx >> 1, ty >> 1);
				if ((cell & 7) == 0) {
					yield 0xFFFFD84D;
				}
				yield (cell & 3) == 0 ? 0xFFCF300E : 0xFFF36319;
			}
			case VoxelDioramaVolume.MAT_NAN -> (((tx + ty) & 3) < 2) ? 0xFF9333EA : 0xFF3B0764;
			default -> shadeColor(0xFF808892, 1.0 + fine * 0.08);
		};
	}

	private static int biomeGrassColor(String biome) {
		return switch (biome) {
			case "forest", "dark_forest", "birch_forest" -> 0xFF4F983F;
			case "taiga", "snowy_taiga" -> 0xFF5A854B;
			case "swamp", "mangrove_swamp" -> 0xFF6C763B;
			case "savanna", "savanna_plateau" -> 0xFFA2AA4A;
			case "jungle" -> 0xFF42B136;
			case "cherry_grove" -> 0xFF72BA58;
			default -> 0xFF62B048;
		};
	}

	private static int texelHash(int vx, int vy, int vz, int tx, int ty) {
		int h = vx * 374761393 ^ vy * 668265263 ^ vz * 2147483647 ^ (tx * 1274126177) ^ (ty * 1103515245);
		h = (h ^ (h >>> 13)) * 1274126177;
		return h ^ (h >>> 16);
	}

	private static double frac01(double v) {
		double f = v - Math.floor(v);
		return Math.max(0.0, Math.min(0.999999, f));
	}

	// ---- ViewMode 3: Cross-Section (X x Y, world-aligned 4x8x4 lattice) ----

	private RenderResult renderCrossSection(
		RenderSnapshot snap,
		int bufW,
		int bufH,
		int logicalWidth,
		double effBppX,
		double effBppY,
		AtomicBoolean cancelled
	) {
		int[] pixels = new int[bufW * bufH];
		byte[] kinds = new byte[bufW * bufH];
		int[] surfacePy = new int[bufW];
		Arrays.fill(surfacePy, -1);
		String[] colBiomes = new String[bufW];

		long panFloorX = (long) Math.floor(snap.panX());
		long panFloorY = (long) Math.floor(snap.panY());
		long panFloorZ = (long) Math.floor(snap.panZ());
		double panFracX = snap.panX() - panFloorX;
		double panFracY = snap.panY() - panFloorY;
		double panFracZ = snap.panZ() - panFloorZ;

		BigInteger centerExactX = snap.anchorX().add(BigInteger.valueOf(panFloorX));
		BigInteger centerExactY = snap.anchorY().add(BigInteger.valueOf(panFloorY));
		BigInteger centerExactZ = snap.anchorZ().add(BigInteger.valueOf(panFloorZ));

		double halfSpanX = bufW * 0.5 * effBppX;
		double halfSpanY = bufH * 0.5 * effBppY;
		BigInteger minBlockX = centerExactX.add(BigInteger.valueOf((long) Math.floor(panFracX - halfSpanX)));
		BigInteger maxBlockX = centerExactX.add(BigInteger.valueOf((long) Math.ceil(panFracX + halfSpanX)));
		BigInteger minBlockY = centerExactY.add(BigInteger.valueOf((long) Math.floor(panFracY - halfSpanY)));
		BigInteger maxBlockY = centerExactY.add(BigInteger.valueOf((long) Math.ceil(panFracY + halfSpanY)));

		BigInteger startLatX = VoxelDioramaVolume.floorMultiplePow2(minBlockX, 2);
		BigInteger startLatY = VoxelDioramaVolume.floorMultiplePow2(minBlockY, 3);
		BigInteger startLatZ = VoxelDioramaVolume.floorMultiplePow2(centerExactZ, 2);

		long latXLong = maxBlockX.subtract(startLatX).longValue() / CubicTerrainSampler.CELL_SIZE_XZ + 2L;
		long latYLong = maxBlockY.subtract(startLatY).longValue() / CubicTerrainSampler.CELL_SIZE_Y + 3L;
		boolean useWorldLattice = latXLong >= 2L && latYLong >= 3L && latXLong * latYLong <= 200_000L;

		boolean smallCoords = snap.anchorX().bitLength() <= 40
			&& snap.anchorY().bitLength() <= 40
			&& snap.anchorZ().bitLength() <= 40;
		double baseCenterX = smallCoords ? snap.anchorX().doubleValue() + snap.panX() : 0.0;
		double baseCenterY = smallCoords ? snap.anchorY().doubleValue() + snap.panY() : 0.0;
		double baseCenterZ = smallCoords ? snap.anchorZ().doubleValue() + snap.panZ() : 0.0;
		double waterLevel = snap.settings().waterLevel;
		boolean lava = isLavaFluid(snap.settings());
		boolean modern = snap.useModernRouter();

		int strips = Math.min(bufW, WORKER_THREADS * 2);
		long[] stats = new long[strips * 5];

		if (useWorldLattice) {
			int latSizeX = (int) latXLong;
			int latSizeY = (int) latYLong;
			int latSizeZ = 2;
			double baseShiftX = centerExactX.subtract(startLatX).doubleValue();
			double baseShiftY = centerExactY.subtract(startLatY).doubleValue();
			double tz = Math.max(0.0, Math.min(1.0, (centerExactZ.subtract(startLatZ).doubleValue() + panFracZ) * 0.25));

			double[] latBiomeBase = new double[latSizeX * latSizeZ];
			double[] latBiomeVar = new double[latSizeX * latSizeZ];
			smoothCrossSectionBiomeGrid(snap, startLatX, latSizeX, latBiomeBase, latBiomeVar);

			int latTotal = latSizeX * latSizeZ * latSizeY;
			double[] latDensity = new double[latTotal];
			boolean[] latCave = new boolean[latTotal];
			double[] latTargetH = new double[latSizeX * latSizeZ];

			int latStrips = Math.min(WORKER_THREADS, latSizeX);
			List<Callable<Void>> latJobs = new ArrayList<>(latStrips);
			for (int s = 0; s < latStrips; s++) {
				int lxStart = (latSizeX * s) / latStrips;
				int lxEnd = (latSizeX * (s + 1)) / latStrips;
				if (lxStart >= lxEnd) {
					continue;
				}
				int sw = lxEnd - lxStart;
				latJobs.add(() -> {
					if (cancelled != null && cancelled.get()) {
						return null;
					}
					BigInteger stripStartX = startLatX.add(BigInteger.valueOf((long) lxStart * CubicTerrainSampler.CELL_SIZE_XZ));
					double[] sBase = new double[sw * latSizeZ];
					double[] sVar = new double[sw * latSizeZ];
					System.arraycopy(latBiomeBase, lxStart * latSizeZ, sBase, 0, sBase.length);
					System.arraycopy(latBiomeVar, lxStart * latSizeZ, sVar, 0, sVar.length);
					boolean[] sCave = new boolean[sw * latSizeZ * latSizeY];
					double[] sTarget = new double[sw * latSizeZ];
					double[] sDens = modern
						? snap.modernSampler().samplePreviewLatticeRegion(
							stripStartX, startLatY, startLatZ,
							sw, latSizeY, latSizeZ,
							sBase, sVar, sCave, sTarget
						)
						: snap.sampler().samplePreviewLatticeRegion(
							stripStartX, startLatY, startLatZ,
							sw, latSizeY, latSizeZ,
							sBase, sVar, sCave, sTarget
						);
					System.arraycopy(sDens, 0, latDensity, lxStart * latSizeZ * latSizeY, sDens.length);
					System.arraycopy(sCave, 0, latCave, lxStart * latSizeZ * latSizeY, sCave.length);
					System.arraycopy(sTarget, 0, latTargetH, lxStart * latSizeZ, sTarget.length);
					return null;
				});
			}
			if (!runParallel(latJobs, cancelled)) {
				return null;
			}

			double centerYDouble = centerExactY.doubleValue();
			List<Callable<Void>> jobs = new ArrayList<>(strips);
			for (int s = 0; s < strips; s++) {
				final int stripIdx = s;
				int xStart = (bufW * s) / strips;
				int xEnd = (bufW * (s + 1)) / strips;
				if (xStart >= xEnd) {
					continue;
				}
				jobs.add(() -> {
					long solidCount = 0;
					long openSkyCount = 0;
					long caveCount = 0;
					long fluidCount = 0;
					long nanCount = 0;

					for (int px = xStart; px < xEnd; px++) {
						if (cancelled != null && cancelled.get()) {
							return null;
						}
						double relX = (px - bufW * 0.5) * effBppX;
						double offX = panFracX + relX;
						double cellPosX = (baseShiftX + offX) * 0.25;
						int cx0 = Math.max(0, Math.min(latSizeX - 2, (int) Math.floor(cellPosX)));
						int cx1 = cx0 + 1;
						double tx = Math.max(0.0, Math.min(1.0, cellPosX - cx0));

						double localX = snap.panX() + relX;
						BigInteger bigX = smallCoords ? null : snap.anchorX().add(BigInteger.valueOf(Math.round(localX)));
						double worldXDouble = smallCoords ? (baseCenterX + relX) : localX;
						String biome = resolveCrossSectionBiome(snap, bigX, worldXDouble);
						colBiomes[px] = biome;

						int c00 = (cx0 * latSizeZ) * latSizeY;
						int c10 = (cx1 * latSizeZ) * latSizeY;
						int c01 = (cx0 * latSizeZ + 1) * latSizeY;
						int c11 = (cx1 * latSizeZ + 1) * latSizeY;
						double colTargetHeight = latTargetH[cx0 * latSizeZ];

						double topRelY = (bufH * 0.5) * effBppY;
						double topWorldYDouble = centerYDouble + panFracY + topRelY;
						boolean openToSky = true;
						if (topWorldYDouble < colTargetHeight - 6.0) {
							int topLy = latSizeY - 1;
							double a0 = VoxelDioramaVolume.trilerp(tx, latDensity[c00 + topLy], latDensity[c10 + topLy]);
							double a1 = VoxelDioramaVolume.trilerp(tx, latDensity[c01 + topLy], latDensity[c11 + topLy]);
							if (VoxelDioramaVolume.trilerp(tz, a0, a1) > 0.0) {
								openToSky = false;
							}
						}

						double solidDepthBlocks = 0.0;
						double solidBlocksAbove = openToSky ? 0.0 : 32.0;
						double airGapBlocks = openToSky ? 100.0 : 0.0;
						boolean inSurfaceCrust = false;
						boolean prevSolid = !openToSky;

						for (int py = 0; py < bufH; py++) {
							double relY = -(py - bufH * 0.5) * effBppY;
							double offY = panFracY + relY;
							double worldYDouble = centerYDouble + offY;
							double cellPosY = (baseShiftY + offY) * 0.125;
							int cy0 = Math.max(0, Math.min(latSizeY - 2, (int) Math.floor(cellPosY)));
							int cy1 = cy0 + 1;
							double ty = Math.max(0.0, Math.min(1.0, cellPosY - cy0));

							double d00 = VoxelDioramaVolume.trilerp(ty, latDensity[c00 + cy0], latDensity[c00 + cy1]);
							double d10 = VoxelDioramaVolume.trilerp(ty, latDensity[c10 + cy0], latDensity[c10 + cy1]);
							double d01 = VoxelDioramaVolume.trilerp(ty, latDensity[c01 + cy0], latDensity[c01 + cy1]);
							double d11 = VoxelDioramaVolume.trilerp(ty, latDensity[c11 + cy0], latDensity[c11 + cy1]);
							double dx0 = VoxelDioramaVolume.trilerp(tx, d00, d10);
							double dx1 = VoxelDioramaVolume.trilerp(tx, d01, d11);
							double d = VoxelDioramaVolume.trilerp(tz, dx0, dx1);

							int idx = py * bufW + px;
							if (Double.isNaN(d)) {
								if (modern) {
									if (worldYDouble <= ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL) {
										fluidCount++;
										kinds[idx] = (byte) MaterialKind.LAVA.ordinal();
										pixels[idx] = fluidColor(
											ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL - worldYDouble, true, py, px
										);
									} else {
										openSkyCount++;
										kinds[idx] = (byte) MaterialKind.AIR.ordinal();
										pixels[idx] = skyGradientColor(worldYDouble, waterLevel, py, bufH);
									}
								} else {
									nanCount++;
									kinds[idx] = (byte) MaterialKind.NAN.ordinal();
									pixels[idx] = fringeGlitchColor(px, py);
								}
								prevSolid = false;
								inSurfaceCrust = false;
								continue;
							}

							if (d > 0.0) {
								solidCount++;
								kinds[idx] = (byte) MaterialKind.SOLID.ordinal();
								boolean isExposedTop = false;
								if (!prevSolid) {
									solidDepthBlocks = 0.0;
									isExposedTop = openToSky && (solidBlocksAbove == 0.0 || (solidBlocksAbove < 10.0 && airGapBlocks >= 12.0));
									inSurfaceCrust = isExposedTop;
									if (isExposedTop && surfacePy[px] < 0) {
										surfacePy[px] = py;
									}
								}
								pixels[idx] = crossSectionSolidColor(
									biome, worldXDouble, worldYDouble, solidDepthBlocks, solidBlocksAbove, waterLevel, inSurfaceCrust, isExposedTop
								);
								solidDepthBlocks += effBppY;
								solidBlocksAbove += effBppY;
								airGapBlocks = 0.0;
								if (solidBlocksAbove >= 12.0) {
									openToSky = false;
								}
								prevSolid = true;
							} else {
								airGapBlocks += effBppY;
								boolean carvedByCave = latCave[c00 + cy0] || latCave[c10 + cy0] || latCave[c00 + cy1];
								if (modern && worldYDouble <= ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL) {
									fluidCount++;
									kinds[idx] = (byte) MaterialKind.LAVA.ordinal();
									pixels[idx] = fluidColor(
										ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL - worldYDouble, true, py, px
									);
								} else if (carvedByCave) {
									caveCount++;
									kinds[idx] = (byte) MaterialKind.CAVE.ordinal();
									pixels[idx] = caveBackdropColor(worldYDouble, px, py);
								} else if (!openToSky
									&& (worldYDouble <= waterLevel
										|| (solidBlocksAbove >= 22.0 && worldYDouble < colTargetHeight - 10.0))) {
									caveCount++;
									kinds[idx] = (byte) MaterialKind.CAVE.ordinal();
									pixels[idx] = caveBackdropColor(worldYDouble, px, py);
								} else if (worldYDouble <= waterLevel) {
									fluidCount++;
									kinds[idx] = (byte) (lava ? MaterialKind.LAVA.ordinal() : MaterialKind.WATER.ordinal());
									pixels[idx] = fluidColor(waterLevel - worldYDouble, lava, py, px);
								} else {
									openSkyCount++;
									kinds[idx] = (byte) MaterialKind.AIR.ordinal();
									pixels[idx] = skyGradientColor(worldYDouble, waterLevel, py, bufH);
								}
								if (prevSolid && py > 0) {
									int aboveIdx = (py - 1) * bufW + px;
									if (kinds[aboveIdx] == (byte) MaterialKind.SOLID.ordinal()) {
										pixels[aboveIdx] = shadeColor(pixels[aboveIdx], 0.85);
									}
								}
								prevSolid = false;
								inSurfaceCrust = false;
							}
						}
					}

					int off = stripIdx * 5;
					stats[off] = solidCount;
					stats[off + 1] = openSkyCount;
					stats[off + 2] = caveCount;
					stats[off + 3] = fluidCount;
					stats[off + 4] = nanCount;
					return null;
				});
			}
			if (!runParallel(jobs, cancelled)) {
				return null;
			}
		} else {
			List<Callable<Void>> jobs = new ArrayList<>(strips);
			for (int s = 0; s < strips; s++) {
				final int stripIdx = s;
				int xStart = (bufW * s) / strips;
				int xEnd = (bufW * (s + 1)) / strips;
				if (xStart >= xEnd) {
					continue;
				}
				jobs.add(() -> {
					CubicTerrainSampler.PreviewSample sample = new CubicTerrainSampler.PreviewSample();
					double[] profileBuf = new double[2];
					long solidCount = 0;
					long openSkyCount = 0;
					long caveCount = 0;
					long fluidCount = 0;
					long nanCount = 0;

					for (int px = xStart; px < xEnd; px++) {
						if (cancelled != null && cancelled.get()) {
							return null;
						}
						double relX = (px - bufW * 0.5) * effBppX;
						double localX = snap.panX() + relX;
						BigInteger bigX = smallCoords ? null : snap.anchorX().add(BigInteger.valueOf(Math.round(localX)));
						double worldXDouble = smallCoords ? (baseCenterX + relX) : localX;

						String biome = resolveCrossSectionBiome(snap, bigX, worldXDouble);
						colBiomes[px] = biome;
						blendedCrossSectionProfile(snap, bigX, worldXDouble, biome, profileBuf);

						CubicTerrainSampler.PreviewColumn column = smallCoords
							? snap.sampler().preparePreviewColumnDouble(worldXDouble, baseCenterZ, profileBuf[0], profileBuf[1])
							: snap.sampler().preparePreviewColumn(
								bigX, snap.anchorZ().add(BigInteger.valueOf(Math.round(snap.panZ()))), profileBuf[0], profileBuf[1]
							);

						double topRelY = (bufH * 0.5) * effBppY;
						double topWorldYDouble = smallCoords ? (baseCenterY + topRelY) : (snap.anchorY().doubleValue() + snap.panY() + topRelY);
						boolean openToSky = true;
						if (topWorldYDouble < column.targetHeight() - 6.0) {
							double probeAboveY = topWorldYDouble + Math.max(8.0, effBppY * 4.0);
							double aboveD = smallCoords
								? snap.sampler().samplePreviewInColumnDouble(worldXDouble, probeAboveY, baseCenterZ, column, null)
								: snap.sampler().samplePreviewInColumn(
									bigX,
									snap.anchorY().add(BigInteger.valueOf(Math.round(snap.panY() + topRelY + Math.max(8.0, effBppY * 4.0)))),
									snap.anchorZ().add(BigInteger.valueOf(Math.round(snap.panZ()))),
									column,
									null
								);
							if (aboveD > 0.0) {
								openToSky = false;
							}
						}

						double solidDepthBlocks = 0.0;
						double solidBlocksAbove = openToSky ? 0.0 : 32.0;
						double airGapBlocks = openToSky ? 100.0 : 0.0;
						boolean inSurfaceCrust = false;
						boolean prevSolid = !openToSky;

						for (int py = 0; py < bufH; py++) {
							double relY = -(py - bufH * 0.5) * effBppY;
							double worldYDouble = smallCoords ? (baseCenterY + relY) : (snap.anchorY().doubleValue() + snap.panY() + relY);

							double d;
							if (modern) {
								BigInteger bigPtX = bigX != null ? bigX : BigInteger.valueOf(Math.round(worldXDouble));
								BigInteger bigPtY = snap.anchorY().add(BigInteger.valueOf(Math.round(snap.panY() + relY)));
								BigInteger bigPtZ = snap.anchorZ().add(BigInteger.valueOf(Math.round(snap.panZ())));
								d = snap.modernSampler().samplePoint(bigPtX, bigPtY, bigPtZ, profileBuf[0], profileBuf[1]);
								sample.carvedByCave = false;
							} else if (smallCoords) {
								d = snap.sampler().samplePreviewInColumnDouble(worldXDouble, worldYDouble, baseCenterZ, column, sample);
							} else {
								BigInteger bigY = snap.anchorY().add(BigInteger.valueOf(Math.round(snap.panY() + relY)));
								BigInteger bigZ = snap.anchorZ().add(BigInteger.valueOf(Math.round(snap.panZ())));
								d = snap.sampler().samplePreviewInColumn(bigX, bigY, bigZ, column, sample);
							}

							int idx = py * bufW + px;
							if (Double.isNaN(d)) {
								if (modern) {
									if (worldYDouble <= ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL) {
										fluidCount++;
										kinds[idx] = (byte) MaterialKind.LAVA.ordinal();
										pixels[idx] = fluidColor(
											ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL - worldYDouble, true, py, px
										);
									} else {
										openSkyCount++;
										kinds[idx] = (byte) MaterialKind.AIR.ordinal();
										pixels[idx] = skyGradientColor(worldYDouble, waterLevel, py, bufH);
									}
								} else {
									nanCount++;
									kinds[idx] = (byte) MaterialKind.NAN.ordinal();
									pixels[idx] = fringeGlitchColor(px, py);
								}
								prevSolid = false;
								inSurfaceCrust = false;
								continue;
							}

							if (d > 0.0) {
								solidCount++;
								kinds[idx] = (byte) MaterialKind.SOLID.ordinal();
								boolean isExposedTop = false;
								if (!prevSolid) {
									solidDepthBlocks = 0.0;
									isExposedTop = openToSky && (solidBlocksAbove == 0.0 || (solidBlocksAbove < 10.0 && airGapBlocks >= 12.0));
									inSurfaceCrust = isExposedTop;
									if (isExposedTop && surfacePy[px] < 0) {
										surfacePy[px] = py;
									}
								}
								pixels[idx] = crossSectionSolidColor(
									biome, worldXDouble, worldYDouble, solidDepthBlocks, solidBlocksAbove, waterLevel, inSurfaceCrust, isExposedTop
								);
								solidDepthBlocks += effBppY;
								solidBlocksAbove += effBppY;
								airGapBlocks = 0.0;
								if (solidBlocksAbove >= 12.0) {
									openToSky = false;
								}
								prevSolid = true;
							} else {
								airGapBlocks += effBppY;
								if (modern && worldYDouble <= ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL) {
									fluidCount++;
									kinds[idx] = (byte) MaterialKind.LAVA.ordinal();
									pixels[idx] = fluidColor(
										ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL - worldYDouble, true, py, px
									);
								} else if (sample.carvedByCave) {
									caveCount++;
									kinds[idx] = (byte) MaterialKind.CAVE.ordinal();
									pixels[idx] = caveBackdropColor(worldYDouble, px, py);
								} else if (!openToSky
									&& (worldYDouble <= waterLevel
										|| (solidBlocksAbove >= 22.0 && worldYDouble < column.targetHeight() - 10.0))) {
									caveCount++;
									kinds[idx] = (byte) MaterialKind.CAVE.ordinal();
									pixels[idx] = caveBackdropColor(worldYDouble, px, py);
								} else if (worldYDouble <= waterLevel) {
									fluidCount++;
									kinds[idx] = (byte) (lava ? MaterialKind.LAVA.ordinal() : MaterialKind.WATER.ordinal());
									pixels[idx] = fluidColor(waterLevel - worldYDouble, lava, py, px);
								} else {
									openSkyCount++;
									kinds[idx] = (byte) MaterialKind.AIR.ordinal();
									pixels[idx] = skyGradientColor(worldYDouble, waterLevel, py, bufH);
								}
								if (prevSolid && py > 0) {
									int aboveIdx = (py - 1) * bufW + px;
									if (kinds[aboveIdx] == (byte) MaterialKind.SOLID.ordinal()) {
										pixels[aboveIdx] = shadeColor(pixels[aboveIdx], 0.85);
									}
								}
								prevSolid = false;
								inSurfaceCrust = false;
							}
						}
					}

					int off = stripIdx * 5;
					stats[off] = solidCount;
					stats[off + 1] = openSkyCount;
					stats[off + 2] = caveCount;
					stats[off + 3] = fluidCount;
					stats[off + 4] = nanCount;
					return null;
				});
			}
			if (!runParallel(jobs, cancelled)) {
				return null;
			}
		}

		// Assemble logical-pixel biome bands and apply surface slope highlights.
		List<BiomeBand> bands = new ArrayList<>();
		double toLogical = (double) logicalWidth / bufW;
		String currentBiome = null;
		int bandStart = 0;
		for (int px = 0; px < bufW; px++) {
			String b = colBiomes[px];
			if (b != null && !b.equals(currentBiome)) {
				if (currentBiome != null) {
					bands.add(new BiomeBand(
						(int) Math.round(bandStart * toLogical),
						(int) Math.round(px * toLogical),
						currentBiome,
						formatBiomeName(currentBiome)
					));
				}
				currentBiome = b;
				bandStart = px;
			}
		}
		if (currentBiome != null) {
			bands.add(new BiomeBand(
				(int) Math.round(bandStart * toLogical),
				logicalWidth,
				currentBiome,
				formatBiomeName(currentBiome)
			));
		}

		for (int px = 1; px < bufW - 1; px++) {
			int sy = surfacePy[px];
			if (sy >= 0 && sy < bufH) {
				int leftY = surfacePy[px - 1];
				int rightY = surfacePy[px + 1];
				if (leftY >= 0 && rightY >= 0) {
					int slope = rightY - leftY;
					double factor = slope > 0 ? 1.08 : (slope < 0 ? 0.92 : 1.03);
					int idx = sy * bufW + px;
					pixels[idx] = shadeColor(pixels[idx], factor);
				}
			}
		}

		long solid = 0;
		long openSky = 0;
		long cave = 0;
		long fluid = 0;
		long nan = 0;
		for (int s = 0; s < strips; s++) {
			int off = s * 5;
			solid += stats[off];
			openSky += stats[off + 1];
			cave += stats[off + 2];
			fluid += stats[off + 3];
			nan += stats[off + 4];
		}

		TerrainHealth health = computeHealth(solid, openSky, cave, fluid, nan, snap.viewingFringeLands());
		return new RenderResult(bufW, bufH, pixels, health, Collections.unmodifiableList(bands));
	}

	// ---- ViewMode 4: Top-Down Shaded Relief Heightmap (world-aligned 4x8x4 lattice) ----

	private RenderResult renderTopDown(
		RenderSnapshot snap,
		int bufW,
		int bufH,
		double effBppX,
		double effBppZ,
		AtomicBoolean cancelled
	) {
		int total = bufW * bufH;
		int[] pixels = new int[total];
		double[] heights = new double[total];
		boolean[] hasSolid = new boolean[total];
		boolean[] lavaSea = new boolean[total];
		String[] biomes = new String[total];

		long panFloorX = (long) Math.floor(snap.panX());
		long panFloorY = (long) Math.floor(snap.panY());
		long panFloorZ = (long) Math.floor(snap.panZ());
		double panFracX = snap.panX() - panFloorX;
		double panFracY = snap.panY() - panFloorY;
		double panFracZ = snap.panZ() - panFloorZ;

		BigInteger centerExactX = snap.anchorX().add(BigInteger.valueOf(panFloorX));
		BigInteger centerExactY = snap.anchorY().add(BigInteger.valueOf(panFloorY));
		BigInteger centerExactZ = snap.anchorZ().add(BigInteger.valueOf(panFloorZ));

		double centerY = snap.anchorY().doubleValue() + snap.panY();
		double spanY = Math.max(192.0, snap.settings().actualHeight * 0.85);
		double minY = centerY - spanY * 0.55;
		double maxY = centerY + spanY * 0.75;
		double waterLevel = snap.settings().waterLevel;
		boolean lava = isLavaFluid(snap.settings());
		boolean modern = snap.useModernRouter();
		String lockedBiome = lockedBiomePath(snap.settings());
		long climateSeed = snap.bigSeed().toVanillaLong();

		double halfSpanX = bufW * 0.5 * effBppX;
		double halfSpanZ = bufH * 0.5 * effBppZ;
		BigInteger minBlockX = centerExactX.add(BigInteger.valueOf((long) Math.floor(panFracX - halfSpanX)));
		BigInteger maxBlockX = centerExactX.add(BigInteger.valueOf((long) Math.ceil(panFracX + halfSpanX)));
		BigInteger minBlockZ = centerExactZ.add(BigInteger.valueOf((long) Math.floor(panFracZ - halfSpanZ)));
		BigInteger maxBlockZ = centerExactZ.add(BigInteger.valueOf((long) Math.ceil(panFracZ + halfSpanZ)));
		BigInteger minBlockY = centerExactY.add(BigInteger.valueOf((long) Math.floor(panFracY - spanY * 0.55)));
		BigInteger maxBlockY = centerExactY.add(BigInteger.valueOf((long) Math.ceil(panFracY + spanY * 0.75)));

		int stepShiftXZ = (modern && effBppX >= 1.5) ? 3 : 2;
		int stepXZ = 1 << stepShiftXZ;
		double invStepXZ = 1.0 / stepXZ;
		BigInteger startLatX = VoxelDioramaVolume.floorMultiplePow2(minBlockX, stepShiftXZ);
		BigInteger startLatZ = VoxelDioramaVolume.floorMultiplePow2(minBlockZ, stepShiftXZ);
		BigInteger startLatY = VoxelDioramaVolume.floorMultiplePow2(minBlockY, 3);

		long latXLong = maxBlockX.subtract(startLatX).longValue() / stepXZ + 2L;
		long latZLong = maxBlockZ.subtract(startLatZ).longValue() / stepXZ + 2L;
		long latYLong = maxBlockY.subtract(startLatY).longValue() / CubicTerrainSampler.CELL_SIZE_Y + 2L;
		boolean useWorldLattice = latXLong >= 2L && latZLong >= 2L && latYLong >= 2L
			&& latXLong * latZLong <= 96_000L && latYLong <= 96L;

		boolean smallXZ = snap.anchorX().bitLength() <= 40 && snap.anchorZ().bitLength() <= 40;
		double baseCenterX = smallXZ ? snap.anchorX().doubleValue() + snap.panX() : 0.0;
		double baseCenterZ = smallXZ ? snap.anchorZ().doubleValue() + snap.panZ() : 0.0;

		int strips = Math.min(bufH, WORKER_THREADS * 2);
		double[] stripFracs = new double[strips * 4]; // solid, air, fluid, nan

		if (useWorldLattice) {
			int latSizeX = (int) latXLong;
			int latSizeZ = (int) latZLong;
			int latSizeY = (int) latYLong;
			double baseShiftX = centerExactX.subtract(startLatX).doubleValue();
			double baseShiftZ = centerExactZ.subtract(startLatZ).doubleValue();
			double startLatYDouble = startLatY.doubleValue();

			int latCols = latSizeX * latSizeZ;
			double[] latBiomeBase = new double[latCols];
			double[] latBiomeVar = new double[latCols];
			VoxelDioramaVolume.smoothBiomeGrid5x5(
				startLatX, startLatZ, stepXZ, latSizeX, latSizeZ,
				lockedBiome, climateSeed, snap.biomeSize(), snap.biomeOffset(),
				latBiomeBase, latBiomeVar
			);

			double[] latDensity = new double[latCols * latSizeY];
			int latStrips = Math.min(WORKER_THREADS, latSizeX);
			List<Callable<Void>> latJobs = new ArrayList<>(latStrips);
			for (int s = 0; s < latStrips; s++) {
				int lxStart = (latSizeX * s) / latStrips;
				int lxEnd = (latSizeX * (s + 1)) / latStrips;
				if (lxStart >= lxEnd) {
					continue;
				}
				int sw = lxEnd - lxStart;
				latJobs.add(() -> {
					if (cancelled != null && cancelled.get()) {
						return null;
					}
					BigInteger stripStartX = startLatX.add(BigInteger.valueOf((long) lxStart * stepXZ));
					double[] sBase = new double[sw * latSizeZ];
					double[] sVar = new double[sw * latSizeZ];
					System.arraycopy(latBiomeBase, lxStart * latSizeZ, sBase, 0, sBase.length);
					System.arraycopy(latBiomeVar, lxStart * latSizeZ, sVar, 0, sVar.length);
					double[] sDens = modern
						? snap.modernSampler().samplePreviewLatticeRegion(
							stripStartX, startLatY, startLatZ,
							stepXZ, CubicTerrainSampler.CELL_SIZE_Y,
							sw, latSizeY, latSizeZ,
							sBase, sVar, null, null
						)
						: snap.sampler().samplePreviewLatticeRegion(
							stripStartX, startLatY, startLatZ,
							sw, latSizeY, latSizeZ,
							sBase, sVar, null, null
						);
					System.arraycopy(sDens, 0, latDensity, lxStart * latSizeZ * latSizeY, sDens.length);
					return null;
				});
			}
			if (!runParallel(latJobs, cancelled)) {
				return null;
			}

			double climateBaseX = VoxelDioramaVolume.climateCoordDouble(centerExactX);
			double climateBaseZ = VoxelDioramaVolume.climateCoordDouble(centerExactZ);
			List<Callable<Void>> reconJobs = new ArrayList<>(strips);
			for (int s = 0; s < strips; s++) {
				final int stripIdx = s;
				int yStart = (bufH * s) / strips;
				int yEnd = (bufH * (s + 1)) / strips;
				if (yStart >= yEnd) {
					continue;
				}
				reconJobs.add(() -> {
					double sSum = 0.0, aSum = 0.0, fSum = 0.0, nSum = 0.0;
					for (int py = yStart; py < yEnd; py++) {
						if (cancelled != null && cancelled.get()) {
							return null;
						}
						double offZ = panFracZ + (py - bufH * 0.5) * effBppZ;
						double cellPosZ = (baseShiftZ + offZ) * invStepXZ;
						int cz0 = Math.max(0, Math.min(latSizeZ - 2, (int) Math.floor(cellPosZ)));
						int cz1 = cz0 + 1;
						double tz = Math.max(0.0, Math.min(1.0, cellPosZ - cz0));
						double climateZ = climateBaseZ + offZ;

						for (int px = 0; px < bufW; px++) {
							double offX = panFracX + (px - bufW * 0.5) * effBppX;
							double cellPosX = (baseShiftX + offX) * invStepXZ;
							int cx0 = Math.max(0, Math.min(latSizeX - 2, (int) Math.floor(cellPosX)));
							int cx1 = cx0 + 1;
							double tx = Math.max(0.0, Math.min(1.0, cellPosX - cx0));
							double climateX = climateBaseX + offX;

							int idx = py * bufW + px;
							biomes[idx] = lockedBiome != null
								? lockedBiome
								: VoxelDioramaVolume.resolveOrganicBiome(climateX, climateZ, climateSeed, snap.biomeSize(), snap.biomeOffset());

							int c00 = (cx0 * latSizeZ + cz0) * latSizeY;
							int c10 = (cx1 * latSizeZ + cz0) * latSizeY;
							int c01 = (cx0 * latSizeZ + cz1) * latSizeY;
							int c11 = (cx1 * latSizeZ + cz1) * latSizeY;

							boolean foundSolid = false;
							boolean foundNan = false;
							double sy = minY;

							int topCell = latSizeY - 2;
							double dHi = VoxelDioramaVolume.trilerp(
								tz,
								VoxelDioramaVolume.trilerp(tx, latDensity[c00 + topCell + 1], latDensity[c10 + topCell + 1]),
								VoxelDioramaVolume.trilerp(tx, latDensity[c01 + topCell + 1], latDensity[c11 + topCell + 1])
							);
							if (Double.isNaN(dHi)) {
								foundNan = true;
							} else if (dHi > 0.0) {
								foundSolid = true;
								sy = maxY;
							} else {
								for (int cy = topCell; cy >= 0; cy--) {
									double dLo = VoxelDioramaVolume.trilerp(
										tz,
										VoxelDioramaVolume.trilerp(tx, latDensity[c00 + cy], latDensity[c10 + cy]),
										VoxelDioramaVolume.trilerp(tx, latDensity[c01 + cy], latDensity[c11 + cy])
									);
									if (Double.isNaN(dLo)) {
										foundNan = true;
										break;
									}
									if (dLo > 0.0) {
										double cellBottomY = startLatYDouble + (double) cy * CubicTerrainSampler.CELL_SIZE_Y;
										double frac = (!Double.isFinite(dLo) || !Double.isFinite(dHi) || dLo == dHi)
											? 0.5
											: Math.max(0.0, Math.min(1.0, dLo / (dLo - dHi)));
										sy = Math.max(minY, Math.min(maxY, cellBottomY + frac * CubicTerrainSampler.CELL_SIZE_Y));
										foundSolid = true;
										break;
									}
									dHi = dLo;
								}
							}

							if (foundNan) {
								if (modern) {
									lavaSea[idx] = true;
									hasSolid[idx] = true;
									heights[idx] = ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL;
									fSum += 1.0;
								} else {
									heights[idx] = Double.NaN;
									nSum += 1.0;
								}
							} else if (!foundSolid) {
								hasSolid[idx] = false;
								heights[idx] = minY;
								aSum += 1.0;
							} else {
								hasSolid[idx] = true;
								heights[idx] = sy;
								if (sy >= maxY - 1.0e-4) {
									sSum += 1.0;
								} else {
									double sFrac = Math.max(0.0, Math.min(1.0, (sy - minY) / spanY));
									double fFrac = sy < waterLevel ? Math.max(0.0, Math.min(waterLevel, maxY) - sy) / spanY : 0.0;
									double aFrac = Math.max(0.0, 1.0 - sFrac - fFrac);
									sSum += sFrac;
									fSum += fFrac;
									aSum += aFrac;
								}
							}
						}
					}
					int off = stripIdx * 4;
					stripFracs[off] = sSum;
					stripFracs[off + 1] = aSum;
					stripFracs[off + 2] = fSum;
					stripFracs[off + 3] = nSum;
					return null;
				});
			}
			if (!runParallel(reconJobs, cancelled)) {
				return null;
			}
		} else {
			List<Callable<Void>> directJobs = new ArrayList<>(strips);
			for (int s = 0; s < strips; s++) {
				final int stripIdx = s;
				int yStart = (bufH * s) / strips;
				int yEnd = (bufH * (s + 1)) / strips;
				if (yStart >= yEnd) {
					continue;
				}
				directJobs.add(() -> {
					double[] profile = new double[2];
					double sSum = 0.0, aSum = 0.0, fSum = 0.0, nSum = 0.0;
					for (int py = yStart; py < yEnd; py++) {
						if (cancelled != null && cancelled.get()) {
							return null;
						}
						double relZ = (py - bufH * 0.5) * effBppZ;
						double localZ = snap.panZ() + relZ;
						BigInteger bigZ = smallXZ ? null : snap.anchorZ().add(BigInteger.valueOf(Math.round(localZ)));
						double worldZ = smallXZ ? (baseCenterZ + relZ) : localZ;
						double prevHint = py > yStart ? heights[(py - 1) * bufW] : Double.NaN;

						for (int px = 0; px < bufW; px++) {
							double relX = (px - bufW * 0.5) * effBppX;
							double localX = snap.panX() + relX;
							double worldX = smallXZ ? (baseCenterX + relX) : localX;

							String biome = lockedBiome != null
								? lockedBiome
								: VoxelDioramaVolume.resolveOrganicBiome(worldX, worldZ, climateSeed, snap.biomeSize(), snap.biomeOffset());
							VoxelDioramaVolume.sampleOrganicProfile(worldX, worldZ, lockedBiome, biome, climateSeed, snap.biomeSize(), snap.biomeOffset(), profile);

							double sy;
							BigInteger bigX = null;
							if (modern) {
								bigX = snap.anchorX().add(BigInteger.valueOf(Math.round(localX)));
								BigInteger wz = smallXZ ? BigInteger.valueOf(Math.round(worldZ)) : bigZ;
								sy = estimateModernSurfaceY(snap.modernSampler(), bigX, wz, profile[0], profile[1], minY, maxY);
							} else if (smallXZ && Math.abs(minY) < 1.0e12 && Math.abs(maxY) < 1.0e12) {
								sy = snap.sampler().estimateSurfaceYDouble(worldX, worldZ, profile[0], profile[1], minY, maxY, prevHint);
							} else {
								bigX = snap.anchorX().add(BigInteger.valueOf(Math.round(localX)));
								BigInteger wz = smallXZ ? BigInteger.valueOf(Math.round(worldZ)) : bigZ;
								sy = snap.sampler().estimateSurfaceYWithHint(bigX, wz, profile[0], profile[1], minY, maxY, prevHint);
							}

							int idx = py * bufW + px;
							biomes[idx] = biome;
							heights[idx] = sy;
							if (!Double.isFinite(sy)) {
								if (modern) {
									lavaSea[idx] = true;
									hasSolid[idx] = true;
									heights[idx] = ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL;
									fSum += 1.0;
								} else {
									nSum += 1.0;
								}
								prevHint = Double.NaN;
								continue;
							}
							if (sy <= minY + 1.0e-4) {
								double bottomD;
								if (modern) {
									BigInteger wx = bigX != null ? bigX : snap.anchorX().add(BigInteger.valueOf(Math.round(localX)));
									BigInteger wz = smallXZ ? BigInteger.valueOf(Math.round(worldZ)) : bigZ;
									bottomD = snap.modernSampler().samplePoint(wx, BigInteger.valueOf(Math.round(minY)), wz, profile[0], profile[1]);
								} else if (smallXZ && Math.abs(minY) < 1.0e12) {
									CubicTerrainSampler.PreviewColumn bCol = snap.sampler().preparePreviewColumnDouble(worldX, worldZ, profile[0], profile[1]);
									bottomD = snap.sampler().samplePreviewInColumnDouble(worldX, minY, worldZ, bCol, null);
								} else {
									BigInteger wx = bigX != null ? bigX : snap.anchorX().add(BigInteger.valueOf(Math.round(localX)));
									BigInteger wz = smallXZ ? BigInteger.valueOf(Math.round(worldZ)) : bigZ;
									bottomD = snap.sampler().samplePreviewDensityAt(wx, BigInteger.valueOf(Math.round(minY)), wz, profile[0], profile[1]);
								}
								if (!Double.isFinite(bottomD)) {
									if (modern) {
										lavaSea[idx] = true;
										hasSolid[idx] = true;
										heights[idx] = ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL;
										fSum += 1.0;
									} else {
										heights[idx] = Double.NaN;
										nSum += 1.0;
									}
									prevHint = Double.NaN;
								} else if (bottomD > 0.0) {
									hasSolid[idx] = true;
									double fluidH = Math.max(0.0, Math.min(waterLevel, maxY) - minY);
									sSum += 0.02;
									fSum += fluidH / spanY;
									aSum += Math.max(0.0, 1.0 - 0.02 - fluidH / spanY);
									prevHint = minY;
								} else {
									hasSolid[idx] = false;
									aSum += 1.0;
									prevHint = Double.NaN;
								}
							} else if (sy >= maxY - 1.0e-4) {
								hasSolid[idx] = true;
								sSum += 1.0;
								prevHint = maxY;
							} else {
								hasSolid[idx] = true;
								double sFrac = Math.max(0.0, Math.min(1.0, (sy - minY) / spanY));
								double fFrac = sy < waterLevel ? Math.max(0.0, Math.min(waterLevel, maxY) - sy) / spanY : 0.0;
								double aFrac = Math.max(0.0, 1.0 - sFrac - fFrac);
								sSum += sFrac;
								fSum += fFrac;
								aSum += aFrac;
								prevHint = sy;
							}
						}
					}
					int off = stripIdx * 4;
					stripFracs[off] = sSum;
					stripFracs[off + 1] = aSum;
					stripFracs[off + 2] = fSum;
					stripFracs[off + 3] = nSum;
					return null;
				});
			}
			if (!runParallel(directJobs, cancelled)) {
				return null;
			}
		}

		// Parallel Pass 2: NW-sun shaded relief, bathymetry, shoreline rim, and contour hairlines
		List<Callable<Void>> shadeJobs = new ArrayList<>(strips);
		for (int s = 0; s < strips; s++) {
			int yStart = (bufH * s) / strips;
			int yEnd = (bufH * (s + 1)) / strips;
			if (yStart >= yEnd) {
				continue;
			}
			shadeJobs.add(() -> {
				for (int py = yStart; py < yEnd; py++) {
					if (cancelled != null && cancelled.get()) {
						return null;
					}
					for (int px = 0; px < bufW; px++) {
						int idx = py * bufW + px;
						if (lavaSea[idx]) {
							pixels[idx] = fluidColor(2.0, true, py, px);
							continue;
						}
						double h = heights[idx];
						if (!Double.isFinite(h)) {
							pixels[idx] = fringeGlitchColor(px, py);
							continue;
						}
						if (!hasSolid[idx]) {
							pixels[idx] = (((px >> 2) + (py >> 2)) & 1) == 0 ? 0xFF0C1018 : 0xFF101622;
							continue;
						}
						double hL = heights[py * bufW + Math.max(0, px - 1)];
						double hR = heights[py * bufW + Math.min(bufW - 1, px + 1)];
						double hU = heights[Math.max(0, py - 1) * bufW + px];
						double hD = heights[Math.min(bufH - 1, py + 1) * bufW + px];
						if (!Double.isFinite(hL)) hL = h;
						if (!Double.isFinite(hR)) hR = h;
						if (!Double.isFinite(hU)) hU = h;
						if (!Double.isFinite(hD)) hD = h;

						double dzdx = (hR - hL) / Math.max(1.0, 2.0 * effBppX);
						double dzdz = (hD - hU) / Math.max(1.0, 2.0 * effBppZ);
						double invLen = 1.0 / Math.sqrt(dzdx * dzdx + dzdz * dzdz + 1.0);
						double dot = (-dzdx * -0.60 + 1.0 * 0.58 + -dzdz * -0.55) * invLen;
						double shade = Math.max(0.54, Math.min(1.30, 0.42 + dot * 1.10));
						double slope = Math.sqrt(dzdx * dzdx + dzdz * dzdz);

						if (h <= waterLevel) {
							double depth = waterLevel - h;
							int fluid = fluidColor(depth, lava, py, px);
							double bathyShade = 0.88 + (shade - 0.88) * 0.30;
							int shadedFluid = shadeColor(fluid, bathyShade);
							boolean nearLand = hL > waterLevel || hR > waterLevel || hU > waterLevel || hD > waterLevel;
							if (nearLand && depth < 3.5) {
								shadedFluid = lava ? blendRgb(shadedFluid, 0xFFFFD166, 0.35) : blendRgb(shadedFluid, 0xFFA5F3FC, 0.42);
							}
							pixels[idx] = shadedFluid;
						} else {
							String biome = biomes[idx];
							double aboveWater = h - waterLevel;
							int baseColor = topDownSurfaceColor(biome, h, aboveWater, slope);
							if (aboveWater < 2.2 && !isBadlands(biome) && !biome.equals("jagged_peaks") && !biome.equals("snowy_slopes")) {
								baseColor = blendRgb(baseColor, 0xFFD9CA96, (2.2 - aboveWater) / 2.2 * 0.55);
							}
							int color = shadeColor(baseColor, shade);
							int band = (int) Math.floor(h / 16.0);
							if (band != (int) Math.floor(hR / 16.0) || band != (int) Math.floor(hD / 16.0)) {
								color = shadeColor(color, 0.90);
							}
							pixels[idx] = color;
						}
					}
				}
				return null;
			});
		}
		if (!runParallel(shadeJobs, cancelled)) {
			return null;
		}

		double solidFracSum = 0.0, airFracSum = 0.0, fluidFracSum = 0.0, nanFracSum = 0.0;
		for (int s = 0; s < strips; s++) {
			int off = s * 4;
			solidFracSum += stripFracs[off];
			airFracSum += stripFracs[off + 1];
			fluidFracSum += stripFracs[off + 2];
			nanFracSum += stripFracs[off + 3];
		}

		TerrainHealth health = computeHealthFractions(
			solidFracSum / total,
			airFracSum / total,
			airFracSum / total,
			fluidFracSum / total,
			nanFracSum / total,
			snap.viewingFringeLands()
		);
		return new RenderResult(bufW, bufH, pixels, health, List.of());
	}

	private static double estimateModernSurfaceY(
		ModernNoiseRouterPreviewSampler modernSampler,
		BigInteger worldX,
		BigInteger worldZ,
		double biomeBase,
		double biomeVar,
		double minY,
		double maxY
	) {
		BigInteger startX = VoxelDioramaVolume.floorMultiplePow2(worldX, 2);
		BigInteger startZ = VoxelDioramaVolume.floorMultiplePow2(worldZ, 2);
		BigInteger minBlockY = BigInteger.valueOf(Math.round(minY));
		BigInteger maxBlockY = BigInteger.valueOf(Math.round(maxY));
		BigInteger startY = VoxelDioramaVolume.floorMultiplePow2(minBlockY, 3);
		int latY = (int) Math.max(2L, Math.min(96L, maxBlockY.subtract(startY).longValue() / CubicTerrainSampler.CELL_SIZE_Y + 2L));
		double tx = Math.max(0.0, Math.min(1.0, worldX.subtract(startX).doubleValue() * 0.25));
		double tz = Math.max(0.0, Math.min(1.0, worldZ.subtract(startZ).doubleValue() * 0.25));
		double[] bBase = { biomeBase, biomeBase, biomeBase, biomeBase };
		double[] bVar = { biomeVar, biomeVar, biomeVar, biomeVar };
		double[] col = modernSampler.samplePreviewLatticeRegion(startX, startY, startZ, 2, latY, 2, bBase, bVar, null, null);
		int c00 = 0, c01 = latY, c10 = 2 * latY, c11 = 3 * latY;
		double startYDouble = startY.doubleValue();
		int topCell = latY - 2;
		double dHi = VoxelDioramaVolume.trilerp(
			tz,
			VoxelDioramaVolume.trilerp(tx, col[c00 + topCell + 1], col[c10 + topCell + 1]),
			VoxelDioramaVolume.trilerp(tx, col[c01 + topCell + 1], col[c11 + topCell + 1])
		);
		if (Double.isNaN(dHi)) {
			return Double.NaN;
		}
		if (dHi > 0.0) {
			return maxY;
		}
		for (int cy = topCell; cy >= 0; cy--) {
			double dLo = VoxelDioramaVolume.trilerp(
				tz,
				VoxelDioramaVolume.trilerp(tx, col[c00 + cy], col[c10 + cy]),
				VoxelDioramaVolume.trilerp(tx, col[c01 + cy], col[c11 + cy])
			);
			if (Double.isNaN(dLo)) {
				return Double.NaN;
			}
			if (dLo > 0.0) {
				double frac = (!Double.isFinite(dLo) || !Double.isFinite(dHi) || dLo == dHi)
					? 0.5
					: Math.max(0.0, Math.min(1.0, dLo / (dLo - dHi)));
				return Math.max(minY, Math.min(maxY, startYDouble + (cy + frac) * CubicTerrainSampler.CELL_SIZE_Y));
			}
			dHi = dLo;
		}
		return minY;
	}

	// ---- Exact Hover Probe Across All 4 ViewModes ----

	/**
	 * Probes exact world coordinates, biome, density, and material at plot pixel {@code (px, py)}.
	 * In 3D Perspective and 2.5D Isometric modes, casts a single exact DDA ray in under 0.01ms.
	 */
	public ProbeResult probe(int px, int py, int plotWidth, int plotHeight) {
		int safeW = Math.max(1, plotWidth);
		int safeH = Math.max(1, plotHeight);
		int clampedX = Math.max(0, Math.min(safeW - 1, px));
		int clampedY = Math.max(0, Math.min(safeH - 1, py));
		RenderSnapshot snap = captureSnapshot();

		return switch (snap.viewMode()) {
			case PERSPECTIVE_3D -> probeVoxelRay(snap, true, clampedX, clampedY, safeW, safeH);
			case ISOMETRIC_3D -> probeVoxelRay(snap, false, clampedX, clampedY, safeW, safeH);
			case CROSS_SECTION -> probeCrossSection(snap, clampedX, clampedY, safeW, safeH);
			case TOP_DOWN -> probeTopDown(snap, clampedX, clampedY, safeW, safeH);
		};
	}

	private ProbeResult probeVoxelRay(RenderSnapshot snap, boolean perspective, int px, int py, int plotW, int plotH) {
		VoxelDioramaVolume vol = this.cachedVolume;
		if (vol == null || !snap.volumeKey().equals(this.cachedVolumeKey)) {
			vol = getOrBuildVolume(snap, null);
		}
		if (vol == null) {
			return new ProbeResult(snap.anchorX(), snap.anchorY(), snap.anchorZ(), "Plains", 0.0, MaterialKind.AIR);
		}

		CameraBasis cam = perspective
			? buildPerspectiveCamera(vol, snap, plotW, plotH)
			: buildIsometricCamera(vol, snap, plotW, plotH);

		double ndcX = ((px + 0.5) / plotW) * 2.0 - 1.0;
		double ndcY = 1.0 - ((py + 0.5) / plotH) * 2.0;
		double ox, oy, oz, dx, dy, dz;
		if (cam.orthographic()) {
			double offR = ndcX * cam.aspect() * cam.scaleFactor();
			double offU = ndcY * cam.scaleFactor();
			ox = cam.camX() + cam.rightX() * offR + cam.upX() * offU;
			oy = cam.camY() + cam.upY() * offU;
			oz = cam.camZ() + cam.rightZ() * offR + cam.upZ() * offU;
			dx = cam.fwdX();
			dy = cam.fwdY();
			dz = cam.fwdZ();
		} else {
			double offR = ndcX * cam.aspect() * cam.scaleFactor();
			double offU = ndcY * cam.scaleFactor();
			dx = cam.fwdX() + cam.rightX() * offR + cam.upX() * offU;
			dy = cam.fwdY() + cam.upY() * offU;
			dz = cam.fwdZ() + cam.rightZ() * offR + cam.upZ() * offU;
			double invLen = 1.0 / Math.sqrt(dx * dx + dy * dy + dz * dz);
			dx *= invLen;
			dy *= invLen;
			dz *= invLen;
			ox = cam.camX();
			oy = cam.camY();
			oz = cam.camZ();
		}

		int sx = vol.sizeX();
		int sy = vol.sizeY();
		int sz = vol.sizeZ();

		double tMin = -1.0e30;
		double tMax = 1.0e30;
		if (Math.abs(dx) < 1.0e-9) {
			if (ox < 0.0 || ox >= sx) {
				return missProbe(snap, vol);
			}
		} else {
			double inv = 1.0 / dx;
			double t0 = -ox * inv;
			double t1 = (sx - ox) * inv;
			if (t0 > t1) { double tmp = t0; t0 = t1; t1 = tmp; }
			tMin = Math.max(tMin, t0);
			tMax = Math.min(tMax, t1);
		}
		if (Math.abs(dy) < 1.0e-9) {
			if (oy < 0.0 || oy >= sy) {
				return missProbe(snap, vol);
			}
		} else {
			double inv = 1.0 / dy;
			double t0 = -oy * inv;
			double t1 = (sy - oy) * inv;
			if (t0 > t1) { double tmp = t0; t0 = t1; t1 = tmp; }
			tMin = Math.max(tMin, t0);
			tMax = Math.min(tMax, t1);
		}
		if (Math.abs(dz) < 1.0e-9) {
			if (oz < 0.0 || oz >= sz) {
				return missProbe(snap, vol);
			}
		} else {
			double inv = 1.0 / dz;
			double t0 = -oz * inv;
			double t1 = (sz - oz) * inv;
			if (t0 > t1) { double tmp = t0; t0 = t1; t1 = tmp; }
			tMin = Math.max(tMin, t0);
			tMax = Math.min(tMax, t1);
		}
		if (tMax < Math.max(0.0, tMin)) {
			return missProbe(snap, vol);
		}

		double startT = Math.max(0.0, tMin) + 1.0e-4;
		double hx = ox + startT * dx;
		double hy = oy + startT * dy;
		double hz = oz + startT * dz;

		int vx = Math.max(0, Math.min(sx - 1, (int) Math.floor(hx)));
		int vy = Math.max(0, Math.min(sy - 1, (int) Math.floor(hy)));
		int vz = Math.max(0, Math.min(sz - 1, (int) Math.floor(hz)));

		int stepX = dx >= 0.0 ? 1 : -1;
		int stepY = dy >= 0.0 ? 1 : -1;
		int stepZ = dz >= 0.0 ? 1 : -1;

		double tDeltaX = Math.abs(dx) < 1.0e-9 ? 1.0e30 : Math.abs(1.0 / dx);
		double tDeltaY = Math.abs(dy) < 1.0e-9 ? 1.0e30 : Math.abs(1.0 / dy);
		double tDeltaZ = Math.abs(dz) < 1.0e-9 ? 1.0e30 : Math.abs(1.0 / dz);

		double tMaxX = Math.abs(dx) < 1.0e-9 ? 1.0e30 : startT + ((dx >= 0.0 ? (vx + 1.0 - hx) : (hx - vx)) * tDeltaX);
		double tMaxY = Math.abs(dy) < 1.0e-9 ? 1.0e30 : startT + ((dy >= 0.0 ? (vy + 1.0 - hy) : (hy - vy)) * tDeltaY);
		double tMaxZ = Math.abs(dz) < 1.0e-9 ? 1.0e30 : startT + ((dz >= 0.0 ? (vz + 1.0 - hz) : (hz - vz)) * tDeltaZ);

		int maxSteps = sx + sy + sz + 8;
		for (int i = 0; i < maxSteps; i++) {
			byte mat = vol.materialAt(vx, vy, vz);
			if (mat != VoxelDioramaVolume.MAT_AIR && mat != VoxelDioramaVolume.MAT_CAVE_AIR) {
				BigInteger wx = vol.worldX(vx);
				BigInteger wy = vol.worldY(vy);
				BigInteger wz = vol.worldZ(vz);
				String biome = vol.biomeAt(vx, vz);
				double[] prof = CubicTerrainSampler.biomeHeightProfile(biome);
				double density;
				if (mat == VoxelDioramaVolume.MAT_NAN) {
					density = Double.NaN;
				} else if (snap.useModernRouter()) {
					density = snap.modernSampler().samplePoint(wx, wy, wz, prof[0], prof[1]);
				} else {
					density = snap.sampler().samplePreviewDensityAt(wx, wy, wz, prof[0], prof[1]);
				}
				return new ProbeResult(wx, wy, wz, formatBiomeName(biome), density, VoxelDioramaVolume.toMaterialKind(mat));
			}
			if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
				tMaxX += tDeltaX;
				vx += stepX;
				if (vx < 0 || vx >= sx) break;
			} else if (tMaxY <= tMaxZ) {
				tMaxY += tDeltaY;
				vy += stepY;
				if (vy < 0 || vy >= sy) break;
			} else {
				tMaxZ += tDeltaZ;
				vz += stepZ;
				if (vz < 0 || vz >= sz) break;
			}
		}
		return missProbe(snap, vol);
	}

	private static ProbeResult missProbe(RenderSnapshot snap, VoxelDioramaVolume vol) {
		BigInteger wx = snap.anchorX().add(BigInteger.valueOf(Math.round(snap.panX())));
		BigInteger wy = snap.anchorY().add(BigInteger.valueOf(Math.round(snap.panY())));
		BigInteger wz = snap.anchorZ().add(BigInteger.valueOf(Math.round(snap.panZ())));
		return new ProbeResult(wx, wy, wz, formatBiomeName(vol.biomeAt(vol.sizeX() / 2, vol.sizeZ() / 2)), 0.0, MaterialKind.AIR);
	}

	private ProbeResult probeCrossSection(RenderSnapshot snap, int px, int py, int plotW, int plotH) {
		double relX = (px - plotW * 0.5) * snap.blocksPerPixel();
		double relY = -(py - plotH * 0.5) * snap.blocksPerPixel();
		BigInteger wx = snap.anchorX().add(BigInteger.valueOf(Math.round(snap.panX() + relX)));
		BigInteger wy = snap.anchorY().add(BigInteger.valueOf(Math.round(snap.panY() + relY)));
		BigInteger wz = snap.anchorZ().add(BigInteger.valueOf(Math.round(snap.panZ())));

		double xRef = snap.anchorX().bitLength() <= 40 ? (snap.anchorX().doubleValue() + snap.panX() + relX) : (snap.panX() + relX);
		String biome = resolveCrossSectionBiome(snap, wx, xRef);

		BigInteger startLatX = VoxelDioramaVolume.floorMultiplePow2(wx, 2);
		BigInteger startLatY = VoxelDioramaVolume.floorMultiplePow2(wy, 3);
		BigInteger startLatZ = VoxelDioramaVolume.floorMultiplePow2(wz, 2);
		double tx = Math.max(0.0, Math.min(1.0, wx.subtract(startLatX).doubleValue() * 0.25));
		double ty = Math.max(0.0, Math.min(1.0, wy.subtract(startLatY).doubleValue() * 0.125));
		double tz = Math.max(0.0, Math.min(1.0, wz.subtract(startLatZ).doubleValue() * 0.25));

		double[] bBase = new double[4];
		double[] bVar = new double[4];
		smoothCrossSectionBiomeGrid(snap, startLatX, 2, bBase, bVar);
		boolean[] caves = new boolean[8];
		double[] targets = new double[4];
		boolean modern = snap.useModernRouter();
		double[] cell = modern
			? snap.modernSampler().samplePreviewLatticeRegion(startLatX, startLatY, startLatZ, 2, 2, 2, bBase, bVar, caves, targets)
			: snap.sampler().samplePreviewLatticeRegion(startLatX, startLatY, startLatZ, 2, 2, 2, bBase, bVar, caves, targets);

		double d00 = VoxelDioramaVolume.trilerp(ty, cell[0], cell[1]);
		double d01 = VoxelDioramaVolume.trilerp(ty, cell[2], cell[3]);
		double d10 = VoxelDioramaVolume.trilerp(ty, cell[4], cell[5]);
		double d11 = VoxelDioramaVolume.trilerp(ty, cell[6], cell[7]);
		double d = VoxelDioramaVolume.trilerp(tz, VoxelDioramaVolume.trilerp(tx, d00, d10), VoxelDioramaVolume.trilerp(tx, d01, d11));

		double wyVal = wy.doubleValue();
		MaterialKind kind;
		if (Double.isNaN(d)) {
			if (modern) {
				kind = wyVal <= ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL ? MaterialKind.LAVA : MaterialKind.AIR;
			} else {
				kind = MaterialKind.NAN;
			}
		} else if (d > 0.0) {
			kind = MaterialKind.SOLID;
		} else if (modern && wyVal <= ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL) {
			kind = MaterialKind.LAVA;
		} else if (caves[0] || caves[1] || caves[4]) {
			kind = MaterialKind.CAVE;
		} else {
			if (wyVal <= snap.settings().waterLevel) {
				if (wyVal < targets[0] - 8.0) {
					kind = MaterialKind.CAVE;
				} else {
					kind = isLavaFluid(snap.settings()) ? MaterialKind.LAVA : MaterialKind.WATER;
				}
			} else {
				kind = MaterialKind.AIR;
			}
		}
		return new ProbeResult(wx, wy, wz, formatBiomeName(biome), d, kind);
	}

	private ProbeResult probeTopDown(RenderSnapshot snap, int px, int py, int plotW, int plotH) {
		double relX = (px - plotW * 0.5) * snap.blocksPerPixel();
		double relZ = (py - plotH * 0.5) * snap.blocksPerPixel();
		BigInteger wx = snap.anchorX().add(BigInteger.valueOf(Math.round(snap.panX() + relX)));
		BigInteger wz = snap.anchorZ().add(BigInteger.valueOf(Math.round(snap.panZ() + relZ)));
		double climateX = VoxelDioramaVolume.climateCoordDouble(wx);
		double climateZ = VoxelDioramaVolume.climateCoordDouble(wz);

		String locked = lockedBiomePath(snap.settings());
		long climateSeed = snap.bigSeed().toVanillaLong();
		String biome = locked != null
			? locked
			: VoxelDioramaVolume.resolveOrganicBiome(climateX, climateZ, climateSeed, snap.biomeSize(), snap.biomeOffset());

		double centerY = snap.anchorY().doubleValue() + snap.panY();
		double spanY = Math.max(192.0, snap.settings().actualHeight * 0.85);
		double minY = centerY - spanY * 0.55;
		double maxY = centerY + spanY * 0.75;

		BigInteger startLatX = VoxelDioramaVolume.floorMultiplePow2(wx, 2);
		BigInteger startLatZ = VoxelDioramaVolume.floorMultiplePow2(wz, 2);
		BigInteger minBlockY = snap.anchorY().add(BigInteger.valueOf((long) Math.floor(snap.panY() - spanY * 0.55)));
		BigInteger maxBlockY = snap.anchorY().add(BigInteger.valueOf((long) Math.ceil(snap.panY() + spanY * 0.75)));
		BigInteger startLatY = VoxelDioramaVolume.floorMultiplePow2(minBlockY, 3);
		int latSizeY = (int) Math.max(2L, Math.min(96L, maxBlockY.subtract(startLatY).longValue() / CubicTerrainSampler.CELL_SIZE_Y + 2L));

		double tx = Math.max(0.0, Math.min(1.0, wx.subtract(startLatX).doubleValue() * 0.25));
		double tz = Math.max(0.0, Math.min(1.0, wz.subtract(startLatZ).doubleValue() * 0.25));
		double[] bBase = new double[4];
		double[] bVar = new double[4];
		VoxelDioramaVolume.smoothBiomeGrid5x5(startLatX, startLatZ, 2, 2, locked, climateSeed, snap.biomeSize(), snap.biomeOffset(), bBase, bVar);
		boolean modern = snap.useModernRouter();
		double[] col = modern
			? snap.modernSampler().samplePreviewLatticeRegion(startLatX, startLatY, startLatZ, 2, latSizeY, 2, bBase, bVar, null, null)
			: snap.sampler().samplePreviewLatticeRegion(startLatX, startLatY, startLatZ, 2, latSizeY, 2, bBase, bVar, null, null);

		int c00 = 0;
		int c01 = latSizeY;
		int c10 = 2 * latSizeY;
		int c11 = 3 * latSizeY;
		double startLatYDouble = startLatY.doubleValue();
		int topCell = latSizeY - 2;

		double dHi = VoxelDioramaVolume.trilerp(
			tz,
			VoxelDioramaVolume.trilerp(tx, col[c00 + topCell + 1], col[c10 + topCell + 1]),
			VoxelDioramaVolume.trilerp(tx, col[c01 + topCell + 1], col[c11 + topCell + 1])
		);
		if (Double.isNaN(dHi)) {
			if (modern) {
				return new ProbeResult(wx, BigInteger.valueOf((long) ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL), wz, formatBiomeName(biome), Double.NaN, MaterialKind.LAVA);
			}
			return new ProbeResult(wx, snap.anchorY(), wz, formatBiomeName(biome), Double.NaN, MaterialKind.NAN);
		}
		if (dHi > 0.0) {
			return new ProbeResult(wx, maxBlockY, wz, formatBiomeName(biome), dHi, MaterialKind.SOLID);
		}
		for (int cy = topCell; cy >= 0; cy--) {
			double dLo = VoxelDioramaVolume.trilerp(
				tz,
				VoxelDioramaVolume.trilerp(tx, col[c00 + cy], col[c10 + cy]),
				VoxelDioramaVolume.trilerp(tx, col[c01 + cy], col[c11 + cy])
			);
			if (Double.isNaN(dLo)) {
				if (modern) {
					return new ProbeResult(wx, BigInteger.valueOf((long) ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL), wz, formatBiomeName(biome), Double.NaN, MaterialKind.LAVA);
				}
				return new ProbeResult(wx, snap.anchorY(), wz, formatBiomeName(biome), Double.NaN, MaterialKind.NAN);
			}
			if (dLo > 0.0) {
				double frac = (!Double.isFinite(dLo) || !Double.isFinite(dHi) || dLo == dHi)
					? 0.5
					: Math.max(0.0, Math.min(1.0, dLo / (dLo - dHi)));
				double sy = Math.max(minY, Math.min(maxY, startLatYDouble + (cy + frac) * CubicTerrainSampler.CELL_SIZE_Y));
				BigInteger wy = Math.abs(sy) < 9.0e18 ? BigInteger.valueOf(Math.round(sy)) : BigDecimal.valueOf(sy).toBigInteger();
				MaterialKind kind = sy <= snap.settings().waterLevel
					? (isLavaFluid(snap.settings()) ? MaterialKind.LAVA : MaterialKind.WATER)
					: MaterialKind.SOLID;
				return new ProbeResult(wx, wy, wz, formatBiomeName(biome), dLo, kind);
			}
			dHi = dLo;
		}
		return new ProbeResult(wx, minBlockY, wz, formatBiomeName(biome), dHi, MaterialKind.AIR);
	}

	// ---- Coordinate Conversion & Formatting Helpers ----

	public double worldYToScreenY(double worldY, int plotHeight) {
		synchronized (this.stateLock) {
			double centerY = this.anchorY.doubleValue() + this.panY;
			return plotHeight * 0.5 - (worldY - centerY) / this.blocksPerPixel;
		}
	}

	public BigInteger screenXToWorldX(int px, int plotWidth) {
		synchronized (this.stateLock) {
			double relX = (px - plotWidth * 0.5) * this.blocksPerPixel;
			return this.anchorX.add(BigInteger.valueOf(Math.round(this.panX + relX)));
		}
	}

	public BigInteger screenYToWorldY(int py, int plotHeight) {
		synchronized (this.stateLock) {
			double relY = -(py - plotHeight * 0.5) * this.blocksPerPixel;
			return this.anchorY.add(BigInteger.valueOf(Math.round(this.panY + relY)));
		}
	}

	public BigInteger screenYToWorldZ(int py, int plotHeight) {
		synchronized (this.stateLock) {
			double relZ = (py - plotHeight * 0.5) * this.blocksPerPixel;
			return this.anchorZ.add(BigInteger.valueOf(Math.round(this.panZ + relZ)));
		}
	}

	private static final int MAX_COORD_EXPONENT = 4096;
	private static final int MAX_COORD_BITS = 16384;
	private static final int MAX_COORD_DEPTH = 64;

	/**
	 * Parses an arbitrary-precision signed coordinate expression into an exact {@link BigInteger}.
	 *
	 * <p>Supports signed decimal integers with optional {@code _} or {@code ,} separators,
	 * scientific notation (e.g. {@code 6.75e48}, {@code -5.39e16}), and arithmetic / power
	 * expressions ({@code +}, {@code -}, {@code *}, {@code /}, {@code ^}, {@code **}, parentheses,
	 * e.g. {@code 2^30}, {@code -2^24}, {@code 10^48}, {@code 2^31 - 1}).
	 *
	 * @throws IllegalArgumentException if {@code raw} is blank, malformed, divides by zero, or
	 *     exceeds safe exponent/magnitude limits
	 */
	public static BigInteger parseCoordinateExpression(String raw) {
		if (raw == null || raw.isBlank()) {
			throw new IllegalArgumentException("Coordinate expression must not be empty");
		}
		CoordExprParser parser = new CoordExprParser(raw.trim());
		BigInteger result = parser.parseExpression(0);
		parser.skipSpaces();
		if (!parser.isAtEnd()) {
			throw new IllegalArgumentException("Unexpected token at position " + parser.pos);
		}
		if (result.bitLength() > MAX_COORD_BITS) {
			throw new IllegalArgumentException("Coordinate magnitude exceeds limit");
		}
		return result;
	}

	private static final class CoordExprParser {
		private final String text;
		private int pos;

		private CoordExprParser(String text) {
			this.text = text;
		}

		private boolean isAtEnd() {
			return this.pos >= this.text.length();
		}

		private void skipSpaces() {
			while (this.pos < this.text.length() && Character.isWhitespace(this.text.charAt(this.pos))) {
				this.pos++;
			}
		}

		private BigInteger parseExpression(int depth) {
			if (depth > MAX_COORD_DEPTH) {
				throw new IllegalArgumentException("Expression nesting too deep");
			}
			BigInteger val = parseTerm(depth + 1);
			while (true) {
				skipSpaces();
				if (isAtEnd()) {
					break;
				}
				char c = this.text.charAt(this.pos);
				if (c == '+') {
					this.pos++;
					val = checkBits(val.add(parseTerm(depth + 1)));
				} else if (c == '-') {
					this.pos++;
					val = checkBits(val.subtract(parseTerm(depth + 1)));
				} else {
					break;
				}
			}
			return val;
		}

		private BigInteger parseTerm(int depth) {
			BigInteger val = parseUnary(depth + 1);
			while (true) {
				skipSpaces();
				if (isAtEnd()) {
					break;
				}
				char c = this.text.charAt(this.pos);
				if (c == '*' && !(this.pos + 1 < this.text.length() && this.text.charAt(this.pos + 1) == '*')) {
					this.pos++;
					val = checkBits(val.multiply(parseUnary(depth + 1)));
				} else if (c == '/') {
					this.pos++;
					BigInteger divisor = parseUnary(depth + 1);
					if (divisor.signum() == 0) {
						throw new IllegalArgumentException("Division by zero");
					}
					val = val.divide(divisor);
				} else {
					break;
				}
			}
			return val;
		}

		private BigInteger parseUnary(int depth) {
			if (depth > MAX_COORD_DEPTH) {
				throw new IllegalArgumentException("Expression nesting too deep");
			}
			skipSpaces();
			if (isAtEnd()) {
				throw new IllegalArgumentException("Unexpected end of expression");
			}
			char c = this.text.charAt(this.pos);
			if (c == '+') {
				this.pos++;
				return parseUnary(depth + 1);
			}
			if (c == '-') {
				this.pos++;
				return parseUnary(depth + 1).negate();
			}
			return parsePower(depth + 1);
		}

		private BigInteger parsePower(int depth) {
			BigInteger base = parsePrimary(depth + 1);
			skipSpaces();
			if (isAtEnd()) {
				return base;
			}
			boolean isPow = false;
			if (this.text.charAt(this.pos) == '^') {
				this.pos++;
				isPow = true;
			} else if (this.text.charAt(this.pos) == '*'
				&& this.pos + 1 < this.text.length()
				&& this.text.charAt(this.pos + 1) == '*') {
				this.pos += 2;
				isPow = true;
			}
			if (!isPow) {
				return base;
			}
			BigInteger expBig = parseUnary(depth + 1);
			if (expBig.signum() < 0) {
				throw new IllegalArgumentException("Negative exponent not supported for integer coordinates");
			}
			if (expBig.compareTo(BigInteger.valueOf(MAX_COORD_EXPONENT)) > 0) {
				throw new IllegalArgumentException("Exponent exceeds maximum (" + MAX_COORD_EXPONENT + ")");
			}
			int exp = expBig.intValueExact();
			if (base.abs().compareTo(BigInteger.ONE) > 0 && (long) base.bitLength() * exp > MAX_COORD_BITS) {
				throw new IllegalArgumentException("Power result exceeds maximum magnitude");
			}
			return checkBits(base.pow(exp));
		}

		private BigInteger parsePrimary(int depth) {
			if (depth > MAX_COORD_DEPTH) {
				throw new IllegalArgumentException("Expression nesting too deep");
			}
			skipSpaces();
			if (isAtEnd()) {
				throw new IllegalArgumentException("Expected number or '('");
			}
			if (this.text.charAt(this.pos) == '(') {
				this.pos++;
				BigInteger inner = parseExpression(depth + 1);
				skipSpaces();
				if (isAtEnd() || this.text.charAt(this.pos) != ')') {
					throw new IllegalArgumentException("Missing closing ')'");
				}
				this.pos++;
				return inner;
			}
			return parseNumber();
		}

		private BigInteger parseNumber() {
			int start = this.pos;
			StringBuilder sb = new StringBuilder();
			boolean sawDigit = false;
			boolean sawDot = false;
			boolean sawExp = false;

			while (this.pos < this.text.length()) {
				char c = this.text.charAt(this.pos);
				if (c >= '0' && c <= '9') {
					sb.append(c);
					sawDigit = true;
					this.pos++;
				} else if (c == '_' || c == ',') {
					if (!sawDigit || sawExp) {
						throw new IllegalArgumentException("Invalid digit separator at " + this.pos);
					}
					this.pos++;
				} else if (c == '.' && !sawDot && !sawExp) {
					sb.append('.');
					sawDot = true;
					this.pos++;
				} else if ((c == 'e' || c == 'E') && sawDigit && !sawExp) {
					sawExp = true;
					sb.append('E');
					this.pos++;
					if (this.pos < this.text.length() && (this.text.charAt(this.pos) == '+' || this.text.charAt(this.pos) == '-')) {
						sb.append(this.text.charAt(this.pos));
						this.pos++;
					}
					int expDigitsStart = this.pos;
					while (this.pos < this.text.length() && this.text.charAt(this.pos) >= '0' && this.text.charAt(this.pos) <= '9') {
						sb.append(this.text.charAt(this.pos));
						this.pos++;
					}
					if (this.pos == expDigitsStart) {
						throw new IllegalArgumentException("Missing scientific exponent at " + start);
					}
					break;
				} else {
					break;
				}
			}

			if (!sawDigit) {
				throw new IllegalArgumentException("Expected numeric literal at " + start);
			}
			String clean = sb.toString();
			if (!sawDot && !sawExp) {
				return checkBits(new BigInteger(clean));
			}
			try {
				BigDecimal dec = new BigDecimal(clean);
				int approxExp = dec.precision() - dec.scale();
				if (Math.abs(approxExp) > MAX_COORD_EXPONENT) {
					throw new IllegalArgumentException("Scientific exponent exceeds limit (" + MAX_COORD_EXPONENT + ")");
				}
				return checkBits(dec.toBigInteger());
			} catch (NumberFormatException ex) {
				throw new IllegalArgumentException("Invalid numeric literal: " + clean, ex);
			}
		}

		private static BigInteger checkBits(BigInteger v) {
			if (v.bitLength() > MAX_COORD_BITS) {
				throw new IllegalArgumentException("Coordinate magnitude exceeds limit");
			}
			return v;
		}
	}

	/**
	 * Formats arbitrary-precision BigInteger coordinates compactly for axis labels and probe HUDs.
	 */
	public static String formatCompactCoord(BigInteger value) {
		if (value == null) {
			return "0";
		}
		BigInteger abs = value.abs();
		String sign = value.signum() < 0 ? "-" : "";
		if (abs.compareTo(BigInteger.valueOf(100_000L)) < 0) {
			return value.toString();
		}
		if (abs.compareTo(BigInteger.valueOf(1_000_000_000L)) < 0) {
			return String.format(Locale.ROOT, "%s%.2fM", sign, abs.doubleValue() / 1_000_000.0);
		}
		if (abs.compareTo(BigInteger.valueOf(1_000_000_000_000L)) < 0) {
			return String.format(Locale.ROOT, "%s%.2fB", sign, abs.doubleValue() / 1_000_000_000.0);
		}
		BigDecimal dec = new BigDecimal(abs, 0, new MathContext(3));
		int exp = dec.precision() - dec.scale() - 1;
		BigDecimal mantissa = dec.movePointLeft(exp);
		return String.format(Locale.ROOT, "%s%.2fe%d", sign, mantissa.doubleValue(), exp);
	}

	public static String formatBiomeName(String biomePath) {
		if (biomePath == null || biomePath.isBlank()) {
			return "Plains";
		}
		int colon = biomePath.indexOf(':');
		String clean = colon >= 0 ? biomePath.substring(colon + 1) : biomePath;
		String[] parts = clean.split("_");
		StringBuilder sb = new StringBuilder();
		for (String part : parts) {
			if (part.isEmpty()) {
				continue;
			}
			if (!sb.isEmpty()) {
				sb.append(' ');
			}
			sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
		}
		return sb.toString();
	}

	// ---- Parallel Dispatch, Health, Biomes & 2D Palettes ----

	private static boolean runParallel(List<Callable<Void>> jobs, AtomicBoolean cancelled) {
		if (cancelled != null && cancelled.get()) {
			return false;
		}
		if (jobs.size() <= 1) {
			try {
				for (Callable<Void> job : jobs) {
					job.call();
				}
				return cancelled == null || !cancelled.get();
			} catch (Exception ex) {
				throw new RuntimeException("Preview render failed", ex);
			}
		}
		List<Future<Void>> futures = new ArrayList<>(jobs.size());
		for (Callable<Void> job : jobs) {
			futures.add(RENDER_POOL.submit(job));
		}
		for (Future<Void> f : futures) {
			try {
				f.get();
			} catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				return false;
			} catch (ExecutionException ex) {
				throw new RuntimeException("Preview worker failed", ex.getCause());
			}
		}
		return cancelled == null || !cancelled.get();
	}

	private static double wrapDegrees(double deg) {
		double r = deg % 360.0;
		return r < 0.0 ? r + 360.0 : r;
	}

	private static TerrainHealth computeHealth(
		long solidCount,
		long openSkyCount,
		long caveCount,
		long fluidCount,
		long nanCount,
		boolean viewingFringeLands
	) {
		long airCount = openSkyCount + caveCount;
		long total = Math.max(1L, solidCount + airCount + fluidCount + nanCount);
		return computeHealthFractions(
			(double) solidCount / total,
			(double) airCount / total,
			(double) openSkyCount / total,
			(double) fluidCount / total,
			(double) nanCount / total,
			viewingFringeLands
		);
	}

	private static TerrainHealth computeHealthFractions(
		double solidRatio,
		double airRatio,
		double openSkyRatio,
		double fluidRatio,
		double nanRatio,
		boolean viewingFringeLands
	) {
		TerrainHealth.Status status = TerrainHealth.Status.OK;
		if (nanRatio > 0.25) {
			if (!viewingFringeLands) {
				status = TerrainHealth.Status.EXTREME_NAN;
			}
		} else if (solidRatio < 0.005) {
			status = TerrainHealth.Status.EMPTY_VOID;
		} else if (solidRatio > 0.995 || (openSkyRatio + fluidRatio) < 0.005) {
			status = TerrainHealth.Status.SOLID_WALL;
		}
		return new TerrainHealth(status, solidRatio, airRatio, fluidRatio, nanRatio);
	}

	private static String lockedBiomePath(CustomCubicSettings settings) {
		if (settings.biome == null || settings.biome.isBlank()) {
			return null;
		}
		String b = settings.biome.trim();
		int colon = b.indexOf(':');
		return colon >= 0 ? b.substring(colon + 1) : b;
	}

	private static String resolveCrossSectionBiome(RenderSnapshot snap, BigInteger bigX, double xDouble) {
		String locked = lockedBiomePath(snap.settings());
		if (locked != null) {
			return locked;
		}
		int idx = crossSectionBandIndex(snap, bigX, xDouble);
		return PREVIEW_BIOMES[Math.floorMod(idx, PREVIEW_BIOMES.length)];
	}

	private static int crossSectionBandIndex(RenderSnapshot snap, BigInteger bigX, double xDouble) {
		if (bigX != null && bigX.bitLength() > 40) {
			BigInteger sizeInt = BigInteger.valueOf(Math.max(8L, Math.round(snap.biomeSize())));
			BigInteger shifted = bigX.subtract(BigInteger.valueOf(Math.round(snap.biomeOffset())));
			BigInteger[] qr = shifted.divideAndRemainder(sizeInt);
			BigInteger band = qr[0];
			if (shifted.signum() < 0 && qr[1].signum() != 0) {
				band = band.subtract(BigInteger.ONE);
			}
			return band.mod(BigInteger.valueOf(PREVIEW_BIOMES.length)).intValue();
		}
		return (int) Math.floor((xDouble - snap.biomeOffset()) / snap.biomeSize());
	}

	private static void smoothCrossSectionBiomeGrid(
		RenderSnapshot snap,
		BigInteger startLatX,
		int latSizeX,
		double[] outBase,
		double[] outVar
	) {
		String locked = lockedBiomePath(snap.settings());
		if (locked != null) {
			double[] p = CubicTerrainSampler.biomeHeightProfile(locked);
			Arrays.fill(outBase, 0, latSizeX * 2, p[0]);
			Arrays.fill(outVar, 0, latSizeX * 2, p[1]);
			return;
		}
		int padX = latSizeX + 4;
		double[] rawBase = new double[padX];
		double[] rawVar = new double[padX];
		boolean smallX = startLatX.bitLength() <= 40;
		double startXDouble = smallX ? startLatX.doubleValue() : 0.0;

		for (int i = 0; i < padX; i++) {
			long blockDelta = (long) (i - 2) * CubicTerrainSampler.CELL_SIZE_XZ;
			BigInteger bigX = smallX ? null : startLatX.add(BigInteger.valueOf(blockDelta));
			double xDouble = smallX ? (startXDouble + blockDelta) : blockDelta;
			String b = resolveCrossSectionBiome(snap, bigX, xDouble);
			double[] p = CubicTerrainSampler.biomeHeightProfile(b);
			rawBase[i] = p[0];
			rawVar[i] = p[1];
		}

		// 1D parabolic kernel matching Beta 1.8-1.12.2 weighting across neighboring 4-block columns.
		double[] weights = {
			10.0 / Math.sqrt(4.2),
			10.0 / Math.sqrt(1.2),
			10.0 / Math.sqrt(0.2),
			10.0 / Math.sqrt(1.2),
			10.0 / Math.sqrt(4.2)
		};
		for (int lx = 0; lx < latSizeX; lx++) {
			double centerBase = rawBase[lx + 2];
			double sumB = 0.0;
			double sumV = 0.0;
			double sumW = 0.0;
			for (int dx = -2; dx <= 2; dx++) {
				double nb = rawBase[lx + 2 + dx];
				double nv = rawVar[lx + 2 + dx];
				double w = weights[dx + 2] / Math.max(0.05, nb + 2.0);
				if (nb > centerBase) {
					w *= 0.5;
				}
				sumB += nb * w;
				sumV += nv * w;
				sumW += w;
			}
			double sb = sumB / sumW;
			double sv = sumV / sumW;
			outBase[lx * 2] = sb;
			outBase[lx * 2 + 1] = sb;
			outVar[lx * 2] = sv;
			outVar[lx * 2 + 1] = sv;
		}
	}

	private static void blendedCrossSectionProfile(
		RenderSnapshot snap,
		BigInteger bigX,
		double xDouble,
		String centerBiome,
		double[] out
	) {
		if (lockedBiomePath(snap.settings()) != null || (bigX != null && bigX.bitLength() > 40)) {
			double[] p = CubicTerrainSampler.biomeHeightProfile(centerBiome);
			out[0] = p[0];
			out[1] = p[1];
			return;
		}
		double radius = Math.min(8.0, snap.biomeSize() * 0.16);
		double[] pL = CubicTerrainSampler.biomeHeightProfile(resolveCrossSectionBiome(snap, null, xDouble - radius));
		double[] pC = CubicTerrainSampler.biomeHeightProfile(centerBiome);
		double[] pR = CubicTerrainSampler.biomeHeightProfile(resolveCrossSectionBiome(snap, null, xDouble + radius));
		out[0] = pL[0] * 0.25 + pC[0] * 0.5 + pR[0] * 0.25;
		out[1] = pL[1] * 0.25 + pC[1] * 0.5 + pR[1] * 0.25;
	}

	private static boolean isLavaFluid(CustomCubicSettings settings) {
		if (settings.lavaOceans) {
			return true;
		}
		return settings.noiseRouter != null
			&& settings.noiseRouter.defaultFluid() != null
			&& settings.noiseRouter.defaultFluid().is(Blocks.LAVA);
	}

	private static int crossSectionSolidColor(
		String biome,
		double worldX,
		double worldY,
		double depthBelowSurface,
		double totalSolidAbove,
		double waterLevel,
		boolean inSurfaceCrust,
		boolean exposedTop
	) {
		if (!inSurfaceCrust) {
			return undergroundRockColor(worldX, worldY, Math.max(12.0, totalSolidAbove));
		}
		boolean submerged = worldY < waterLevel - 0.5;
		if (depthBelowSurface < 1.8) {
			int top = biomeTopCrustColor(biome, worldY, waterLevel, submerged);
			return exposedTop ? shadeColor(top, 1.12) : top;
		}
		if (isBadlands(biome) && depthBelowSurface < 18.0 && worldY > waterLevel - 16.0) {
			int bandIdx = Math.floorMod((int) Math.floor(worldY), BADLANDS_TERRACOTTA.length);
			return BADLANDS_TERRACOTTA[bandIdx];
		}
		if (depthBelowSurface < 5.5) {
			return biomeSubsoilColor(biome, worldY, submerged);
		}
		return undergroundRockColor(worldX, worldY, Math.max(depthBelowSurface, totalSolidAbove));
	}

	private static int topDownSurfaceColor(String biome, double worldY, double aboveWater, double slope) {
		if (isBadlands(biome)) {
			return BADLANDS_TERRACOTTA[Math.floorMod((int) Math.floor(worldY * 0.5), BADLANDS_TERRACOTTA.length)];
		}
		if (slope > 1.35 && aboveWater > 18.0) {
			return worldY > 135.0 ? 0xFFC8D2DC : 0xFF7B838E;
		}
		if (aboveWater > 68.0 || biome.equals("jagged_peaks") || biome.equals("frozen_peaks") || biome.equals("snowy_slopes")) {
			if (aboveWater > 42.0 || biome.equals("snowy_slopes") || biome.equals("frozen_peaks")) {
				return 0xFFEAF3FA;
			}
			return 0xFF838C96;
		}
		return biomeTopCrustColor(biome, worldY, worldY - aboveWater, false);
	}

	private static int biomeTopCrustColor(String biome, double worldY, double waterLevel, boolean submerged) {
		if (submerged) {
			if (biome.contains("desert") || biome.contains("beach") || biome.contains("warm_ocean")) {
				return 0xFFC7B882;
			}
			return 0xFF7D8074;
		}
		return switch (biome) {
			case "desert", "beach" -> 0xFFE2D399;
			case "badlands", "wooded_badlands", "eroded_badlands" -> 0xFFC26A36;
			case "jagged_peaks", "frozen_peaks", "stony_peaks" -> worldY > waterLevel + 34.0 ? 0xFFEEF5FC : 0xFF848D98;
			case "snowy_slopes", "snowy_plains", "snowy_beach", "ice_spikes", "grove" -> 0xFFEBF4FB;
			case "forest", "dark_forest", "birch_forest", "old_growth_birch_forest" -> 0xFF4C913D;
			case "taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga", "snowy_taiga" -> 0xFF567D46;
			case "swamp", "mangrove_swamp" -> 0xFF6B733C;
			case "cherry_grove" -> 0xFFE68BB8;
			case "mushroom_fields" -> 0xFF806D7E;
			case "savanna", "savanna_plateau", "windswept_savanna" -> 0xFF9EA649;
			case "jungle", "sparse_jungle", "bamboo_jungle" -> 0xFF3CA832;
			case "ocean", "deep_ocean", "cold_ocean", "deep_cold_ocean", "frozen_ocean", "lukewarm_ocean", "warm_ocean" -> 0xFF8C8978;
			default -> 0xFF5DA847;
		};
	}

	private static int biomeSubsoilColor(String biome, double worldY, boolean submerged) {
		if (submerged) {
			return 0xFF6F7478;
		}
		if (isBadlands(biome)) {
			return BADLANDS_TERRACOTTA[Math.floorMod((int) Math.floor(worldY), BADLANDS_TERRACOTTA.length)];
		}
		return switch (biome) {
			case "desert", "beach" -> 0xFFD2C082;
			case "jagged_peaks", "frozen_peaks", "stony_peaks" -> 0xFF79818C;
			case "snowy_slopes", "snowy_plains", "ice_spikes" -> 0xFFC7DCEC;
			case "taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga" -> 0xFF705035;
			case "mushroom_fields" -> 0xFF7A5D4B;
			default -> 0xFF825B3D;
		};
	}

	private static boolean isBadlands(String biome) {
		return biome.equals("badlands") || biome.equals("wooded_badlands") || biome.equals("eroded_badlands");
	}

	private static int undergroundRockColor(double worldX, double worldY, double depthBelowSurface) {
		double strataWave = Math.sin(worldY * 0.22 + Math.sin(worldX * 0.015) * 1.9) * 0.045
			+ Math.sin(worldY * 0.58 - Math.cos(worldX * 0.008) * 1.1) * 0.020;
		double strataFactor = 1.0 + strataWave;
		double depthShade = Math.max(0.84, 1.0 - Math.min(80.0, depthBelowSurface) * 0.0018);

		int stone = 0xFF7E8690;
		int deepslate = 0xFF474E5B;
		int base;
		if (worldY >= 4.0) {
			base = stone;
		} else if (worldY <= -4.0) {
			base = deepslate;
		} else {
			double t = (4.0 - worldY) / 8.0;
			base = blendRgb(stone, deepslate, t);
		}
		return shadeColor(base, strataFactor * depthShade);
	}

	private static int skyGradientColor(double worldY, double waterLevel, int py, int bufH) {
		double heightAboveSea = worldY - waterLevel;
		if (heightAboveSea >= 0.0) {
			double t = Math.max(0.0, Math.min(1.0, heightAboveSea / 160.0));
			if (t < 0.35) {
				return blendRgb(0xFF8CC0DE, 0xFF3E75B2, t / 0.35);
			}
			return blendRgb(0xFF3E75B2, 0xFF15294A, (t - 0.35) / 0.65);
		}
		double vFrac = bufH <= 1 ? 0.5 : (double) py / (bufH - 1);
		return blendRgb(0xFF1E3252, 0xFF0E1626, vFrac);
	}

	private static int fluidColor(double depthBelowSurface, boolean lava, int py, int px) {
		double d = Math.max(0.0, depthBelowSurface);
		if (lava) {
			if (d < 1.8) {
				return 0xFFFFB53B;
			}
			double t = Math.min(1.0, d / 40.0);
			int base = blendRgb(0xFFEE6018, 0xFFAE240C, t);
			double wave = ((px + py * 3) & 7) == 0 ? 1.08 : 1.0;
			return shadeColor(base, wave);
		}
		if (d < 1.5) {
			return 0xFF5BC8E4;
		}
		if (d < 18.0) {
			return blendRgb(0xFF2B9AC0, 0xFF1E6CA4, (d - 1.5) / 16.5);
		}
		double deepT = Math.min(1.0, (d - 18.0) / 52.0);
		return blendRgb(0xFF1E6CA4, 0xFF0E2B56, deepT);
	}

	private static int caveBackdropColor(double worldY, int px, int py) {
		double deep = Math.max(0.0, Math.min(1.0, (64.0 - worldY) / 128.0));
		int base = blendRgb(0xFF1B202C, 0xFF0F131C, deep);
		return (((px + py) & 3) == 0) ? shadeColor(base, 0.94) : base;
	}

	private static int fringeGlitchColor(int px, int py) {
		int stripe = (px + py) & 7;
		if (stripe < 2) {
			return 0xFF9333EA;
		}
		if (stripe < 4) {
			return 0xFF4C1D95;
		}
		return 0xFF1E1038;
	}

	private static int blendRgb(int c0, int c1, double t) {
		double ct = Math.max(0.0, Math.min(1.0, t));
		int r0 = (c0 >>> 16) & 0xFF;
		int g0 = (c0 >>> 8) & 0xFF;
		int b0 = c0 & 0xFF;
		int r1 = (c1 >>> 16) & 0xFF;
		int g1 = (c1 >>> 8) & 0xFF;
		int b1 = c1 & 0xFF;
		int r = (int) Math.round(r0 + (r1 - r0) * ct);
		int g = (int) Math.round(g0 + (g1 - g0) * ct);
		int b = (int) Math.round(b0 + (b1 - b0) * ct);
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}

	private static int shadeColor(int argb, double factor) {
		int r = Math.max(0, Math.min(255, (int) Math.round(((argb >>> 16) & 0xFF) * factor)));
		int g = Math.max(0, Math.min(255, (int) Math.round(((argb >>> 8) & 0xFF) * factor)));
		int b = Math.max(0, Math.min(255, (int) Math.round((argb & 0xFF) * factor)));
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}
}

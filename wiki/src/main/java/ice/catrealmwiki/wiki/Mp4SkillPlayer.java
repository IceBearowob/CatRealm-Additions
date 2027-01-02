package ice.catrealmwiki.wiki;

import com.mojang.blaze3d.platform.NativeImage;
import ice.catrealmcore.compat.McTextureHandle;
import ice.catrealmcore.util.CatRealmHttp;
import ice.catrealmwiki.CatRealmWikiClient;
import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Reusable single-texture MP4 skill preview player for {@link CatRealmWikiScreen}.
 * <p>
 * Decoding and YUV420P-to-ARGB conversion run exclusively on a single daemon worker thread;
 * GPU texture allocation, pixel upload ({@code writeToGpuTexture}), and release run exclusively
 * on the Minecraft render thread.
 */
public final class Mp4SkillPlayer implements AutoCloseable {
	public static final float NORMAL_SPEED = 1.0f;
	public static final float SLOW_SPEED = 0.35f;
	private static final int CLEAR_BG_ARGB = 0xFF1A1C22;
	private static final double MAX_FRAME_DELTA_SEC = 0.25;

	private final ExecutorService worker;
	private final Object bufferLock = new Object();
	private final AtomicInteger generation = new AtomicInteger(0);
	private final AtomicBoolean frameDirty = new AtomicBoolean(false);
	private final AtomicBoolean decodeQueued = new AtomicBoolean(false);

	// Worker-thread state (only touched by worker tasks)
	private @Nullable Mp4SkillDecoder workerDecoder;
	private int workerGeneration = -1;

	// Shared metadata / playback state
	private volatile @Nullable String activeSkillKey;
	private volatile @Nullable Path activePath;
	private volatile boolean loaded;
	private volatile boolean hasFrame;
	private volatile boolean failed;
	private volatile @Nullable String failedSkillKey;

	private volatile int videoWidth;
	private volatile int videoHeight;
	private volatile int totalFrames;
	private volatile double fps = 24.0;
	private volatile double durationSec;

	// Playback control state (Render Thread owned; desiredFrame read by worker)
	private boolean playing = true;
	private float playbackRate = NORMAL_SPEED;
	private double playheadSec;
	private long lastUpdateNanos;
	private final AtomicInteger desiredFrame = new AtomicInteger(0);

	// Double-buffered ARGB pixels shared between worker (back) and render thread (front)
	private int @Nullable [] backPixels;
	private int @Nullable [] frontPixels;
	private int bufferWidth;
	private int bufferHeight;
	private int bufferGeneration = -1;

	// Single reusable GPU texture + NativeImage + upload snapshot (Render Thread only)
	private int @Nullable [] uploadSnapshot;
	private @Nullable NativeImage reusableImage;
	private @Nullable McTextureHandle reusableTexture;
	private int gpuWidth;
	private int gpuHeight;
	private int uploadedGeneration = -1;

	private volatile boolean closed;

	public Mp4SkillPlayer() {
		this.worker = CatRealmHttp.newDaemonPool(1, "CatRealm-Wiki-MP4");
	}

	/**
	 * Ensures the player is bound to {@code skill} backed by cached {@code mp4Path}.
	 * Preserves the user's {@code playbackRate} across skill switches.
	 */
	public void bind(WikiData.MagicSkill skill, Path mp4Path) {
		if (closed) {
			return;
		}
		String key = skill.key();
		if (Objects.equals(activeSkillKey, key) && Objects.equals(activePath, mp4Path)) {
			return;
		}

		int nextGen = generation.incrementAndGet();
		this.activeSkillKey = key;
		this.activePath = mp4Path;
		this.loaded = false;
		this.hasFrame = false;
		this.failed = false;
		this.failedSkillKey = null;
		this.playing = true;
		this.playheadSec = 0.0;
		this.desiredFrame.set(0);
		this.lastUpdateNanos = 0L;
		this.uploadedGeneration = -1;
		this.frameDirty.set(false);
		this.decodeQueued.set(false);

		double fallbackFps = skill.previewMeta() != null ? skill.previewMeta().fps() : 24.0;
		if (skill.previewMeta() != null && skill.previewMeta().width() > 0 && skill.previewMeta().height() > 0) {
			clearReusableTextureIfMatching(skill.previewMeta().width(), skill.previewMeta().height());
		}

		worker.submit(() -> openAndDecodeFirstOnWorker(nextGen, key, mp4Path, fallbackFps));
	}

	/**
	 * Detaches the currently playing skill and schedules decoder close on the worker thread
	 * without shutting down the worker thread or destroying the reusable GPU texture.
	 */
	public void unbind() {
		if (closed) {
			return;
		}
		generation.incrementAndGet();
		this.activeSkillKey = null;
		this.activePath = null;
		this.loaded = false;
		this.hasFrame = false;
		this.failed = false;
		this.failedSkillKey = null;
		this.playing = false;
		this.playheadSec = 0.0;
		this.lastUpdateNanos = 0L;
		this.uploadedGeneration = -1;
		this.desiredFrame.set(0);
		this.frameDirty.set(false);
		this.decodeQueued.set(false);
		try {
			worker.submit(this::closeWorkerDecoder);
		} catch (Exception ignored) {
		}
	}

	/**
	 * Advances playback clock, schedules background decoding if needed, and uploads
	 * the latest decoded frame into the single reusable GPU texture.
	 * Must be called on the Minecraft render thread.
	 */
	public void renderUpdate() {
		if (closed || !loaded || failed) {
			return;
		}

		int currentGen = generation.get();
		boolean firstUploadForGen = false;
		if (frameDirty.compareAndSet(true, false)) {
			int prevUploaded = this.uploadedGeneration;
			uploadFrontBufferOnRenderThread(currentGen);
			firstUploadForGen = (prevUploaded != currentGen && this.uploadedGeneration == currentGen);
		}
		if (this.uploadedGeneration != currentGen) {
			return;
		}

		long now = System.nanoTime();
		if (firstUploadForGen || lastUpdateNanos == 0L) {
			lastUpdateNanos = now;
			return;
		}
		double deltaSec = Math.clamp((now - lastUpdateNanos) / 1_000_000_000.0, 0.0, MAX_FRAME_DELTA_SEC);
		lastUpdateNanos = now;

		int frames = this.totalFrames;
		double currentFps = this.fps;
		double totalDur = this.durationSec;

		if (playing && frames > 1 && totalDur > 0.0) {
			playheadSec += deltaSec * playbackRate;
			if (playheadSec >= totalDur) {
				playheadSec %= totalDur;
			}
			int target = computeFrameIndex(playheadSec, currentFps, frames);
			if (target != desiredFrame.get()) {
				desiredFrame.set(target);
				scheduleDecode();
			}
		}
	}

	public boolean isFailedFor(String skillKey) {
		return failed && Objects.equals(failedSkillKey, skillKey);
	}

	public boolean isReady() {
		return loaded && hasFrame && !failed && reusableTexture != null && uploadedGeneration == generation.get();
	}

	public @Nullable McTextureHandle textureResources() {
		return reusableTexture;
	}

	public int videoWidth() {
		return videoWidth;
	}

	public int videoHeight() {
		return videoHeight;
	}

	public boolean isPlaying() {
		return playing;
	}

	public boolean isSlowMotion() {
		return playbackRate < NORMAL_SPEED;
	}

	public double currentTimeSec() {
		return playheadSec;
	}

	public double durationSec() {
		return durationSec;
	}

	public float progress() {
		double dur = this.durationSec;
		if (dur <= 0.0) {
			return 0.0f;
		}
		return (float) Math.clamp(playheadSec / dur, 0.0, 1.0);
	}

	public void togglePause() {
		this.playing = !this.playing;
		this.lastUpdateNanos = System.nanoTime();
	}

	public void setPlaying(boolean playing) {
		this.playing = playing;
		this.lastUpdateNanos = System.nanoTime();
	}

	public void toggleSlowMotion() {
		this.playbackRate = isSlowMotion() ? NORMAL_SPEED : SLOW_SPEED;
		this.lastUpdateNanos = System.nanoTime();
	}

	public void setSlowMotion(boolean slow) {
		this.playbackRate = slow ? SLOW_SPEED : NORMAL_SPEED;
		this.lastUpdateNanos = System.nanoTime();
	}

	public void restart() {
		this.playheadSec = 0.0;
		this.playing = true;
		this.lastUpdateNanos = System.nanoTime();
		this.desiredFrame.set(0);
		scheduleDecode();
	}

	public void seekNormalized(double fraction) {
		double clamped = Math.clamp(fraction, 0.0, 1.0);
		int frames = this.totalFrames;
		double dur = this.durationSec;
		if (!loaded || frames <= 0 || dur <= 0.0) {
			return;
		}
		this.playheadSec = clamped * dur;
		this.lastUpdateNanos = System.nanoTime();
		int target = computeFrameIndex(this.playheadSec, this.fps, frames);
		this.desiredFrame.set(target);
		scheduleDecode();
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		generation.incrementAndGet();
		try {
			worker.submit(this::closeWorkerDecoder);
		} catch (Exception ignored) {
		}
		worker.shutdown();
		closeGpuResourcesOnRenderThread();
	}

	static int computeFrameIndex(double playheadSec, double fps, int totalFrames) {
		if (totalFrames <= 1 || fps <= 0.0) {
			return 0;
		}
		int idx = (int) Math.floor(Math.max(0.0, playheadSec) * fps);
		return Math.clamp(idx, 0, totalFrames - 1);
	}

	private void scheduleDecode() {
		if (closed || !loaded || failed) {
			return;
		}
		int gen = generation.get();
		if (decodeQueued.compareAndSet(false, true)) {
			worker.submit(() -> drainDecodeLoopOnWorker(gen));
		}
	}

	private void openAndDecodeFirstOnWorker(int gen, String skillKey, Path mp4Path, double fallbackFps) {
		if (closed || generation.get() != gen) {
			return;
		}
		closeWorkerDecoder();
		try {
			byte[] bytes = Files.readAllBytes(mp4Path);
			if (closed || generation.get() != gen) {
				return;
			}
			Mp4SkillDecoder decoder = Mp4SkillDecoder.open(bytes, fallbackFps);
			if (closed || generation.get() != gen) {
				decoder.close();
				return;
			}
			this.workerDecoder = decoder;
			this.workerGeneration = gen;
			this.videoWidth = decoder.width();
			this.videoHeight = decoder.height();
			this.totalFrames = decoder.totalFrames();
			this.fps = decoder.fps();
			this.durationSec = decoder.durationSec();
			ensurePixelBuffers(decoder.width(), decoder.height());

			int firstTarget = desiredFrame.get();
			boolean updated = decoder.decodeFrameAt(firstTarget, backPixels);
			if (decoder.totalFrames() != this.totalFrames) {
				this.totalFrames = decoder.totalFrames();
				this.durationSec = decoder.durationSec();
			}
			if (closed || generation.get() != gen) {
				closeWorkerDecoder();
				return;
			}
			if (updated) {
				swapPixelBuffers(decoder.width(), decoder.height(), gen);
			}
			this.loaded = true;
			// If desiredFrame moved while loading, kick off catch-up decode
			if (desiredFrame.get() != firstTarget) {
				scheduleDecode();
			}
		} catch (Exception e) {
			closeWorkerDecoder();
			if (generation.get() == gen) {
				this.failed = true;
				this.failedSkillKey = skillKey;
				WikiDataManager.get().markSkillMp4Failed(skillKey, true);
				CatRealmWikiClient.LOGGER.warn("[CRAdd] MP4 skill decode failed for {}: {}", skillKey, e.getMessage());
			}
		} finally {
			if (closed) {
				closeWorkerDecoder();
			}
		}
	}

	private void drainDecodeLoopOnWorker(int gen) {
		try {
			while (!closed && generation.get() == gen) {
				decodeQueued.set(false);
				Mp4SkillDecoder decoder = this.workerDecoder;
				if (decoder == null || this.workerGeneration != gen) {
					return;
				}
				int target = desiredFrame.get();
				if (target == decoder.lastDecodedFrame()) {
					return;
				}
				boolean updated = decoder.decodeFrameAt(target, backPixels);
				if (decoder.totalFrames() != this.totalFrames) {
					this.totalFrames = decoder.totalFrames();
					this.durationSec = decoder.durationSec();
				}
				if (closed || generation.get() != gen) {
					return;
				}
				if (updated) {
					swapPixelBuffers(decoder.width(), decoder.height(), gen);
				}
				if (desiredFrame.get() == target) {
					return;
				}
			}
		} catch (Exception e) {
			closeWorkerDecoder();
			if (generation.get() == gen) {
				String key = this.activeSkillKey;
				this.failed = true;
				this.failedSkillKey = key;
				if (key != null) {
					WikiDataManager.get().markSkillMp4Failed(key, true);
				}
				CatRealmWikiClient.LOGGER.warn("[CRAdd] MP4 runtime decode error for {}: {}", key, e.getMessage());
			}
		} finally {
			decodeQueued.set(false);
			if (closed) {
				closeWorkerDecoder();
			}
		}
	}

	private void ensurePixelBuffers(int w, int h) {
		int pixelCount = w * h;
		synchronized (bufferLock) {
			if (backPixels == null || backPixels.length != pixelCount) {
				backPixels = new int[pixelCount];
				frontPixels = new int[pixelCount];
			}
			bufferWidth = w;
			bufferHeight = h;
		}
	}

	private void swapPixelBuffers(int w, int h, int gen) {
		synchronized (bufferLock) {
			if (generation.get() != gen) {
				return;
			}
			int[] tmp = frontPixels;
			frontPixels = backPixels;
			backPixels = tmp;
			bufferWidth = w;
			bufferHeight = h;
			bufferGeneration = gen;
		}
		this.hasFrame = true;
		this.frameDirty.set(true);
	}

	private void uploadFrontBufferOnRenderThread(int expectedGen) {
		int w;
		int h;
		int uploadedGen;
		int[] snapshot;
		synchronized (bufferLock) {
			if (frontPixels == null || bufferWidth <= 0 || bufferHeight <= 0 || bufferGeneration != expectedGen) {
				return;
			}
			w = bufferWidth;
			h = bufferHeight;
			uploadedGen = bufferGeneration;
			int pixelCount = w * h;
			if (uploadSnapshot == null || uploadSnapshot.length != pixelCount) {
				uploadSnapshot = new int[pixelCount];
			}
			System.arraycopy(frontPixels, 0, uploadSnapshot, 0, pixelCount);
			snapshot = uploadSnapshot;
		}

		ensureGpuTextureOnRenderThread(w, h);
		NativeImage image = this.reusableImage;
		McTextureHandle texture = this.reusableTexture;
		if (image == null || texture == null) {
			return;
		}
		for (int y = 0; y < h; y++) {
			int rowOffset = y * w;
			for (int x = 0; x < w; x++) {
				image.setPixel(x, y, snapshot[rowOffset + x]);
			}
		}
		texture.update(image);
		if (generation.get() == uploadedGen) {
			this.uploadedGeneration = uploadedGen;
		}
	}

	private void clearReusableTextureIfMatching(int w, int h) {
		if (reusableImage == null || reusableTexture == null || gpuWidth != w || gpuHeight != h) {
			return;
		}
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				reusableImage.setPixel(x, y, CLEAR_BG_ARGB);
			}
		}
		reusableTexture.update(reusableImage);
	}

	private void ensureGpuTextureOnRenderThread(int w, int h) {
		if (reusableTexture != null && reusableImage != null && gpuWidth == w && gpuHeight == h) {
			return;
		}
		closeGpuResourcesOnRenderThread();
		NativeImage image = new NativeImage(w, h, false);
		McTextureHandle resources = McTextureHandle.fromNativeImage("catrealm_wiki_mp4_preview", image, false);
		this.reusableImage = image;
		this.reusableTexture = resources;
		this.gpuWidth = w;
		this.gpuHeight = h;
	}

	private void closeWorkerDecoder() {
		Mp4SkillDecoder decoder = this.workerDecoder;
		this.workerDecoder = null;
		this.workerGeneration = -1;
		if (decoder != null) {
			decoder.close();
		}
	}

	private void closeGpuResourcesOnRenderThread() {
		if (reusableTexture != null) {
			reusableTexture.close();
			reusableTexture = null;
		}
		if (reusableImage != null) {
			reusableImage.close();
			reusableImage = null;
		}
		gpuWidth = 0;
		gpuHeight = 0;
	}
}

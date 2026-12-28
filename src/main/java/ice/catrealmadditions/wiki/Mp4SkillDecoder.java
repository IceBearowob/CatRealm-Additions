package ice.catrealmadditions.wiki;

import org.jcodec.codecs.h264.H264Decoder;
import org.jcodec.codecs.h264.io.model.Frame;
import org.jcodec.common.DemuxerTrack;
import org.jcodec.common.DemuxerTrackMeta;
import org.jcodec.common.VideoCodecMeta;
import org.jcodec.common.io.ByteBufferSeekableByteChannel;
import org.jcodec.common.model.ColorSpace;
import org.jcodec.common.model.Packet;
import org.jcodec.common.model.Picture;
import org.jcodec.common.model.Rect;
import org.jcodec.common.model.Size;
import org.jcodec.containers.mp4.demuxer.AbstractMP4DemuxerTrack;
import org.jcodec.containers.mp4.demuxer.MP4Demuxer;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Pure-Java frame-by-frame Constrained Baseline H.264 MP4 decoder backed by JCodec.
 * Operates completely in memory ({@link ByteBufferSeekableByteChannel}) for zero random disk I/O
 * and supports low-latency GOP keyframe seeking without B-frame reordering.
 */
public final class Mp4SkillDecoder implements AutoCloseable {
	private static final double DEFAULT_FPS = 24.0;
	private static final int MAX_VIDEO_DIM = 1920;

	private final MP4Demuxer demuxer;
	private final AbstractMP4DemuxerTrack track;
	private final H264Decoder decoder;
	private final int[] keyFrames;
	private final int width;
	private final int height;
	private final int totalFrames;
	private final double fps;
	private final double durationSec;

	private final byte[][] decodeScratch;
	private int lastDecodedFrame = -1;
	private boolean closed;

	private Mp4SkillDecoder(
			MP4Demuxer demuxer,
			AbstractMP4DemuxerTrack track,
			H264Decoder decoder,
			int[] keyFrames,
			int width,
			int height,
			int totalFrames,
			double fps,
			double durationSec
	) {
		this.demuxer = demuxer;
		this.track = track;
		this.decoder = decoder;
		this.keyFrames = keyFrames;
		this.width = width;
		this.height = height;
		this.totalFrames = totalFrames;
		this.fps = fps;
		this.durationSec = durationSec;
		this.decodeScratch = allocateScratch(width, height);
	}

	public static Mp4SkillDecoder open(byte[] mp4Bytes, double fallbackFps) throws IOException {
		if (mp4Bytes == null || mp4Bytes.length < 32) {
			throw new IOException("MP4 payload is empty or too small");
		}
		ByteBufferSeekableByteChannel channel = ByteBufferSeekableByteChannel.readFromByteBuffer(ByteBuffer.wrap(mp4Bytes));
		MP4Demuxer demuxer = MP4Demuxer.createMP4Demuxer(channel);
		boolean success = false;
		try {
			DemuxerTrack rawTrack = demuxer.getVideoTrack();
			if (!(rawTrack instanceof AbstractMP4DemuxerTrack track)) {
				throw new IOException("MP4 contains no seekable video track");
			}
			DemuxerTrackMeta meta = track.getMeta();
			if (meta == null) {
				throw new IOException("MP4 video track metadata missing");
			}
			ByteBuffer codecPrivate = meta.getCodecPrivate();
			if (codecPrivate == null || !codecPrivate.hasRemaining()) {
				throw new IOException("MP4 H.264 avcC/SPS/PPS codec private missing");
			}
			H264Decoder decoder = H264Decoder.createH264DecoderFromCodecPrivate(codecPrivate.duplicate());

			int totalFrames = (int) Math.max(track.getFrameCount(), meta.getTotalFrames());
			if (totalFrames <= 0) {
				throw new IOException("MP4 video track has zero frames");
			}

			VideoCodecMeta videoMeta = meta.getVideoCodecMeta();
			Size size = videoMeta != null ? videoMeta.getSize() : null;
			int width = size != null ? size.getWidth() : 0;
			int height = size != null ? size.getHeight() : 0;
			if (width <= 0 || height <= 0 || width > MAX_VIDEO_DIM || height > MAX_VIDEO_DIM) {
				throw new IOException("Unsupported MP4 video dimensions: " + width + "x" + height);
			}

			double durationSec = meta.getTotalDuration();
			double fps = (durationSec > 0.0 && totalFrames > 0)
					? (totalFrames / durationSec)
					: (fallbackFps > 0.0 ? fallbackFps : DEFAULT_FPS);
			if (!Double.isFinite(fps) || fps < 1.0 || fps > 120.0) {
				fps = (fallbackFps > 0.0 && Double.isFinite(fallbackFps)) ? fallbackFps : DEFAULT_FPS;
			}
			if (!Double.isFinite(durationSec) || durationSec <= 0.0) {
				durationSec = totalFrames / fps;
			}

			int[] rawSeekFrames = meta.getSeekFrames();
			int[] keyFrames = normalizeKeyFrames(rawSeekFrames, totalFrames);

			Mp4SkillDecoder result = new Mp4SkillDecoder(
					demuxer,
					track,
					decoder,
					keyFrames,
					width,
					height,
					totalFrames,
					fps,
					durationSec
			);
			success = true;
			return result;
		} finally {
			if (!success) {
				try {
					demuxer.close();
				} catch (IOException ignored) {
				}
			}
		}
	}

	public int width() {
		return width;
	}

	public int height() {
		return height;
	}

	public int totalFrames() {
		return totalFrames;
	}

	public double fps() {
		return fps;
	}

	public double durationSec() {
		return durationSec;
	}

	public int lastDecodedFrame() {
		return lastDecodedFrame;
	}

	/**
	 * Decodes {@code targetFrame} (0-based, clamped to valid range) into {@code outArgb}
	 * (length {@code width * height}, packed {@code 0xAARRGGBB} for {@code NativeImage.setPixel}).
	 * Returns {@code true} if {@code outArgb} was updated, or {@code false} if already at that frame.
	 */
	public boolean decodeFrameAt(int targetFrame, int[] outArgb) throws IOException {
		if (closed) {
			return false;
		}
		if (outArgb.length < width * height) {
			throw new IllegalArgumentException("Output ARGB buffer too small: " + outArgb.length + " < " + (width * height));
		}
		int clamped = Math.clamp(targetFrame, 0, totalFrames - 1);
		if (clamped == lastDecodedFrame) {
			return false;
		}

		int nearestKey = findNearestKeyFrameAtOrBefore(keyFrames, clamped);
		boolean needSeek = lastDecodedFrame < 0
				|| clamped < lastDecodedFrame
				|| nearestKey > lastDecodedFrame;

		if (needSeek) {
			if (!track.gotoFrame(nearestKey)) {
				if (!track.gotoSyncFrame(clamped)) {
					track.gotoFrame(0);
					nearestKey = 0;
				} else {
					nearestKey = (int) track.getCurFrame();
				}
			}
		}

		int cur = (int) track.getCurFrame();
		Picture targetPicture = null;
		while (cur <= clamped) {
			Packet packet = track.nextFrame();
			if (packet == null) {
				break;
			}
			Frame decoded = decoder.decodeFrame(packet.getData(), decodeScratch);
			if (decoded == null) {
				throw new IOException("H.264 decoder returned null frame at index " + cur);
			}
			if (cur == clamped) {
				targetPicture = decoded;
			}
			lastDecodedFrame = cur;
			cur++;
		}

		if (targetPicture == null) {
			return false;
		}
		yuv420PictureToArgb(targetPicture, width, height, outArgb);
		return true;
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		try {
			demuxer.close();
		} catch (IOException ignored) {
		}
	}

	static int[] normalizeKeyFrames(int @Nullable [] rawSeekFrames, int totalFrames) {
		if (rawSeekFrames == null || rawSeekFrames.length == 0) {
			return new int[]{0};
		}
		int[] copy = Arrays.copyOf(rawSeekFrames, rawSeekFrames.length);
		Arrays.sort(copy);
		// Ensure frame 0 is always present and all values stay in [0, totalFrames - 1]
		int[] result = new int[copy.length + 1];
		int count = 0;
		if (copy[0] > 0) {
			result[count++] = 0;
		}
		for (int v : copy) {
			int clamped = Math.clamp(v, 0, Math.max(0, totalFrames - 1));
			if (count == 0 || result[count - 1] != clamped) {
				result[count++] = clamped;
			}
		}
		return Arrays.copyOf(result, count);
	}

	static int findNearestKeyFrameAtOrBefore(int[] sortedKeyFrames, int targetFrame) {
		if (sortedKeyFrames == null || sortedKeyFrames.length == 0 || targetFrame <= 0) {
			return 0;
		}
		int idx = Arrays.binarySearch(sortedKeyFrames, targetFrame);
		if (idx >= 0) {
			return sortedKeyFrames[idx];
		}
		int insertionPoint = -idx - 1;
		return insertionPoint > 0 ? sortedKeyFrames[insertionPoint - 1] : 0;
	}

	/**
	 * Converts a JCodec YUV420P/YUV420J {@link Picture} (where plane bytes are signed value-128)
	 * directly into packed {@code 0xAARRGGBB} pixels using fixed-point integer arithmetic.
	 */
	static void yuv420PictureToArgb(Picture pic, int dstWidth, int dstHeight, int[] outArgb) {
		byte[] yPlane = pic.getPlaneData(0);
		byte[] uPlane = pic.getPlaneData(1);
		byte[] vPlane = pic.getPlaneData(2);

		int lumaStride = pic.getWidth();
		int chromaStride = pic.getPlaneWidth(1);
		Rect crop = pic.getCrop();
		int cropX = crop != null ? crop.getX() : 0;
		int cropY = crop != null ? crop.getY() : 0;
		int srcW = Math.min(dstWidth, pic.getCroppedWidth());
		int srcH = Math.min(dstHeight, pic.getCroppedHeight());
		boolean fullRange = pic.getColor() == ColorSpace.YUV420J;

		if (srcW < dstWidth || srcH < dstHeight) {
			Arrays.fill(outArgb, 0, dstWidth * dstHeight, 0xFF1A1C22);
		}

		for (int y = 0; y < srcH; y++) {
			int sy = cropY + y;
			int yRow = sy * lumaStride + cropX;
			int uvRow = (sy >> 1) * chromaStride + (cropX >> 1);
			int dstRow = y * dstWidth;

			for (int x = 0; x < srcW; x++) {
				int ySigned = yPlane[yRow + x];
				int uvIdx = uvRow + (x >> 1);
				int cb = uPlane[uvIdx];
				int cr = vPlane[uvIdx];
				outArgb[dstRow + x] = fullRange
						? yuvFullRangeToArgb(ySigned, cb, cr)
						: yuvLimitedRangeToArgb(ySigned, cb, cr);
			}
		}
	}

	/**
	 * BT.601 studio/limited range (Y in 16..235, Cb/Cr in 16..240) with JCodec's signed -128 offset.
	 */
	static int yuvLimitedRangeToArgb(int ySigned, int cbSigned, int crSigned) {
		// ySigned = rawY - 128 -> c = rawY - 16 = ySigned + 112
		int c = ySigned + 112;
		int r = (298 * c + 409 * crSigned + 128) >> 8;
		int g = (298 * c - 100 * cbSigned - 208 * crSigned + 128) >> 8;
		int b = (298 * c + 516 * cbSigned + 128) >> 8;
		return packOpaqueArgb(r, g, b);
	}

	/**
	 * Full-range JPEG YUV420J (Y in 0..255) with JCodec's signed -128 offset.
	 */
	static int yuvFullRangeToArgb(int ySigned, int cbSigned, int crSigned) {
		int y = ySigned + 128;
		int r = y + ((359 * crSigned + 128) >> 8);
		int g = y - ((88 * cbSigned + 183 * crSigned - 128) >> 8);
		int b = y + ((454 * cbSigned + 128) >> 8);
		return packOpaqueArgb(r, g, b);
	}

	private static int packOpaqueArgb(int r, int g, int b) {
		int cr = r < 0 ? 0 : (r > 255 ? 255 : r);
		int cg = g < 0 ? 0 : (g > 255 ? 255 : g);
		int cb = b < 0 ? 0 : (b > 255 ? 255 : b);
		return 0xFF000000 | (cr << 16) | (cg << 8) | cb;
	}

	private static byte[][] allocateScratch(int width, int height) {
		int mbW = ((width + 15) >> 4) << 4;
		int mbH = ((height + 15) >> 4) << 4;
		int ySize = mbW * mbH;
		int uvSize = (mbW >> 1) * (mbH >> 1);
		return new byte[][]{
				new byte[ySize],
				new byte[uvSize],
				new byte[uvSize]
		};
	}
}

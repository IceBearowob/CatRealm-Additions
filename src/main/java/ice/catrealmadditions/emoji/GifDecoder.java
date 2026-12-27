package ice.catrealmadditions.emoji;

import org.jspecify.annotations.Nullable;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Decodes static images (PNG/GIF/JPEG) and multi-frame animated GIFs into bounded ARGB pixel arrays
 * on background threads without allocating off-heap NativeImage memory.
 */
public final class GifDecoder {
	public static final int MAX_ANIMATION_FRAMES = 60;
	public static final int MAX_SHEET_DIMENSION = 4096;
	public static final int MIN_FRAME_DELAY_MS = 20;
	public static final int DEFAULT_FRAME_DELAY_MS = 100;

	static {
		ImageIO.setUseCache(false);
	}

	private GifDecoder() {
	}

	public record DecodedImage(int width, int height, int[] argbPixels) {
	}

	public record DecodedSpriteSheet(
			int sheetWidth,
			int sheetHeight,
			int frameWidth,
			int frameHeight,
			int cols,
			int rows,
			int frameCount,
			int[] frameDelaysMs,
			int totalDurationMs,
			int[] argbPixels
	) {
		public int frameIndexAt(long elapsedMs) {
			return GifDecoder.frameIndexAt(frameCount, frameDelaysMs, totalDurationMs, elapsedMs);
		}
	}

	public static int frameIndexAt(int frameCount, int[] frameDelaysMs, int totalDurationMs, long elapsedMs) {
		if (frameCount <= 1 || totalDurationMs <= 0) {
			return 0;
		}
		long t = Math.floorMod(elapsedMs, totalDurationMs);
		int acc = 0;
		for (int i = 0; i < frameDelaysMs.length; i++) {
			acc += frameDelaysMs[i];
			if (t < acc) {
				return i;
			}
		}
		return frameCount - 1;
	}

	public static @Nullable DecodedImage decodeStatic(byte[] bytes, int maxDimension) throws IOException {
		if (bytes.length == 0) {
			return null;
		}
		BufferedImage raw = ImageIO.read(new ByteArrayInputStream(bytes));
		if (raw == null || raw.getWidth() <= 0 || raw.getHeight() <= 0) {
			return null;
		}
		BufferedImage scaled = scaleDownIfNeeded(raw, maxDimension);
		int width = scaled.getWidth();
		int height = scaled.getHeight();
		int[] pixels = new int[width * height];
		scaled.getRGB(0, 0, width, height, pixels, 0, width);
		return new DecodedImage(width, height, pixels);
	}

	public static @Nullable DecodedSpriteSheet decodeAnimatedGif(byte[] bytes, int maxFrameDimension) throws IOException {
		if (bytes.length == 0) {
			return null;
		}

		Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
		if (!readers.hasNext()) {
			return null;
		}

		ImageReader reader = readers.next();
		try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
			if (input == null) {
				return null;
			}
			reader.setInput(input, false);

			int numImages = Math.min(reader.getNumImages(true), MAX_ANIMATION_FRAMES);
			if (numImages <= 0) {
				return null;
			}
			// Keep sprite sheet within 4096x4096 GPU texture limits while preserving crisp 640px frames on typical clips
			int gridCols = (int) Math.ceil(Math.sqrt(numImages));
			int effectiveMaxDim = Math.max(1, Math.min(maxFrameDimension, MAX_SHEET_DIMENSION / Math.max(1, gridCols)));

			int canvasWidth = 0;
			int canvasHeight = 0;
			IIOMetadata streamMeta = reader.getStreamMetadata();
			if (streamMeta != null) {
				Node root = streamMeta.getAsTree(streamMeta.getNativeMetadataFormatName());
				Node lsd = findChild(root, "LogicalScreenDescriptor");
				if (lsd != null) {
					canvasWidth = getIntAttr(lsd, "logicalScreenWidth", 0);
					canvasHeight = getIntAttr(lsd, "logicalScreenHeight", 0);
				}
			}

			BufferedImage firstFrame = reader.read(0);
			if (canvasWidth <= 0) {
				canvasWidth = firstFrame.getWidth();
			}
			if (canvasHeight <= 0) {
				canvasHeight = firstFrame.getHeight();
			}
			if (canvasWidth <= 0 || canvasHeight <= 0) {
				return null;
			}

			BufferedImage master = new BufferedImage(canvasWidth, canvasHeight, BufferedImage.TYPE_INT_ARGB);
			Graphics2D masterG = master.createGraphics();
			masterG.setComposite(AlphaComposite.SrcOver);

			List<BufferedImage> frames = new ArrayList<>(numImages);
			List<Integer> delays = new ArrayList<>(numImages);

			try {
				for (int i = 0; i < numImages; i++) {
					BufferedImage frame = (i == 0) ? firstFrame : reader.read(i);
					FrameMeta meta = readFrameMeta(reader.getImageMetadata(i));

					BufferedImage backup = null;
					if ("restoreToPrevious".equals(meta.disposal)) {
						backup = copyImage(master);
					}

					masterG.drawImage(frame, meta.left, meta.top, null);
					frames.add(scaleDownIfNeeded(master, effectiveMaxDim));
					delays.add(meta.delayMs);

					if ("restoreToBackgroundColor".equals(meta.disposal)) {
						masterG.setComposite(AlphaComposite.Clear);
						masterG.fillRect(meta.left, meta.top, frame.getWidth(), frame.getHeight());
						masterG.setComposite(AlphaComposite.SrcOver);
					} else if ("restoreToPrevious".equals(meta.disposal) && backup != null) {
						masterG.setComposite(AlphaComposite.Src);
						masterG.drawImage(backup, 0, 0, null);
						masterG.setComposite(AlphaComposite.SrcOver);
					}
				}
			} finally {
				masterG.dispose();
			}

			if (frames.isEmpty()) {
				return null;
			}

			int frameWidth = frames.getFirst().getWidth();
			int frameHeight = frames.getFirst().getHeight();
			int count = frames.size();
			int cols = (int) Math.ceil(Math.sqrt(count));
			int rows = (int) Math.ceil((double) count / cols);
			int sheetWidth = cols * frameWidth;
			int sheetHeight = rows * frameHeight;

			BufferedImage sheet = new BufferedImage(sheetWidth, sheetHeight, BufferedImage.TYPE_INT_ARGB);
			Graphics2D sheetG = sheet.createGraphics();
			try {
				for (int i = 0; i < count; i++) {
					int col = i % cols;
					int row = i / cols;
					sheetG.drawImage(frames.get(i), col * frameWidth, row * frameHeight, null);
				}
			} finally {
				sheetG.dispose();
			}

			int[] pixels = new int[sheetWidth * sheetHeight];
			sheet.getRGB(0, 0, sheetWidth, sheetHeight, pixels, 0, sheetWidth);

			int[] delayArray = new int[count];
			int totalMs = 0;
			for (int i = 0; i < count; i++) {
				int d = delays.get(i);
				delayArray[i] = d;
				totalMs += d;
			}

			return new DecodedSpriteSheet(
					sheetWidth,
					sheetHeight,
					frameWidth,
					frameHeight,
					cols,
					rows,
					count,
					delayArray,
					totalMs,
					pixels
			);
		} finally {
			reader.dispose();
		}
	}

	private static BufferedImage scaleDownIfNeeded(BufferedImage source, int maxDimension) {
		int srcW = source.getWidth();
		int srcH = source.getHeight();
		if (srcW <= maxDimension && srcH <= maxDimension && source.getType() == BufferedImage.TYPE_INT_ARGB) {
			return copyImage(source);
		}
		int dstW = srcW;
		int dstH = srcH;
		if (srcW > maxDimension || srcH > maxDimension) {
			double scale = Math.min((double) maxDimension / srcW, (double) maxDimension / srcH);
			dstW = Math.max(1, (int) Math.round(srcW * scale));
			dstH = Math.max(1, (int) Math.round(srcH * scale));
		}
		BufferedImage resized = new BufferedImage(dstW, dstH, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = resized.createGraphics();
		try {
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			g.drawImage(source, 0, 0, dstW, dstH, null);
		} finally {
			g.dispose();
		}
		return resized;
	}

	private static BufferedImage copyImage(BufferedImage source) {
		BufferedImage copy = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = copy.createGraphics();
		try {
			g.drawImage(source, 0, 0, null);
		} finally {
			g.dispose();
		}
		return copy;
	}

	private record FrameMeta(int left, int top, int delayMs, String disposal) {
	}

	private static FrameMeta readFrameMeta(@Nullable IIOMetadata metadata) {
		int left = 0;
		int top = 0;
		int delayMs = DEFAULT_FRAME_DELAY_MS;
		String disposal = "none";

		if (metadata != null) {
			try {
				Node root = metadata.getAsTree("javax_imageio_gif_image_1.0");
				Node imgDesc = findChild(root, "ImageDescriptor");
				if (imgDesc != null) {
					left = getIntAttr(imgDesc, "imageLeftPosition", 0);
					top = getIntAttr(imgDesc, "imageTopPosition", 0);
				}
				Node gce = findChild(root, "GraphicControlExtension");
				if (gce != null) {
					int delayCs = getIntAttr(gce, "delayTime", DEFAULT_FRAME_DELAY_MS / 10);
					delayMs = Math.max(MIN_FRAME_DELAY_MS, delayCs * 10);
					String disp = getStringAttr(gce, "disposalMethod");
					if (disp != null && !disp.isBlank()) {
						disposal = disp;
					}
				}
			} catch (IllegalArgumentException ignored) {
				// Use defaults if metadata format differs
			}
		}
		return new FrameMeta(left, top, delayMs, disposal);
	}

	private static @Nullable Node findChild(Node parent, String name) {
		NodeList children = parent.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			Node child = children.item(i);
			if (name.equals(child.getNodeName())) {
				return child;
			}
		}
		return null;
	}

	private static int getIntAttr(Node node, String attrName, int fallback) {
		String value = getStringAttr(node, attrName);
		if (value == null) {
			return fallback;
		}
		try {
			return Integer.parseInt(value);
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static @Nullable String getStringAttr(Node node, String attrName) {
		NamedNodeMap attrs = node.getAttributes();
		if (attrs == null) {
			return null;
		}
		Node attr = attrs.getNamedItem(attrName);
		return attr != null ? attr.getNodeValue() : null;
	}
}

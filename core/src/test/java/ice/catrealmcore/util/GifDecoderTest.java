package ice.catrealmcore.util;

import org.junit.jupiter.api.Test;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GifDecoderTest {
	@Test
	void decodesAndScalesStaticPng() throws IOException {
		BufferedImage img = new BufferedImage(256, 128, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setColor(new Color(0x33, 0x99, 0xFF, 0xFF));
		g.fillRect(0, 0, 256, 128);
		g.dispose();

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		ImageIO.write(img, "png", baos);

		GifDecoder.DecodedImage decoded = GifDecoder.decodeStatic(baos.toByteArray(), 64);
		assertNotNull(decoded);
		assertEquals(64, decoded.width());
		assertEquals(32, decoded.height());
		assertEquals(64 * 32, decoded.argbPixels().length);
	}

	@Test
	void decodesMultiFrameAnimatedGifIntoSpriteSheet() throws IOException {
		BufferedImage frame1 = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g1 = frame1.createGraphics();
		g1.setColor(Color.RED);
		g1.fillRect(0, 0, 32, 32);
		g1.dispose();

		BufferedImage frame2 = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g2 = frame2.createGraphics();
		g2.setColor(Color.BLUE);
		g2.fillRect(0, 0, 32, 32);
		g2.dispose();

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
		try (ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
			writer.setOutput(ios);
			writer.prepareWriteSequence(null);
			ImageWriteParam param = writer.getDefaultWriteParam();
			writer.writeToSequence(new IIOImage(frame1, null, null), param);
			writer.writeToSequence(new IIOImage(frame2, null, null), param);
			writer.endWriteSequence();
		} finally {
			writer.dispose();
		}

		GifDecoder.DecodedSpriteSheet sheet = GifDecoder.decodeAnimatedGif(baos.toByteArray(), 64);
		assertNotNull(sheet);
		assertEquals(2, sheet.frameCount());
		assertEquals(32, sheet.frameWidth());
		assertEquals(32, sheet.frameHeight());
		assertTrue(sheet.totalDurationMs() >= GifDecoder.MIN_FRAME_DELAY_MS * 2);
		assertEquals(0, sheet.frameIndexAt(0));
		assertEquals(1, sheet.frameIndexAt(sheet.frameDelaysMs()[0] + 1));
	}

	@Test
	void rejectsOversizedGifCanvasHeaderBeforeAllocation() throws IOException {
		// Minimal GIF89a header with LogicalScreenDescriptor width=32768, height=32768 and a 1x1 image descriptor
		byte[] crafted = new byte[] {
				'G', 'I', 'F', '8', '9', 'a',
				0x00, (byte) 0x80, // width = 32768 (LE)
				0x00, (byte) 0x80, // height = 32768 (LE)
				(byte) 0x80, 0x00, 0x00, // GCT flag=1, 2 colors
				0x00, 0x00, 0x00, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF,
				0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00,
				0x02, 0x02, 0x44, 0x01, 0x00,
				0x3B
		};
		assertNull(GifDecoder.decodeAnimatedGif(crafted, 64));
	}
}

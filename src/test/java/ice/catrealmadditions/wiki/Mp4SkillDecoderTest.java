package ice.catrealmadditions.wiki;

import org.jcodec.common.model.ColorSpace;
import org.jcodec.common.model.Picture;
import org.jcodec.common.model.Rect;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Mp4SkillDecoderTest {
	@Test
	void yuvLimitedRangeToArgbPreservesRgbChannelOrderAndRange() {
		// Neutral black (Y=16 -> -112, Cb=128 -> 0, Cr=128 -> 0)
		assertEquals(0xFF000000, Mp4SkillDecoder.yuvLimitedRangeToArgb(-112, 0, 0));
		// Neutral white (Y=235 -> +107, Cb=128 -> 0, Cr=128 -> 0)
		assertEquals(0xFFFFFFFF, Mp4SkillDecoder.yuvLimitedRangeToArgb(107, 0, 0));

		// Warm fire orange/red (high Cr, negative Cb): R must dominate B (no R/B swap)
		int orange = Mp4SkillDecoder.yuvLimitedRangeToArgb(10, -50, 75);
		int oR = (orange >>> 16) & 0xFF;
		int oG = (orange >>> 8) & 0xFF;
		int oB = orange & 0xFF;
		assertEquals(0xFF, (orange >>> 24) & 0xFF);
		assertTrue(oR > 200 && oB < 80 && oR > oG, "Expected orange-red ARGB, got R=" + oR + " G=" + oG + " B=" + oB);

		// Frost blue (high Cb, negative Cr): B must dominate R
		int blue = Mp4SkillDecoder.yuvLimitedRangeToArgb(10, 75, -50);
		int bR = (blue >>> 16) & 0xFF;
		int bB = blue & 0xFF;
		assertTrue(bB > 200 && bR < 80, "Expected blue ARGB, got R=" + bR + " B=" + bB);
	}

	@Test
	void yuv420PictureToArgbRespectsCropRect() {
		// 16x16 macroblock-aligned YUV420P picture cropped to 10x6 (matches 960x544 -> 960x540 H.264 crop)
		Picture pic = Picture.createCropped(16, 16, ColorSpace.YUV420, new Rect(0, 0, 10, 6));
		Arrays.fill(pic.getPlaneData(0), (byte) 107); // white Y=235
		Arrays.fill(pic.getPlaneData(1), (byte) 0);   // neutral Cb
		Arrays.fill(pic.getPlaneData(2), (byte) 0);   // neutral Cr

		int[] out = new int[10 * 6];
		Mp4SkillDecoder.yuv420PictureToArgb(pic, 10, 6, out);
		for (int px : out) {
			assertEquals(0xFFFFFFFF, px);
		}
	}

	@Test
	void keyFrameNormalizationAndBinarySearchWork() {
		int[] keys = Mp4SkillDecoder.normalizeKeyFrames(new int[]{24, 48, 0, 24, 72}, 80);
		assertArrayEquals(new int[]{0, 24, 48, 72}, keys);

		assertEquals(0, Mp4SkillDecoder.findNearestKeyFrameAtOrBefore(keys, 0));
		assertEquals(0, Mp4SkillDecoder.findNearestKeyFrameAtOrBefore(keys, 23));
		assertEquals(24, Mp4SkillDecoder.findNearestKeyFrameAtOrBefore(keys, 24));
		assertEquals(24, Mp4SkillDecoder.findNearestKeyFrameAtOrBefore(keys, 47));
		assertEquals(72, Mp4SkillDecoder.findNearestKeyFrameAtOrBefore(keys, 79));

		int[] missingZero = Mp4SkillDecoder.normalizeKeyFrames(new int[]{12, 36}, 50);
		assertArrayEquals(new int[]{0, 12, 36}, missingZero);
	}

	@Test
	void computeFrameIndexClampsCleanly() {
		assertEquals(0, Mp4SkillPlayer.computeFrameIndex(-1.0, 24.0, 60));
		assertEquals(0, Mp4SkillPlayer.computeFrameIndex(0.0, 24.0, 60));
		assertEquals(24, Mp4SkillPlayer.computeFrameIndex(1.0, 24.0, 60));
		assertEquals(59, Mp4SkillPlayer.computeFrameIndex(10.0, 24.0, 60));
	}

	@Test
	void invalidMp4ThrowsIoException() {
		assertThrows(IOException.class, () -> Mp4SkillDecoder.open(new byte[0], 24.0));
		assertThrows(IOException.class, () -> Mp4SkillDecoder.open("not a real mp4 file payload at all".getBytes(), 24.0));
	}

	@Test
	void mp4DiskCacheValidatesSizeAndEvictsOldestLru(@TempDir Path tempDir) throws Exception {
		Path oldFile = tempDir.resolve("old.mp4");
		Path midFile = tempDir.resolve("mid.mp4");
		Path newFile = tempDir.resolve("new.mp4");

		Files.write(oldFile, new byte[400]);
		Files.write(midFile, new byte[400]);
		Files.write(newFile, new byte[400]);

		Instant base = Instant.parse("2026-01-01T00:00:00Z");
		Files.setLastModifiedTime(oldFile, FileTime.from(base));
		Files.setLastModifiedTime(midFile, FileTime.from(base.plusSeconds(60)));
		Files.setLastModifiedTime(newFile, FileTime.from(base.plusSeconds(120)));

		assertTrue(WikiDataManager.isValidCachedMp4(oldFile, 400));
		assertFalse(WikiDataManager.isValidCachedMp4(oldFile, 401));
		assertTrue(WikiDataManager.isValidCachedMp4(oldFile, 0));

		// Soft limit 900 bytes with 1200 bytes present -> must evict oldest ("old.mp4") only
		int removed = WikiDataManager.trimMp4DiskCache(tempDir, 900, newFile);
		assertEquals(1, removed);
		assertFalse(Files.exists(oldFile));
		assertTrue(Files.exists(midFile));
		assertTrue(Files.exists(newFile));
	}
}

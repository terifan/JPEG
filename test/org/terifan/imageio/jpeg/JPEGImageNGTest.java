package org.terifan.imageio.jpeg;

import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicInteger;
import static org.testng.Assert.*;
import org.testng.annotations.Test;


public class JPEGImageNGTest
{
	@Test
	public void testBlockWriteClipsAndUsesSourceStride()
	{
		JPEGImage image = new JPEGImage();
		image.configure(3, 2, BufferedImage.TYPE_INT_RGB);
		image.setRGB(1, 0, 3, 3, new int[]{0x112233, 0x445566, 0x778899, 0xaabbcc, 0xddeeff, 0, 1, 2, 3});
		assertEquals(image.getRGB(1, 0) & 0xffffff, 0x112233);
		assertEquals(image.getRGB(2, 0) & 0xffffff, 0x445566);
		assertEquals(image.getRGB(1, 1) & 0xffffff, 0xaabbcc);
		assertEquals(image.getRGB(2, 1) & 0xffffff, 0xddeeff);
	}


	@Test
	public void testReconfigureAndByteImageUseRgbValues()
	{
		JPEGImage image = new JPEGImage();
		image.configure(2, 2, BufferedImage.TYPE_INT_RGB);
		image.configure(2, 2, BufferedImage.TYPE_BYTE_GRAY);
		BufferedImage expected = new BufferedImage(2, 2, BufferedImage.TYPE_BYTE_GRAY);
		int[] pixels = {0xff0000, 0x00ff00, 0x0000ff, 0x808080};
		expected.setRGB(0, 0, 2, 2, pixels, 0, 2);
		image.setRGB(0, 0, 2, 2, pixels);
		for (int y = 0; y < 2; y++)
		{
			for (int x = 0; x < 2; x++)
			{
				assertEquals(image.getRGB(x, y), expected.getRGB(x, y));
			}
		}
	}


	@Test
	public void testInvalidBlockDoesNotPartiallyWrite()
	{
		JPEGImage image = new JPEGImage();
		image.configure(2, 2, BufferedImage.TYPE_INT_RGB);
		try
		{
			image.setRGB(0, 0, 2, 2, new int[]{1, 2, 3});
			fail("Expected a short pixel array to fail");
		}
		catch (IndexOutOfBoundsException expected)
		{
			assertEquals(image.getRGB(0, 0) & 0xffffff, 0);
		}
	}


	@Test
	public void testRenderListenerRunsAtEndOfScan()
	{
		JPEGImage image = new JPEGImage();
		AtomicInteger calls = new AtomicInteger();
		image.setRenderListener(calls::incrementAndGet);
		image.endOfScan(0);
		image.endOfScan(1);
		assertEquals(calls.get(), 2);
		image.setRenderListener(null);
		image.endOfScan(2);
		assertEquals(calls.get(), 2);
	}
}

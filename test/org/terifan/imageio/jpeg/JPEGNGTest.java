package org.terifan.imageio.jpeg;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import org.terifan.imageio.jpeg.decoder.JPEGBitInputStream;
import static org.testng.Assert.*;
import org.testng.annotations.Test;


public class JPEGNGTest
{
	@Test
	public void testColorSpaceGuessAndCaching() throws IOException
	{
		JPEG jpeg = new JPEG();
		jpeg.mSOFSegment = new SOFSegment(CompressionType.Huffman, 8, 8, 8, new ComponentInfo(0, 1, 0, 1, 1));
		jpeg.mColorSpace = null;
		ColorSpace grayscale = jpeg.getColorSpace();
		assertEquals(grayscale.getName(), "GrayScale");
		assertSame(jpeg.getColorSpace(), grayscale);
		jpeg.mColorSpaceTransform = new APP14Segment().decode(new JPEGBitInputStream(new ByteArrayInputStream(
			new byte[]{0, 14, 'A', 'd', 'o', 'b', 'e', 0, 100, 0, 0, 0, 0, 0})));
		assertEquals(jpeg.guessColorSpace().getName(), "GrayScale");
		jpeg.mColorSpaceTransform = null;
		jpeg.mSOFSegment = new SOFSegment(CompressionType.Huffman, 8, 8, 8,
			new ComponentInfo(0, 1, 0, 1, 1), new ComponentInfo(1, 2, 1, 1, 1), new ComponentInfo(2, 3, 1, 1, 1));
		assertEquals(jpeg.guessColorSpace().getName(), "YCbCr");
		assertSame(jpeg.getColorSpace(), grayscale);
	}


	@Test
	public void testDecodeModifyAndEncodeCoefficients() throws IOException
	{
		byte[] source;
		try (InputStream in = JPEGNGTest.class.getResourceAsStream("testimg.jpg"))
		{
			assertNotNull(in);
			source = in.readAllBytes();
		}
		JPEGImageIO io = new JPEGImageIO();
		JPEG jpeg = io.decode(source);
		int[][][][] coefficients = jpeg.getCoefficients();
		coefficients[0][0][0][0]++;
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		io.encode(jpeg, out);
		assertTrue(Arrays.deepEquals(io.decode(out.toByteArray()).getCoefficients(), coefficients));
	}


	@Test
	public void testAdobeTransformAfterFrameIsDetected() throws IOException
	{
		byte[] source;
		try (InputStream in = JPEGNGTest.class.getResourceAsStream("testimg.jpg"))
		{
			assertNotNull(in);
			source = in.readAllBytes();
		}
		int position = 2;
		while ((source[position + 1] & 255) != 0xc0)
		{
			int length = (source[position + 2] & 255) << 8 | (source[position + 3] & 255);
			position += length + 2;
		}
		int frameLength = (source[position + 2] & 255) << 8 | (source[position + 3] & 255);
		position += frameLength + 2;
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(source, 0, position);
		out.write(new byte[]{(byte)0xff, (byte)0xee, 0, 14, 'A', 'd', 'o', 'b', 'e', 0, 100, 0, 0, 0, 0, 0});
		out.write(source, position, source.length - position);
		byte[] adobe = out.toByteArray();
		JPEGImageIO io = new JPEGImageIO();
		assertEquals(io.decode(adobe).getColorSpace().getName(), "RGB");
		byte[] unknown = adobe.clone();
		unknown[position + 4] = 'X';
		assertEquals(io.decode(unknown).getColorSpace().getName(), "YCbCr");
		ByteArrayOutputStream shortApp14 = new ByteArrayOutputStream();
		shortApp14.write(source, 0, position);
		shortApp14.write(new byte[]{(byte)0xff, (byte)0xee, 0, 2});
		shortApp14.write(source, position, source.length - position);
		assertEquals(io.decode(shortApp14.toByteArray()).getColorSpace().getName(), "YCbCr");
		java.awt.image.BufferedImage original = io.read(adobe);
		ByteArrayOutputStream transcoded = new ByteArrayOutputStream();
		io.transcode(adobe, transcoded);
		assertEquals(io.decode(transcoded.toByteArray()).getColorSpace().getName(), "RGB");
		java.awt.image.BufferedImage result = io.read(transcoded.toByteArray());
		for (int y = 0; y < original.getHeight(); y++)
		{
			for (int x = 0; x < original.getWidth(); x++)
			{
				assertEquals(result.getRGB(x, y), original.getRGB(x, y));
			}
		}
	}
}

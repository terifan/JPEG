package org.terifan.imageio.jpeg;

import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.terifan.imageio.jpeg.DQTSegment.QuantizationTable;
import org.terifan.imageio.jpeg.decoder.IDCT;
import static org.testng.Assert.*;
import org.testng.annotations.Test;


public class JPEGImageIONGTest
{
	public static class FailingIDCT implements IDCT
	{
		@Override
		public void transform(int[] aCoefficients, QuantizationTable aTable)
		{
			throw new IllegalStateException("IDCT failure");
		}
	}

	private static byte[] fixture() throws IOException
	{
		try (InputStream in = JPEGImageIONGTest.class.getResourceAsStream("testimg.jpg"))
		{
			assertNotNull(in);
			return in.readAllBytes();
		}
	}


	private static BufferedImage image(int type)
	{
		BufferedImage image = new BufferedImage(19, 17, type);
		for (int y = 0; y < image.getHeight(); y++)
		{
			for (int x = 0; x < image.getWidth(); x++)
			{
				int r = 30 + x * 8;
				int g = 25 + y * 9;
				int b = 40 + (x + y) * 4;
				if (type == BufferedImage.TYPE_BYTE_GRAY) r = g = b = 25 + y * 9;
				image.setRGB(x, y, (r << 16) | (g << 8) | b);
			}
		}
		return image;
	}


	private static double meanAbsoluteError(BufferedImage a, BufferedImage b)
	{
		assertNotNull(a);
		assertNotNull(b);
		assertEquals(b.getWidth(), a.getWidth());
		assertEquals(b.getHeight(), a.getHeight());
		long error = 0;
		for (int y = 0; y < a.getHeight(); y++)
		{
			for (int x = 0; x < a.getWidth(); x++)
			{
				int rgbA = a.getRGB(x, y);
				int rgbB = b.getRGB(x, y);
				for (int shift = 0; shift <= 16; shift += 8)
				{
					error += Math.abs(((rgbA >>> shift) & 255) - ((rgbB >>> shift) & 255));
				}
			}
		}
		return error / (double)(a.getWidth() * a.getHeight() * 3);
	}


	@Test
	public void testTranscodeAllCompressionTypes() throws IOException
	{
		byte[] source = fixture();
		JPEGImageIO reader = new JPEGImageIO();
		JPEG original = reader.decode(source);
		BufferedImage expected = reader.read(source);
		for (CompressionType compression : CompressionType.values())
		{
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			new JPEGImageIO().setCompressionType(compression).transcode(source, out);
			byte[] encoded = out.toByteArray();
			JPEG decoded = reader.decode(encoded);
			assertTrue(Arrays.deepEquals(decoded.getCoefficients(), original.getCoefficients()), compression.toString());
			assertEquals(meanAbsoluteError(expected, reader.read(encoded)), 0.0, compression.toString());
			if (!compression.isArithmetic())
			{
				assertNotNull(ImageIO.read(new ByteArrayInputStream(encoded)), compression.toString());
			}
		}
	}


	@Test
	public void testWriteAndReadColor() throws IOException
	{
		BufferedImage source = image(BufferedImage.TYPE_INT_RGB);
		for (CompressionType compression : CompressionType.values())
		{
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			new JPEGImageIO().setQuality(100).setSubsampling(SubsamplingMode._444).setCompressionType(compression).write(source, out);
			BufferedImage decoded = new JPEGImageIO().read(out.toByteArray());
			assertTrue(meanAbsoluteError(source, decoded) < 3.0, compression.toString());
			if (!compression.isArithmetic())
			{
				BufferedImage independent = ImageIO.read(new ByteArrayInputStream(out.toByteArray()));
				assertTrue(meanAbsoluteError(source, independent) < 3.0, compression.toString());
			}
		}
	}


	@Test
	public void testSubsamplingModes() throws IOException
	{
		BufferedImage source = image(BufferedImage.TYPE_INT_RGB);
		for (SubsamplingMode mode : SubsamplingMode.values())
		{
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			new JPEGImageIO().setQuality(100).setSubsampling(mode).write(source, out);
			byte[] encoded = out.toByteArray();
			assertTrue(meanAbsoluteError(source, ImageIO.read(new ByteArrayInputStream(encoded))) < 5.0, mode.toString());
			assertTrue(meanAbsoluteError(source, new JPEGImageIO().read(encoded)) < 5.0, mode.toString());
		}
	}


	@Test
	public void testGrayscaleReadAndWrite() throws IOException
	{
		BufferedImage source = image(BufferedImage.TYPE_BYTE_GRAY);
		ByteArrayOutputStream independentBytes = new ByteArrayOutputStream();
		assertTrue(ImageIO.write(source, "JPEG", independentBytes));
		byte[] input = independentBytes.toByteArray();
		BufferedImage decoded = new JPEGImageIO().read(input);
		BufferedImage independent = ImageIO.read(new ByteArrayInputStream(input));
		assertTrue(meanAbsoluteError(independent, decoded) < 2.0);
		assertEquals(new JPEGImageIO().decode(input).getColorSpace().getName(), "GrayScale");

		for (CompressionType compression : CompressionType.values())
		{
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			new JPEGImageIO().setCompressionType(compression).setQuality(100).write(source, output);
			byte[] encoded = output.toByteArray();
			if (!compression.isArithmetic())
			{
				assertTrue(meanAbsoluteError(source, ImageIO.read(new ByteArrayInputStream(encoded))) < 3.0, compression.toString());
			}
			assertTrue(meanAbsoluteError(source, new JPEGImageIO().read(encoded)) < 3.0, compression.toString());
		}
	}


	@Test
	public void testReadInputsAndWriteOutputs() throws IOException
	{
		byte[] data = fixture();
		Path file = Files.createTempFile("jpeg-image-io-", ".jpg");
		try
		{
			Files.write(file, data);
			JPEGImageIO io = new JPEGImageIO();
			BufferedImage expected = io.read(data);
			assertEquals(meanAbsoluteError(expected, io.read(file.toFile())), 0.0);
			assertEquals(meanAbsoluteError(expected, io.read(file.toString())), 0.0);
			assertEquals(meanAbsoluteError(expected, io.read(file.toUri().toURL())), 0.0);
			assertEquals(meanAbsoluteError(expected, io.read(new ByteArrayInputStream(data))), 0.0);
			io.write(expected, file.toFile());
			assertNotNull(ImageIO.read(file.toFile()));
			io.write(expected, file.toString());
			assertNotNull(ImageIO.read(file.toFile()));
		}
		finally
		{
			Files.deleteIfExists(file);
		}
	}


	@Test
	public void testInvalidInputFailsExplicitly()
	{
		byte[][] invalid = {new byte[0], new byte[]{(byte)0xff, (byte)0xd8, (byte)0xff, (byte)0xd9}};
		for (byte[] bytes : invalid)
		{
			try
			{
				new JPEGImageIO().read(bytes);
				fail("Invalid JPEG must not return an image");
			}
			catch (JPEGImageIOException expected)
			{
				assertNotNull(expected.getCause());
			}
			try
			{
				new JPEGImageIO().decode(bytes);
				fail("Invalid JPEG must not return coefficients");
			}
			catch (JPEGImageIOException expected)
			{
				assertNotNull(expected.getCause());
			}
		}
	}


	@Test
	public void testTruncatedImageFails() throws IOException
	{
		byte[] source = fixture();
		byte[] truncated = Arrays.copyOf(source, source.length - 2);
		try
		{
			new JPEGImageIO().read(truncated);
			fail("A JPEG without an end marker must fail");
		}
		catch (JPEGImageIOException expected)
		{
			assertNotNull(expected.getCause());
		}
	}


	@Test
	public void testProgressiveRenderListener() throws IOException
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		new JPEGImageIO().setCompressionType(CompressionType.HuffmanProgressive).transcode(fixture(), out);
		AtomicInteger calls = new AtomicInteger();
		BufferedImage decoded = new JPEGImageIO().setRenderListener(calls::incrementAndGet).read(out.toByteArray());
		assertNotNull(decoded);
		assertTrue(calls.get() > 1, "Progressive scans should notify the listener");
	}


	@Test
	public void testRenderErrorsAreReported() throws IOException
	{
		try
		{
			new JPEGImageIO().setIDCT(FailingIDCT.class).read(fixture());
			fail("Render failures must not return a partial image");
		}
		catch (IllegalStateException expected)
		{
			assertEquals(expected.getMessage(), "JPEG rendering failed");
			assertEquals(expected.getCause().getMessage(), "IDCT failure");
		}
	}


	@Test
	public void testStreamsAreClosed() throws IOException
	{
		class Input extends ByteArrayInputStream
		{
			boolean closed;
			Input(byte[] data) { super(data); }
			@Override public void close() throws IOException { closed = true; super.close(); }
		}
		class Output extends ByteArrayOutputStream
		{
			boolean closed;
			@Override public void close() throws IOException { closed = true; super.close(); }
		}
		Input input = new Input(fixture());
		BufferedImage image = new JPEGImageIO().read(input);
		assertTrue(input.closed);
		Output output = new Output();
		new JPEGImageIO().write(image, output);
		assertTrue(output.closed);
		Input invalid = new Input(new byte[0]);
		try
		{
			new JPEGImageIO().read(invalid);
			fail("Invalid JPEG must fail");
		}
		catch (JPEGImageIOException expected)
		{
			assertTrue(invalid.closed);
		}
	}


	@Test
	public void testInvalidArguments()
	{
		try
		{
			new JPEGImageIO().read(new Object());
			fail("Unsupported input must fail");
		}
		catch (IllegalArgumentException expected)
		{
			assertTrue(expected.getMessage().contains("input"));
		}
		try
		{
			new JPEGImageIO().setQuality(Double.NaN);
			fail("NaN quality must fail");
		}
		catch (IllegalArgumentException expected)
		{
			assertTrue(expected.getMessage().contains("quality"));
		}
	}


	@Test
	public void testRightEdgePaddingUsesEachSourceRow() throws IOException
	{
		BufferedImage source = new BufferedImage(9, 8, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < 8; y++)
		{
			int value = (y & 1) == 0 ? 20 : 235;
			for (int x = 0; x < 9; x++)
			{
				source.setRGB(x, y, (value << 16) | (value << 8) | value);
			}
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		new JPEGImageIO().setQuality(90).setSubsampling(SubsamplingMode._444).write(source, out);
		BufferedImage result = ImageIO.read(new ByteArrayInputStream(out.toByteArray()));
		for (int y = 0; y < 8; y++)
		{
			assertTrue(Math.abs((result.getRGB(7, y) & 255) - (result.getRGB(8, y) & 255)) <= 2, "row " + y);
		}
	}


	@Test
	public void testColoredBinaryPaletteRemainsColor() throws IOException
	{
		IndexColorModel palette = new IndexColorModel(1, 2, new byte[]{(byte)255, 0}, new byte[]{0, (byte)255}, new byte[]{0, 0});
		BufferedImage source = new BufferedImage(16, 8, BufferedImage.TYPE_BYTE_BINARY, palette);
		for (int y = 0; y < 8; y++)
		{
			for (int x = 8; x < 16; x++) source.getRaster().setSample(x, y, 0, 1);
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		new JPEGImageIO().setQuality(100).setSubsampling(SubsamplingMode._444).write(source, out);
		byte[] encoded = out.toByteArray();
		assertEquals(new JPEGImageIO().decode(encoded).mSOFSegment.getComponents().length, 3);
		assertTrue(meanAbsoluteError(source, ImageIO.read(new ByteArrayInputStream(encoded))) < 3.0);
	}
}

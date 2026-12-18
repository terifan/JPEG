package org.terifan.imageio.jpeg.exif;

import examples.res.R;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.terifan.imageio.jpeg.APP1Segment;
import org.terifan.imageio.jpeg.encoder.JPEGBitOutputStream;
import static org.testng.Assert.*;
import org.testng.annotations.Test;


public class JPEGExifNGTest
{
	private static byte[] image() throws IOException
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(ImageIO.write(new BufferedImage(4, 3, BufferedImage.TYPE_INT_RGB), "JPEG", out));
		return out.toByteArray();
	}


	private static byte[] withApp1(byte[] jpeg, byte[] payload) throws IOException
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		DataOutputStream data = new DataOutputStream(out);
		data.write(jpeg, 0, 2);
		data.writeShort(0xffe1);
		data.writeShort(payload.length + 2);
		data.write(payload);
		data.write(jpeg, 2, jpeg.length - 2);
		return out.toByteArray();
	}


	private static byte[] exifPayload(byte[] tiff) throws IOException
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(new byte[]{'E', 'x', 'i', 'f', 0, 0});
		out.write(tiff);
		return out.toByteArray();
	}


	@Test
	public void testRepairInvalidEntriesPreservesOtherMetadata() throws IOException
	{
		for (boolean bigEndian : new boolean[]{true, false})
		{
			Exif exif = new Exif().setBigEndian(bigEndian);
			exif.add(new ExifEntry(ExifTag.valueOf("XResolution"), 72.0));
			exif.add(new ExifEntry(ExifTag.valueOf("YResolution"), 72.0));
			exif.add(new ExifEntry(ExifTag.valueOf("RatingNumber"), 3));
			exif.add(new ExifEntry(ExifTag.valueOf("DateTime"), "2020:06:12 16:58:42"));
			byte[] tiff = exif.encode();
			ByteBuffer buffer = ByteBuffer.wrap(tiff).order(bigEndian ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
			int ifd = buffer.getInt(4);
			int count = Short.toUnsignedInt(buffer.getShort(ifd));
			for (int i = 0; i < count; i++)
			{
				int entry = ifd + 2 + i * 12;
				int tag = Short.toUnsignedInt(buffer.getShort(entry));
				if (tag == 0x011a || tag == 0x011b) buffer.putInt(entry + 8, tiff.length + 20);
			}
			byte[] xmp = "http://ns.adobe.com/xap/1.0/\0metadata".getBytes(StandardCharsets.US_ASCII);
			byte[] original = withApp1(withApp1(image(), xmp), exifPayload(tiff));
			try
			{
				JPEGExif.extract(original);
				fail("Expected invalid offsets to fail");
			}
			catch (IOException expected)
			{
				assertNotNull(expected);
			}
			byte[] repaired = JPEGExif.repair(original);
			Exif result = JPEGExif.extract(repaired);
			assertEquals(result.get(ExifTag.valueOf("RatingNumber")).getValue(), 3);
			assertEquals(result.get(ExifTag.valueOf("DateTime")).getValue(), "2020:06:12 16:58:42");
			assertNull(result.get(ExifTag.valueOf("XResolution")));
			assertNull(result.get(ExifTag.valueOf("YResolution")));
			ByteBuffer repairedTiff = ByteBuffer.wrap(repaired, 12, repaired.length - 12).slice().order(bigEndian ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
			assertEquals(Short.toUnsignedInt(repairedTiff.getShort(repairedTiff.getInt(4))), 2);
			assertEquals(JPEGExif.replace(repaired, null), JPEGExif.replace(original, null));
			BufferedImage before = ImageIO.read(new ByteArrayInputStream(original));
			BufferedImage after = ImageIO.read(new ByteArrayInputStream(repaired));
			assertEquals(after.getRGB(0, 0), before.getRGB(0, 0));
			result.add(new ExifEntry(ExifTag.valueOf("RatingPercent"), 75));
			assertEquals(JPEGExif.extract(JPEGExif.replace(repaired, result.encode())).get(ExifTag.valueOf("RatingPercent")).getValue(), 75);
		}
	}


	@Test
	public void testRepairRemovesUnsupportedEntry() throws IOException
	{
		Exif exif = new Exif();
		exif.add(new ExifEntry(ExifTag.valueOf("RatingNumber"), 3));
		exif.add(new ExifEntry(ExifTag.valueOf("ImageNumber"), 8));
		byte[] tiff = exif.encode();
		ByteBuffer.wrap(tiff).order(ByteOrder.BIG_ENDIAN).putShort(22, (short)0x8825);
		Exif repaired = JPEGExif.extract(JPEGExif.repair(withApp1(image(), exifPayload(tiff))));
		assertEquals(repaired.get(ExifTag.valueOf("RatingNumber")).getValue(), 3);
		assertNull(repaired.get(ExifTag.valueOf("GpsOffset")));
	}


	@Test
	public void testRepairValidMissingAndUnrecoverableExif() throws IOException
	{
		byte[] image = image();
		byte[] added = JPEGExif.repair(image);
		assertNotNull(JPEGExif.extract(added));
		assertEquals(JPEGExif.replace(added, null), image);
		assertEquals(JPEGExif.repair(added), added);

		byte[] malformed = exifPayload(new byte[]{'M', 'M', 0, 42, 0, 0, 0, 127});
		Exif other = new Exif();
		other.add(new ExifEntry(ExifTag.valueOf("RatingNumber"), 5));
		byte[] otherSegment = exifPayload(other.encode());
		byte[] original = withApp1(withApp1(image, otherSegment), malformed);
		byte[] repaired = JPEGExif.repair(original);
		assertNotNull(JPEGExif.extract(repaired));
		assertEquals(repaired, withApp1(withApp1(image, otherSegment), exifPayload(new Exif().encode())));
	}


	@Test(expectedExceptions = IOException.class)
	public void testRepairRejectsMalformedJpeg() throws IOException
	{
		byte[] original = image();
		JPEGExif.repair(Arrays.copyOf(original, original.length - 2));
	}


	@Test
	public void testPreservesOtherApp1AndImage() throws IOException
	{
		byte[] original = withApp1(image(), "http://ns.adobe.com/xap/1.0/\0metadata".getBytes(StandardCharsets.US_ASCII));
		Exif exif = new Exif();
		exif.add(new ExifEntry(ExifTag.valueOf("RatingNumber"), 3));
		byte[] result = JPEGExif.replace(original, exif.encode());
		assertEquals(JPEGExif.replace(result, null), original);
		assertEquals(JPEGExif.extract(result).get(ExifTag.valueOf("RatingNumber")).getValue(), 3);
		assertNotNull(ImageIO.read(new ByteArrayInputStream(result)));
		assertEquals(JPEGExif.replace(JPEGExif.replace(result, exif.encode()), null), original);
	}


	@Test
	public void testExtractWithShortSkippingStream() throws IOException
	{
		Exif exif = new Exif();
		exif.add(new ExifEntry(ExifTag.valueOf("RatingNumber"), 4));
		byte[] jpeg = withApp1(JPEGExif.replace(image(), exif.encode()), new byte[]{1, 2, 3, 4, 5, 6, 7});
		FilterInputStream input = new FilterInputStream(new ByteArrayInputStream(jpeg))
		{
			@Override
			public long skip(long n)
			{
				return 0;
			}
		};
		assertEquals(JPEGExif.extract(input).get(ExifTag.valueOf("RatingNumber")).getValue(), 4);
	}


	@Test
	public void testApp1SizeBoundary() throws IOException
	{
		Exif exif = new Exif();
		exif.add(new ExifEntry(ExifTag.valueOf("UserComment"), new byte[65500]));
		byte[] tiff = Arrays.copyOf(exif.encode(), JPEGExif.MAX_TIFF_LENGTH);
		byte[] jpeg = JPEGExif.replace(image(), tiff);
		int marker = 2;
		while ((jpeg[marker + 1] & 255) == 0xe0)
		{
			marker += 2 + ((jpeg[marker + 2] & 255) << 8 | (jpeg[marker + 3] & 255));
		}
		assertEquals(jpeg[marker + 1] & 255, 0xe1);
		assertEquals((jpeg[marker + 2] & 255) << 8 | (jpeg[marker + 3] & 255), 65535);
		assertNotNull(ImageIO.read(new ByteArrayInputStream(jpeg)));
		try
		{
			JPEGExif.replace(image(), new byte[JPEGExif.MAX_TIFF_LENGTH + 1]);
			fail("Expected oversized EXIF to fail");
		}
		catch (IOException expected)
		{
			assertTrue(expected.getMessage().contains("size"));
		}
	}


	@Test
	public void testProgressiveAndArithmeticScanPreservation() throws IOException
	{
		Exif exif = new Exif();
		exif.add(new ExifEntry(ExifTag.valueOf("RatingNumber"), 3));
		for (String name : new String[]{"Swallowtail-huff-opt-prog.jpg", "Swallowtail-ari-prog.jpg"})
		{
			byte[] original = R.class.getResourceAsStream(name).readAllBytes();
			assertEquals(JPEGExif.replace(JPEGExif.replace(original, exif.encode()), null), JPEGExif.replace(original, null));
		}
	}


	@Test
	public void testTiffFieldsInBothByteOrders() throws IOException
	{
		for (boolean bigEndian : new boolean[]{true, false})
		{
			Exif exif = new Exif().setBigEndian(bigEndian);
			exif.add(new ExifEntry(ExifTag.valueOf("ImageNumber"), 42));
			exif.add(new ExifEntry(ExifTag.valueOf("XResolution"), 72.5));
			exif.add(new ExifEntry(ExifTag.valueOf("DateTime"), "2020:06:12 16:58:42"));
			exif.add(new ExifEntry(ExifTag.valueOf("UserComment"), new byte[]{1, 0, 2, 0, 3}));
			byte[] bytes = exif.encode();
			ByteBuffer b = ByteBuffer.wrap(bytes).order(bigEndian ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
			int ifd = b.getInt(4);
			int count = Short.toUnsignedInt(b.getShort(ifd));
			int previousTag = -1;
			for (int i = 0; i < count; i++)
			{
				int entry = ifd + 2 + 12 * i;
				int tag = Short.toUnsignedInt(b.getShort(entry));
				assertTrue(tag > previousTag);
				previousTag = tag;
				if (tag == 0x9211) assertEquals(b.getInt(entry + 4), 1);
				if (tag == 0x011a)
				{
					assertEquals(b.getInt(entry + 4), 1);
					int offset = b.getInt(entry + 8);
					assertEquals(b.getInt(offset), 145);
					assertEquals(b.getInt(offset + 4), 2);
				}
				if (tag == 0x0132) assertEquals(Short.toUnsignedInt(b.getShort(entry + 2)), 2);
				if (tag == 0x9286) assertEquals(b.getInt(entry + 4), 5);
			}
			Exif decoded = new Exif().decode(bytes);
			assertEquals(decoded.get(ExifTag.valueOf("XResolution")).getValue(), 72.5);
			assertEquals((byte[])decoded.get(ExifTag.valueOf("UserComment")).getValue(), new byte[]{1, 0, 2, 0, 3});
			assertEquals(decoded.get(ExifTag.valueOf("DateTime")).getValue(), "2020:06:12 16:58:42");
		}
	}


	@Test
	public void testApp1SegmentHeader() throws IOException
	{
		APP1Segment segment = new APP1Segment();
		segment.setExif(new Exif());
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		segment.encode(new JPEGBitOutputStream(out));
		byte[] bytes = out.toByteArray();
		assertEquals((bytes[0] & 255) << 8 | (bytes[1] & 255), bytes.length);
		assertEquals(Arrays.copyOfRange(bytes, 2, 8), new byte[]{'E', 'x', 'i', 'f', 0, 0});
		new Exif().decode(Arrays.copyOfRange(bytes, 8, bytes.length));
	}


	@Test
	public void testIfdPointersThumbnailAndExistingTagReplacement() throws IOException
	{
		ExifTable root = new ExifTable();
		root.set(new ExifEntry(ExifTag.valueOf("RatingNumber"), 3));
		ExifTable sub = new ExifTable();
		sub.set(new ExifEntry(ExifTag.valueOf("DateTimeOriginal"), "2020:06:12 16:58:42"));
		root.addTable(sub);
		ExifTable thumbnail = new ExifTable();
		byte[] thumb = image();
		thumbnail.setThumbData(thumb);
		Exif exif = new Exif().addTable(root).addTable(thumbnail);
		Exif decoded = new Exif().decode(exif.encode());
		assertEquals(decoded.getTable(0).getTable(0).get(ExifTag.valueOf("DateTimeOriginal")).getValue(), "2020:06:12 16:58:42");
		assertEquals(decoded.getThumbnailImage(0), thumb);
		assertFalse(decoded.add(new ExifEntry(ExifTag.valueOf("RatingNumber"), 5)));
		Exif rewritten = new Exif().decode(decoded.encode());
		assertEquals(rewritten.get(ExifTag.valueOf("RatingNumber")).getValue(), 5);
		assertNull(rewritten.getTable(1).get(ExifTag.valueOf("RatingNumber")));
		assertEquals(rewritten.getThumbnailImage(0), thumb);
	}


	@Test
	public void testOriginalRationalIsPreservedExactly() throws IOException
	{
		Exif exif = new Exif();
		exif.add(new ExifEntry(ExifTag.valueOf("XResolution"), 1.0));
		byte[] bytes = exif.encode();
		ByteBuffer source = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
		int offset = source.getInt(18);
		source.putInt(offset, 1);
		source.putInt(offset + 4, 3);
		byte[] rewritten = new Exif().decode(bytes).encode();
		ByteBuffer result = ByteBuffer.wrap(rewritten).order(ByteOrder.BIG_ENDIAN);
		int newOffset = result.getInt(18);
		assertEquals(result.getInt(newOffset), 1);
		assertEquals(result.getInt(newOffset + 4), 3);
	}


	@Test
	public void testOversizedApp1SegmentWritesNothing() throws IOException
	{
		Exif exif = new Exif();
		exif.add(new ExifEntry(ExifTag.valueOf("UserComment"), new byte[65510]));
		APP1Segment segment = new APP1Segment();
		segment.setExif(exif);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try
		{
			segment.encode(new JPEGBitOutputStream(out));
			fail("Expected oversized EXIF to fail");
		}
		catch (IOException expected)
		{
			assertEquals(out.size(), 0);
		}
	}


	@Test
	public void testRejectsMalformedAndUnsafeData() throws IOException
	{
		byte[] valid = image();
		for (byte[] jpeg : new byte[][]{{(byte)0xff, (byte)0xd8, (byte)0xff, (byte)0xe1, 0, 1}, {(byte)0xff, (byte)0xd8, (byte)0xff, (byte)0xe1, 0, 10, 1}, Arrays.copyOf(valid, valid.length - 2)})
		{
			try
			{
				JPEGExif.replace(jpeg, null);
				fail("Expected invalid JPEG to fail");
			}
			catch (IOException expected)
			{
				assertNotNull(expected);
			}
		}
		try
		{
			JPEGExif.replace(valid, new byte[]{1, 2, 3});
			fail("Expected invalid TIFF to fail");
		}
		catch (IOException expected)
		{
			assertNotNull(expected);
		}
		Exif exif = new Exif();
		exif.add(new ExifEntry(ExifTag.valueOf("GpsOffset"), 8));
		try
		{
			exif.encode();
			fail("GPS offsets cannot be safely relocated");
		}
		catch (IOException expected)
		{
			assertTrue(expected.getMessage().contains("offset-dependent"));
		}
		Exif safe = new Exif();
		safe.add(new ExifEntry(ExifTag.valueOf("ImageNumber"), 8));
		byte[] gps = safe.encode();
		ByteBuffer.wrap(gps).order(ByteOrder.BIG_ENDIAN).putShort(10, (short)0x8825);
		try
		{
			new Exif().decode(gps);
			fail("GPS IFDs cannot be safely relocated");
		}
		catch (IOException expected)
		{
			assertTrue(expected.getMessage().contains("offset-dependent"));
		}
		Exif failed = new Exif();
		try
		{
			failed.decode(new byte[]{'M', 'M', 0, 42, 0, 0, 0, 8, 0});
			fail("Expected truncated TIFF to fail");
		}
		catch (IOException expected)
		{
			try
			{
				failed.encode();
				fail("A partial decode must not be encoded");
			}
			catch (IOException expectedAgain)
			{
				assertTrue(expectedAgain.getMessage().contains("incomplete"));
			}
		}
	}


	@Test(expectedExceptions = IOException.class)
	public void testRejectsCyclicTables() throws IOException
	{
		ExifTable table = new ExifTable();
		table.addTable(table);
		new Exif().addTable(table).encode();
	}


	@Test(expectedExceptions = IOException.class)
	public void testRejectsExifAfterScan() throws IOException
	{
		byte[] jpeg = image();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		DataOutputStream data = new DataOutputStream(out);
		data.write(jpeg, 0, jpeg.length - 2);
		byte[] tiff = new Exif().encode();
		data.writeShort(0xffe1);
		data.writeShort(tiff.length + 8);
		data.write(new byte[]{'E', 'x', 'i', 'f', 0, 0});
		data.write(tiff);
		data.writeShort(0xffd9);
		JPEGExif.replace(out.toByteArray(), null);
	}


	@Test
	public void testAddingTags() throws IOException
	{
		byte[] data1 = R.class.getResourceAsStream("Swallowtail.jpg").readAllBytes();

		Exif exif1 = JPEGExif.extract(data1);

		exif1.add(new ExifEntry(ExifTag.valueOf("RatingNumber"), 3));
		exif1.add(new ExifEntry(ExifTag.valueOf("RatingPercent"), 75));
		exif1.add(new ExifEntry(ExifTag.valueOf("DateTime"), "2020:06:12 16:58:42"));

		byte[] data2 = JPEGExif.replace(data1, exif1.encode());

		BufferedImage image1 = ImageIO.read(new ByteArrayInputStream(data1));
		BufferedImage image2 = ImageIO.read(new ByteArrayInputStream(data2));

		for (int y = 0; y < image1.getHeight(); y++)
		{
			for (int x = 0; x < image1.getWidth(); x++)
			{
				assertEquals(image2.getRGB(x, y), image1.getRGB(x, y));
			}
		}

		Exif exif2 = JPEGExif.extract(data2);

		assertEquals(exif2.get(ExifTag.valueOf("RatingNumber")).getValue(), 3);
		assertEquals(exif2.get(ExifTag.valueOf("RatingPercent")).getValue(), 75);

		exif2.add(new ExifEntry(ExifTag.valueOf("RatingNumber"), 2));
		exif2.add(new ExifEntry(ExifTag.valueOf("RatingPercent"), 50));

		byte[] data3 = JPEGExif.replace(data2, exif2.encode());
		BufferedImage image3 = ImageIO.read(new ByteArrayInputStream(data3));

		for (int y = 0; y < image1.getHeight(); y++)
		{
			for (int x = 0; x < image1.getWidth(); x++)
			{
				assertEquals(image3.getRGB(x, y), image1.getRGB(x, y));
			}
		}

		Exif exif3 = JPEGExif.extract(data3);

		System.out.println(exif3.get(ExifTag.valueOf("RatingNumber")));
		System.out.println(exif3.get(ExifTag.valueOf("RatingPercent")));
		System.out.println(exif3.get(ExifTag.valueOf("DateTime")));

		assertEquals(exif3.get(ExifTag.valueOf("RatingNumber")).getValue(), 2);
		assertEquals(exif3.get(ExifTag.valueOf("RatingPercent")).getValue(), 50);
		assertEquals(exif3.get(ExifTag.valueOf("DateTime")).getValue(), "2020:06:12 16:58:42");
	}
}

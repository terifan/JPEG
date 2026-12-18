package org.terifan.imageio.jpeg.exif;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import org.terifan.imageio.jpeg.SegmentMarker;


public class JPEGExif
{
	private static final byte[] EXIF_HEADER =
	{
		'E', 'x', 'i', 'f', 0, 0
	};
	public static final int MAX_TIFF_LENGTH = 65535 - 2 - 6;


	private JPEGExif()
	{
	}


	/**
	 * Extracts EXIF from the JPEG header, or returns null if none is present. Unsupported or unsafe-to-rewrite EXIF structures cause an
	 * IOException.
	 */
	public static Exif extract(byte[] aImageData)
	{
		return extract(new ByteArrayInputStream(aImageData));
	}


	/**
	 * Extracts EXIF from the JPEG header, without reading the image body. Unsupported or unsafe-to-rewrite EXIF structures cause an
	 * IOException.
	 */
	public static Exif extract(InputStream aImageData)
	{
		try
		{
			byte[] data = readExifSegment(new DataInputStream(aImageData));
			return data == null ? null : new Exif().decode(Arrays.copyOfRange(data, EXIF_HEADER.length, data.length));
		}
		catch (Exception e)
		{
			throw new DataAccessException(e);
		}
	}


	private static byte[] readExifSegment(DataInputStream in) throws IOException
	{
		if (in.readUnsignedShort() != SegmentMarker.SOI.CODE)
		{
			throw new IOException("Not a JPEG file");
		}
		while (true)
		{
			int code = readMarker(in);
			if (code == SegmentMarker.EOI.CODE || code == SegmentMarker.SOS.CODE)
			{
				return null;
			}
			if (isStandalone(code))
			{
				continue;
			}
			int length = in.readUnsignedShort();
			if (length < 2)
			{
				throw new IOException("Invalid JPEG segment length");
			}
			byte[] data = new byte[length - 2];
			in.readFully(data);
			if (code == SegmentMarker.APP1.CODE && isExif(data, 0, data.length))
			{
				return data;
			}
		}
	}


	/**
	 * Repairs the first EXIF segment so that {@link #extract(byte[])} returns a usable directory. Invalid or unsupported entries are
	 * removed; if the TIFF structure cannot be recovered, an empty directory is used. Unsupported but otherwise valid entries, including
	 * GPS and maker notes, may be removed. If no EXIF is present, an empty directory is added. A valid EXIF segment is left unchanged.
	 * Other JPEG segments and the image data are preserved.
	 *
	 * @throws IOException if the JPEG marker structure cannot be safely processed
	 */
	public static byte[] repair(byte[] aImageData) throws IOException
	{
		// Validate the JPEG independently of the EXIF contents.
		replace(aImageData, null);
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(aImageData));
		byte[] segment = readExifSegment(in);
		if (segment == null)
		{
			return replace(aImageData, new Exif().encode());
		}
		int payloadOffset = aImageData.length - in.available() - segment.length;
		byte[] tiff = Arrays.copyOfRange(segment, EXIF_HEADER.length, segment.length);
		boolean modified = false;
		Exif decoded;
		while (true)
		{
			try
			{
				decoded = new Exif().decode(tiff);
				break;
			}
			catch (ExifTable.InvalidEntryException e)
			{
				int offset = e.getOffset();
				if (offset < 0 || offset > tiff.length - 12)
				{
					throw new IOException("Cannot safely repair EXIF entry", e);
				}
				boolean bigEndian = tiff[0] == 'M';
				int tag = bigEndian ? (tiff[offset] & 0xff) << 8 | (tiff[offset + 1] & 0xff) : (tiff[offset + 1] & 0xff) << 8 | (tiff[offset] & 0xff);
				if (tag == ExifTag.PADDING.code)
				{
					throw new IOException("Cannot safely repair EXIF entry", e);
				}
				tiff[offset] = (byte)(bigEndian ? ExifTag.PADDING.code >>> 8 : ExifTag.PADDING.code);
				tiff[offset + 1] = (byte)(bigEndian ? ExifTag.PADDING.code : ExifTag.PADDING.code >>> 8);
				modified = true;
			}
			catch (IOException e)
			{
				decoded = new Exif();
				modified = true;
				break;
			}
		}
		if (!modified)
		{
			return aImageData;
		}
		tiff = decoded.encode();
		ByteArrayOutputStream buffer = new ByteArrayOutputStream(aImageData.length);
		DataOutputStream out = new DataOutputStream(buffer);
		out.write(aImageData, 0, payloadOffset - 2);
		out.writeShort(tiff.length + EXIF_HEADER.length + 2);
		out.write(EXIF_HEADER);
		out.write(tiff);
		int end = payloadOffset + segment.length;
		out.write(aImageData, end, aImageData.length - end);
		return buffer.toByteArray();
	}


	/**
	 * Replaces EXIF in a JPEG while retaining other APP1 segments and image data. The EXIF argument is a TIFF payload, or null to remove
	 * EXIF. The JPEG marker structure is checked, but its compressed pixels are not decoded.
	 *
	 * @throws IOException if the JPEG or TIFF is malformed, the EXIF payload cannot be safely rewritten, or it does not fit in APP1
	 */
	public static byte[] replace(byte[] aImageData, byte[] aExifData) throws IOException
	{
		if (aExifData != null && aExifData.length > MAX_TIFF_LENGTH)
		{
			throw new IOException("EXIF data exceeds the JPEG APP1 size limit");
		}
		if (aExifData != null && aExifData.length == 0)
		{
			throw new IOException("Empty EXIF payload");
		}
		if (aExifData != null)
		{
			new Exif().decode(aExifData);
		}
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(aImageData));
		ByteArrayOutputStream buffer = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(buffer);
		if (in.readUnsignedShort() != SegmentMarker.SOI.CODE)
		{
			throw new IOException("Not a JPEG file");
		}
		out.writeShort(SegmentMarker.SOI.CODE);

		boolean inserted = false;
		while (true)
		{
			int start = aImageData.length - in.available();
			int code = readMarker(in);
			if (!inserted && code != SegmentMarker.APP0.CODE)
			{
				if (aExifData != null)
				{
					out.writeShort(SegmentMarker.APP1.CODE);
					out.writeShort(aExifData.length + 2 + EXIF_HEADER.length);
					out.write(EXIF_HEADER);
					out.write(aExifData);
				}
				inserted = true;
			}
			if (code == SegmentMarker.EOI.CODE)
			{
				throw new IOException("JPEG contains no image scan");
			}
			if (isStandalone(code))
			{
				out.write(aImageData, start, aImageData.length - in.available() - start);
				continue;
			}
			int length = in.readUnsignedShort();
			if (length < 2 || length - 2 > in.available())
			{
				throw new IOException("Invalid or truncated JPEG segment");
			}
			int dataOffset = aImageData.length - in.available();
			if (code == SegmentMarker.SOS.CODE)
			{
				validateScanSegments(aImageData, start);
				out.write(aImageData, start, aImageData.length - start);
				break;
			}
			if (code != SegmentMarker.APP1.CODE || !isExif(aImageData, dataOffset, length - 2))
			{
				out.write(aImageData, start, dataOffset - start + length - 2);
			}
			in.skipNBytes(length - 2);
		}
		return buffer.toByteArray();
	}


	private static boolean isExif(byte[] aData, int aOffset, int aLength)
	{
		return aLength >= EXIF_HEADER.length && Arrays.equals(aData, aOffset, aOffset + EXIF_HEADER.length, EXIF_HEADER, 0, EXIF_HEADER.length);
	}


	private static int readMarker(DataInputStream aIn) throws IOException
	{
		if (aIn.readUnsignedByte() != 0xff)
		{
			throw new IOException("Invalid JPEG marker");
		}
		int value;
		do
		{
			value = aIn.readUnsignedByte();
		}
		while (value == 0xff);
		if (value == 0)
		{
			throw new IOException("Invalid JPEG marker");
		}
		return 0xff00 | value;
	}


	private static boolean isStandalone(int aMarker)
	{
		return aMarker == 0xff01 || aMarker >= 0xffd0 && aMarker <= 0xffd7;
	}


	private static void validateScanSegments(byte[] aData, int aOffset) throws IOException
	{
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(aData, aOffset, aData.length - aOffset));
		boolean inScan = false;
		while (true)
		{
			int code;
			if (inScan)
			{
				int value;
				do
				{
					while (in.readUnsignedByte() != 0xff)
					{
					}
					do
					{
						value = in.readUnsignedByte();
					}
					while (value == 0xff);
				}
				while (value == 0 || value >= 0xd0 && value <= 0xd7);
				code = 0xff00 | value;
			}
			else
			{
				code = readMarker(in);
			}
			if (code == SegmentMarker.EOI.CODE)
			{
				return;
			}
			if (code == SegmentMarker.SOI.CODE)
			{
				throw new IOException("Unexpected JPEG SOI marker");
			}
			if (isStandalone(code))
			{
				continue;
			}
			int length = in.readUnsignedShort();
			if (length < 2 || length - 2 > in.available())
			{
				throw new IOException("Invalid or truncated JPEG scan segment");
			}
			if (code == SegmentMarker.APP1.CODE && isExif(aData, aData.length - in.available(), length - 2))
			{
				throw new IOException("EXIF segment after the first JPEG scan cannot be safely replaced");
			}
			in.skipNBytes(length - 2);
			inScan = code == SegmentMarker.SOS.CODE || inScan && code == 0xffdc;
		}
	}
}

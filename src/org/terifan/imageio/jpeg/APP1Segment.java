package org.terifan.imageio.jpeg;

import java.io.IOException;
import java.util.Arrays;
import org.terifan.imageio.jpeg.decoder.JPEGBitInputStream;
import org.terifan.imageio.jpeg.encoder.JPEGBitOutputStream;
import org.terifan.imageio.jpeg.exif.Exif;
import org.terifan.imageio.jpeg.exif.JPEGExif;


public class APP1Segment extends Segment
{
	private Exif mExif;


	public APP1Segment()
	{
	}


	public Exif getExif()
	{
		return mExif;
	}


	public void setExif(Exif aExif)
	{
		mExif = aExif;
	}


	public APP1Segment decode(JPEGBitInputStream aBitStream) throws IOException
	{
		int length = aBitStream.readInt16() - 2;
		if (length < 0)
		{
			throw new IOException("Invalid APP1 segment length");
		}
		byte[] data = new byte[length];
		for (int i = 0; i < length; i++)
		{
			int value = aBitStream.readInt8();
			if (value < 0)
			{
				throw new IOException("Truncated APP1 segment");
			}
			data[i] = (byte)value;
		}
		byte[] header =
		{
			'E', 'x', 'i', 'f', 0, 0
		};
		if (length >= header.length && Arrays.equals(data, 0, header.length, header, 0, header.length))
		{
			mExif = new Exif().decode(Arrays.copyOfRange(data, header.length, length));
		}

		return this;
	}


	public APP1Segment encode(JPEGBitOutputStream aBitStream) throws IOException
	{
		if (mExif != null)
		{
			byte[] data = mExif.encode();

			if (data.length > JPEGExif.MAX_TIFF_LENGTH)
			{
				throw new IOException("EXIF data exceeds the JPEG APP1 size limit");
			}
			aBitStream.writeInt16(2 + 6 + data.length);
			aBitStream.writeString("Exif");
			aBitStream.writeInt8(0);
			aBitStream.write(data);
		}

		return this;
	}


	@Override
	public APP1Segment print(JPEG aJPEG, Log aLog) throws IOException
	{
		if (mExif != null)
		{
			aLog.println("APP1 segment");
			aLog.println("  EXIF");

			if (aLog.isDetailed())
			{
				mExif.print("    ", aLog);
			}
		}

		return this;
	}
}

package org.terifan.imageio.jpeg;

import java.io.IOException;
import org.terifan.imageio.jpeg.decoder.JPEGBitInputStream;
import org.terifan.imageio.jpeg.encoder.JPEGBitOutputStream;


public class APP14Segment extends Segment
{
	private int mVersion;
	private int mFlags0;
	private int mFlags1;
	private int mTransform;
	private boolean mAdobe;


	public APP14Segment()
	{
	}


	public int getTransform()
	{
		return mTransform;
	}


	/** @return whether the decoded segment has an Adobe identifier */
	public boolean isAdobe()
	{
		return mAdobe;
	}


	public APP14Segment decode(JPEGBitInputStream aBitStream) throws IOException
	{
		int offset = aBitStream.getStreamOffset();
		int length = aBitStream.readInt16();
		if (length < 2)
		{
			throw new IOException("Invalid APP14 segment length");
		}
		mAdobe = false;
		if (length < 7)
		{
			aBitStream.skipBytes(length - 2);
			return this;
		}
		byte[] identifier = new byte[5];
		for (int i = 0; i < identifier.length; i++)
		{
			int value = aBitStream.readInt8();
			if (value < 0) throw new IOException("Truncated APP14 segment");
			identifier[i] = (byte)value;
		}
		mAdobe = java.util.Arrays.equals(identifier, new byte[]{'A', 'd', 'o', 'b', 'e'});
		if (mAdobe)
		{
			if (length < 14) throw new IOException("Truncated Adobe APP14 segment");
			mVersion = aBitStream.readInt16();
			mFlags0 = aBitStream.readInt16();
			mFlags1 = aBitStream.readInt16();
			mTransform = aBitStream.readInt8();
			if (mVersion < 0 || mFlags0 < 0 || mFlags1 < 0 || mTransform < 0)
				throw new IOException("Truncated Adobe APP14 segment");
		}

		int remaining = offset + length - aBitStream.getStreamOffset();

		if (remaining < 0)
		{
			throw new IOException("Expected offset " + (offset + length) + ", actual " + aBitStream.getStreamOffset());
		}
		else if (remaining > 0)
		{
			aBitStream.skipBytes(remaining);
		}

		return this;
	}


	/**
	 * Writes the Adobe APP14 marker, including its color transform.
	 *
	 * @param aBitStream destination stream
	 * @return this segment
	 * @throws IOException if the segment cannot be written
	 */
	public APP14Segment encode(JPEGBitOutputStream aBitStream) throws IOException
	{
		aBitStream.writeInt16(SegmentMarker.APP14.CODE);
		aBitStream.writeInt16(14);
		aBitStream.write(new byte[]{'A', 'd', 'o', 'b', 'e'});
		aBitStream.writeInt16(mVersion);
		aBitStream.writeInt16(mFlags0);
		aBitStream.writeInt16(mFlags1);
		aBitStream.writeInt8(mTransform);
		return this;
	}


	@Override
	public APP14Segment print(JPEG aJPEG, Log aLog) throws IOException
	{
		aLog.println("APP14 segment");
		aLog.println(mAdobe ? "  Adobe" : "  Unrecognized APP14 identifier");
//		aLog.println("  Color space %d", aJPEG.mColorSpace);

		return this;
	}
}

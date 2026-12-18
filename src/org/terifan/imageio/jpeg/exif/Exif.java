package org.terifan.imageio.jpeg.exif;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import org.terifan.imageio.jpeg.Log;


/**
 * TIFF-based EXIF metadata. Decoding and encoding fail rather than discard fields whose structure or offsets cannot be safely rewritten.
 * This includes GPS and interoperability IFDs, maker notes, unknown tags, and unsupported field arrays.
 */
public class Exif
{
	protected ArrayList<ExifTable> mTables;
	protected boolean mBigEndian;
	private boolean mDecodeComplete = true;


	public Exif()
	{
		mTables = new ArrayList<>();
		mBigEndian = true;
	}


	public Exif setBigEndian(boolean aBigEndian)
	{
		mBigEndian = aBigEndian;
		return this;
	}


	public boolean isBigEndian()
	{
		return mBigEndian;
	}


	public Exif addTable(ExifTable aTable)
	{
		mTables.add(aTable);
		return this;
	}


	public Exif removeTable(ExifTable aTable)
	{
		mTables.remove(aTable);
		return this;
	}


	public ExifTable getTable(int aTableIndex)
	{
		return mTables.get(aTableIndex);
	}


	public int getTableCount()
	{
		return mTables.size();
	}


	public Exif decode(byte[] aExifData) throws IOException
	{
		mDecodeComplete = false;
		mTables.clear();
		Reader reader = new Reader(aExifData);

		try
		{
			switch (reader.readInt16())
			{
				case 0x4d4d: // "MM"
					mBigEndian = true;
					break;
				case 0x4949: // "II"
					mBigEndian = false;
					break;
				default:
					throw new IOException("Bad TIFF encoding header");
			}

			reader.setBigEndian(mBigEndian);

			if (reader.readInt16() != 0x002a)
			{
				throw new IOException("Bad TIFF encoding header");
			}

			int firstIFD = reader.readInt32();
			if (firstIFD < 8)
			{
				throw new IOException("Invalid first EXIF IFD offset");
			}
			reader.position(firstIFD);
			HashSet<Integer> visited = new HashSet<>();

			for (;;)
			{
				if (!visited.add(reader.position()))
				{
					throw new IOException("Cyclic EXIF IFD chain");
				}
				ExifTable table = new ExifTable();

				mTables.add(table);

				table.read(aExifData, reader);
				int nextIFD = reader.readInt32();
				if (nextIFD == 0)
				{
					break;
				}
				reader.position(nextIFD);
			}
		}
		catch (DataAccessException e)
		{
			mTables.clear();
			throw new IOException("Invalid or overlapping EXIF data", e);
		}
		mDecodeComplete = true;
		return this;
	}


	public byte[] encode() throws IOException
	{
		if (!mDecodeComplete)
		{
			throw new IOException("Cannot encode an incomplete EXIF decode");
		}
		if (mTables.isEmpty())
		{
			mTables.add(new ExifTable());
		}
		Writer writer = new Writer();
		writer.setBigEndian(mBigEndian);

		writer.write(new byte[8]); // placeholder for header

		ArrayList<Integer> pointerOffsets = new ArrayList<>();

		pointerOffsets.add(4);
		Set<ExifTable> visited = Collections.newSetFromMap(new IdentityHashMap<>());

		for (ExifTable table : mTables)
		{
			writer.position(writer.size());
			if ((writer.position() & 1) != 0)
			{
				writer.writeInt8(0);
			}
			table.write(writer, visited, 0);
			pointerOffsets.add(table.getNextPointerOffset());
		}

		// write header
		writer.position(0);
		writer.writeInt16(writer.isBigEndian() ? 0x4d4d : 0x4949);
		writer.writeInt16(0x002a);

		for (int i = 0; i < mTables.size(); i++)
		{
			writer.position(pointerOffsets.get(i));
			writer.writeInt32(mTables.get(i).mContentOffset);
		}

		return writer.toByteArray();
	}


	public void print(String aIndent, Log aLog)
	{
		for (ExifTable table : mTables)
		{
			table.print(aLog, aIndent);
		}
	}


	public ExifTable getThumbnailTable(int aIndex)
	{
		for (ExifTable table : mTables)
		{
			if (table.getThumbData() != null && aIndex-- == 0)
			{
				return table;
			}
		}
		return null;
	}


	public byte[] getThumbnailImage(int aIndex)
	{
		for (ExifTable table : mTables)
		{
			if (table.getThumbData() != null && aIndex-- == 0)
			{
				return table.getThumbData();
			}
		}
		return null;
	}


	public boolean add(ExifEntry aExifEntry)
	{
		if (mTables.isEmpty())
		{
			ExifTable table = new ExifTable();
			addTable(table);
			table.set(aExifEntry);
			return true;
		}

		boolean found = false;
		for (ExifTable table : mTables)
		{
			ExifEntry entry = table.get(aExifEntry.getTag());
			if (entry != null)
			{
				table.set(aExifEntry);
				found = true;
			}
		}
		if (!found)
		{
			mTables.get(0).set(aExifEntry);
		}
		return !found;
	}


	public ExifEntry get(ExifTag aTag)
	{
		for (ExifTable table : mTables)
		{
			ExifEntry entry = table.get(aTag);
			if (entry != null)
			{
				return entry;
			}
		}
		return null;
	}


	@Override
	public String toString()
	{
		return mTables.toString();
	}
}

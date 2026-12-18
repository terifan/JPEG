package org.terifan.imageio.jpeg.exif;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Set;
import org.terifan.imageio.jpeg.Log;


/**
 *
 * 16 entry count for each entry { 16 tag 16 format 32 length 32 value } 32 next pointer ?? entry data
 *
 */
public class ExifTable
{
	static class InvalidEntryException extends IOException
	{
		private final int mOffset;


		InvalidEntryException(int aOffset, Exception aCause)
		{
			super("Invalid EXIF entry at offset " + aOffset + ": " + aCause.getMessage(), aCause);
			mOffset = aOffset;
		}


		int getOffset()
		{
			return mOffset;
		}
	}

	private final static boolean VERBOSE = false;

	private ArrayList<ExifEntry> mEntries;
	private ArrayList<ExifTable> mTables;
	private int mNextPointerOffset;
	private byte[] mThumbData;

	int mContentOffset;
	int mContentLength;


	public ExifTable()
	{
		mTables = new ArrayList<>();
		mEntries = new ArrayList<>();
	}


	public ExifTable getTable(int aIndex)
	{
		return mTables.get(aIndex);
	}


	public void removeTable(int aIndex)
	{
		mTables.remove(aIndex);
	}


	public void addTable(ExifTable aTable)
	{
		mTables.add(aTable);
	}


	public ExifEntry get(ExifTag aTag)
	{
		for (ExifEntry entry : mEntries)
		{
			if (entry.getTag().equals(aTag))
			{
				return entry;
			}
		}

		return null;
	}


	public ExifTable set(ExifEntry aEntry)
	{
		for (ExifEntry entry : mEntries)
		{
			if (entry.getTag().equals(aEntry.getTag()))
			{
				mEntries.remove(entry);
				break;
			}
		}
		mEntries.add(aEntry);
		return this;
	}


	public <T> T value(ExifTag aTag, Class<T> aType)
	{
		for (ExifEntry entry : mEntries)
		{
			if (entry.getTag().equals(aTag))
			{
				return (T)entry.getValue();
			}
		}

		return null;
	}


	public String value(ExifTag aTag)
	{
		for (ExifEntry entry : mEntries)
		{
			if (entry.getTag().equals(aTag))
			{
				return entry.getValue().toString();
			}
		}

		return null;
	}


	public byte[] getThumbData()
	{
		return mThumbData;
	}


	public void setThumbData(byte[] aThumbData)
	{
		mThumbData = aThumbData;
	}


	@Override
	public String toString()
	{
		return mEntries.toString();
	}


	void read(byte[] aExifData, Reader aReader) throws IOException
	{
		read(aExifData, aReader, 0);
	}


	private void read(byte[] aExifData, Reader aReader, int aDepth) throws IOException
	{
		if (aDepth > 64)
		{
			throw new IOException("EXIF IFD nesting is too deep");
		}
		int entryCount = aReader.readInt16();
		if ((long)entryCount * 12 + 4 > aReader.capacity() - aReader.position())
		{
			throw new IOException("Truncated EXIF IFD");
		}

		if (VERBOSE)
		{
			System.out.println("Entry count: " + entryCount);
		}

		int startOffset = aReader.position();

		for (int entryIndex = 0; entryIndex < entryCount; entryIndex++)
		{
			try
			{
				int code = aReader.readInt16();
				int formatIndex = aReader.readInt16();
				int length = aReader.readInt32();
				int value = aReader.readInt32();

				if (get(ExifTag.valueOf(code, ExifFormat.UNKNOWN)) != null)
				{
					throw new IOException("Duplicate EXIF tag " + Integer.toHexString(code));
				}
				if (code == ExifTag.PADDING.code) // ignore padding
				{
					if (VERBOSE)
					{
						System.out.println("PADDING");
					}
					continue;
				}

				readEntry(formatIndex, length, value, aReader, code, startOffset, entryIndex, aExifData, aDepth);
			}
			catch (InvalidEntryException e)
			{
				throw e;
			}
			catch (IOException | DataAccessException e)
			{
				throw new InvalidEntryException(startOffset + entryIndex * 12, e);
			}
			aReader.position(startOffset + (entryIndex + 1) * 12);
		}
		if ((get(ExifTag.valueOf("ThumbJpegIFOffset")) != null || get(ExifTag.valueOf("ThumbJpegIFByteCount")) != null) && mThumbData == null)
		{
			throw new IOException("Incomplete EXIF thumbnail");
		}
	}


	private void readEntry(int aFormatIndex, int aLength, int aValue, Reader aReader, int aTag, int aStartOffset, int aEntryIndex, byte[] aExifData, int aDepth) throws IOException
	{
		Object output = null;
		int rationalNumerator = 0;
		int rationalDenominator = 0;

		if (aFormatIndex <= 0 || aFormatIndex >= ExifFormat.values().length || aLength < 0)
		{
			throw new IOException("Invalid EXIF field type or count for tag " + Integer.toHexString(aTag));
		}
		if (aTag == 0x8825 || aTag == 0xa005 || aTag == 0x927c || aTag == 0x0111 || aTag == 0x0117 || aTag == 0x014a)
		{
			throw new IOException("Cannot safely rewrite EXIF with offset-dependent tag " + Integer.toHexString(aTag));
		}
		ExifFormat format = ExifFormat.values()[aFormatIndex];
		if ((aTag == 0x8769 || aTag == 0x0201 || aTag == 0x0202) && (format != ExifFormat.ULONG || aLength != 1))
		{
			throw new IOException("Invalid EXIF offset field " + Integer.toHexString(aTag));
		}
		if (ExifTag.valueOf(aTag, format).name.startsWith("Unknown"))
		{
			throw new IOException("Cannot safely rewrite unknown EXIF tag " + Integer.toHexString(aTag));
		}

		switch (format)
		{
			case UBYTE:
			{
				byte[] bytes = aLength <= 4 ? toBuffer(aValue, aLength, aReader.isBigEndian()) : readBuffer(aReader, aValue, aLength);
				if (aTag >= 0x9c9b && aTag <= 0x9c9f)
				{
					if ((bytes.length & 1) != 0)
					{
						throw new IOException("Invalid UTF-16 EXIF field");
					}
					String value = StandardCharsets.UTF_16LE.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
					if (!value.endsWith("\0") || value.substring(0, value.length() - 1).indexOf('\0') >= 0)
					{
						throw new IOException("Invalid UTF-16 EXIF field terminator");
					}
					output = value.substring(0, value.length() - 1);
				}
				else
				{
					output = bytes;
				}
				break;
			}
			case ASCII:
				byte[] ascii = aLength <= 4 ? toBuffer(aValue, aLength, aReader.isBigEndian()) : readBuffer(aReader, aValue, aLength);
				if (ascii.length == 0 || ascii[ascii.length - 1] != 0)
				{
					throw new IOException("Unterminated EXIF ASCII field");
				}
				for (int i = 0; i < ascii.length - 1; i++)
				{
					if (ascii[i] <= 0)
					{
						throw new IOException("Unsupported EXIF ASCII field");
					}
				}
				output = new String(ascii, 0, ascii.length - 1, StandardCharsets.US_ASCII);
				break;
			case USHORT:
				if (aLength != 1)
				{
					throw new IOException("Unsupported EXIF SHORT array");
				}
				output = aReader.isBigEndian() ? aValue >>> 16 : aValue & 0xffff;
				break;
			case ULONG:
				if (aLength != 1)
				{
					throw new IOException("Unsupported EXIF LONG array");
				}
				output = aValue;
				break;
			case URATIONAL:
			case RATIONAL:
				if (aLength != 1)
				{
					throw new IOException("Unsupported EXIF RATIONAL array");
				}
				aReader.position(aValue);
				int numerator = aReader.readInt32();
				int denominator = aReader.readInt32();
				rationalNumerator = numerator;
				rationalDenominator = denominator;
				long n = format == ExifFormat.URATIONAL ? Integer.toUnsignedLong(numerator) : numerator;
				long d = format == ExifFormat.URATIONAL ? Integer.toUnsignedLong(denominator) : denominator;
				if (d == 0)
				{
					throw new IOException("Invalid EXIF rational denominator");
				}
				output = n / (double)d;
				break;
			case UNDEFINED:
				byte[] b = null;
				if (aLength <= 4)
				{
					b = toBuffer(aValue, aLength, aReader.isBigEndian());
				}
				else
				{
					b = readBuffer(aReader, aValue, aLength);
				}
				output = b;
				break;
			default:
				throw new IOException("Unsupported EXIF field type " + format);
		}

		if (VERBOSE)
		{
			System.out.printf("%4d %4d %04X %4d %4d %30s [%11s] = %s%n", aStartOffset + 12 * aEntryIndex, aReader.capacity(), aTag, aFormatIndex, aLength, aTag, aValue, output);
		}

		if (output != null)
		{
			ExifEntry entry = new ExifEntry(ExifTag.valueOf(aTag, format), output);
			if (format == ExifFormat.RATIONAL || format == ExifFormat.URATIONAL)
			{
				entry.setOriginalRational(rationalNumerator, rationalDenominator);
			}
			set(entry);

			if (aTag == ExifTag.valueOf("ExifOffset").code)
			{
				aReader.position(((Number)output).intValue());

				ExifTable table = new ExifTable();
				table.read(aExifData, aReader, aDepth + 1);
				if (aReader.readInt32() != 0)
				{
					throw new IOException("Unsupported EXIF sub-IFD chain");
				}
				mTables.add(table);
			}

			if (aTag == ExifTag.valueOf("ThumbJpegIFOffset").code || aTag == ExifTag.valueOf("ThumbJpegIFByteCount").code)
			{
				ExifEntry ofsEntry = get(ExifTag.valueOf("ThumbJpegIFOffset"));
				ExifEntry lenEntry = get(ExifTag.valueOf("ThumbJpegIFByteCount"));

				if (ofsEntry != null && lenEntry != null)
				{
					if (ofsEntry.getValue() instanceof byte[] v)
					{
						mThumbData = v;
					}
					else
					{
						int len = ((Number)lenEntry.getValue()).intValue();
						int ofs = ((Number)ofsEntry.getValue()).intValue();

						if (len > 0 && ofs >= 0 && len <= aReader.capacity() - ofs)
						{
							mThumbData = new byte[len];

							aReader.position(ofs);
							aReader.read(mThumbData);
						}
						else
						{
							throw new IOException("Invalid EXIF thumbnail range");
						}
					}
				}
			}
		}
	}


	void write(Writer aWriter, Set<ExifTable> aVisited, int aDepth) throws IOException
	{
		if (aDepth > 64 || !aVisited.add(this))
		{
			throw new IOException("Cyclic, shared, or excessively nested EXIF IFD");
		}
		for (ExifEntry entry : mEntries)
		{
			int code = entry.getTag().code;
			if (code == 0x8825 || code == 0xa005 || code == 0x927c || code == 0x0111 || code == 0x0117 || code == 0x014a)
			{
				throw new IOException("Cannot safely rewrite EXIF with offset-dependent tag " + Integer.toHexString(code));
			}
			if (entry.getTag().name.startsWith("Unknown"))
			{
				throw new IOException("Cannot safely rewrite unknown EXIF tag " + Integer.toHexString(code));
			}
			if (code == 0x8769 && mTables.isEmpty() || (code == 0x0201 || code == 0x0202) && mThumbData == null)
			{
				throw new IOException("EXIF offset has no associated data");
			}
		}
		if (mEntries.size() + mTables.size() > 65535 || mTables.size() > 1)
		{
			throw new IOException("Unsupported EXIF IFD structure");
		}
		for (int i = mEntries.size(); --i >= 0;)
		{
			int code = mEntries.get(i).getTag().code;
			if (code == ExifTag.valueOf("ExifOffset").code || code == ExifTag.valueOf("ThumbJpegIFOffset").code || code == ExifTag.valueOf("ThumbJpegIFByteCount").code)
			{
				mEntries.remove(i);
			}
		}

		ExifEntry thumbOffsetEntry = null;

		if (mThumbData != null)
		{
			thumbOffsetEntry = new ExifEntry(ExifTag.valueOf("ThumbJpegIFOffset"), 0);
			mEntries.add(new ExifEntry(ExifTag.valueOf("ThumbJpegIFByteCount"), mThumbData.length));
			mEntries.add(thumbOffsetEntry);
		}
		ArrayList<ExifEntry> entries = new ArrayList<>(mEntries);
		ExifEntry tablePointer = mTables.isEmpty() ? null : new ExifEntry(ExifTag.valueOf("ExifOffset"), 0);
		if (tablePointer != null)
		{
			entries.add(tablePointer);
		}
		entries.sort(Comparator.comparingInt(entry -> entry.getTag().code));

		mContentOffset = aWriter.position();

		int dataOffset = aWriter.position() + 2 + (mEntries.size() + mTables.size()) * 12 + 4;

		if (VERBOSE)
		{
			System.out.println("table (" + mEntries.size() + " + " + mTables.size() + ") " + aWriter.position() + " " + dataOffset);
		}

		Writer dataOutput = new Writer();

		aWriter.writeInt16(mEntries.size() + mTables.size());

		int thumbnailRecordOffset = -1;
		int tablePointerOffset = -1;

		for (ExifEntry entry : entries)
		{
			if (entry == thumbOffsetEntry)
			{
				thumbnailRecordOffset = aWriter.position();
			}
			if (entry == tablePointer)
			{
				tablePointerOffset = aWriter.position();
			}

			if (VERBOSE)
			{
				System.out.println("\t" + entry);
			}

			aWriter.writeInt16(entry.getTag().code);
			aWriter.writeInt16(entry.getTag().format.ordinal());

			switch (entry.getTag().format)
			{
				case ULONG:
				{
					aWriter.writeInt32(1);
					aWriter.writeInt32((Integer)entry.getValue());
					break;
				}
				case USHORT:
				{
					if (!(entry.getValue() instanceof Integer) || (Integer)entry.getValue() < 0 || (Integer)entry.getValue() > 65535)
					{
						throw new IOException("EXIF SHORT value out of range");
					}
					aWriter.writeInt32(1);
					aWriter.writeInt32(aWriter.isBigEndian() ? ((Integer)entry.getValue() << 16) : ((Integer)entry.getValue()));
					break;
				}
				case UBYTE:
				{
					byte[] chunk;
					if (entry.getValue() instanceof byte[] v)
					{
						chunk = v;
					}
					else if (entry.getTag().code >= 0x9c9b && entry.getTag().code <= 0x9c9f)
					{
						chunk = (entry.getValue().toString() + "\0").getBytes(StandardCharsets.UTF_16LE);
					}
					else
					{
						throw new IOException("EXIF BYTE value must be a byte array");
					}
					writeBytes(aWriter, dataOutput, dataOffset, chunk);
					break;
				}
				case RATIONAL:
				case URATIONAL:
				{
					double value = ((Number)entry.getValue()).doubleValue();
					if (!Double.isFinite(value))
					{
						throw new IOException("Invalid EXIF rational");
					}
					int numerator;
					int denominator;
					if (entry.hasOriginalRational())
					{
						numerator = entry.getNumerator();
						denominator = entry.getDenominator();
					}
					else
					{
						BigDecimal decimal = BigDecimal.valueOf(value).stripTrailingZeros();
						BigInteger n = decimal.unscaledValue();
						BigInteger d = BigInteger.ONE;
						if (decimal.scale() > 0)
						{
							d = BigInteger.TEN.pow(decimal.scale());
						}
						else
						{
							n = n.multiply(BigInteger.TEN.pow(-decimal.scale()));
						}
						BigInteger gcd = n.gcd(d);
						n = n.divide(gcd);
						d = d.divide(gcd);
						boolean unsigned = entry.getTag().format == ExifFormat.URATIONAL;
						if (n.bitLength() > (unsigned ? 32 : 31) || d.bitLength() > (unsigned ? 32 : 31) || unsigned && n.signum() < 0)
						{
							throw new IOException("EXIF rational cannot be represented exactly");
						}
						numerator = n.intValue();
						denominator = d.intValue();
					}
					aWriter.writeInt32(1);
					aWriter.writeInt32(dataOffset + dataOutput.size());
					dataOutput.setBigEndian(aWriter.isBigEndian());
					dataOutput.writeInt32(numerator);
					dataOutput.writeInt32(denominator);
					break;
				}
				case ASCII:
				{
					String value = entry.getValue().toString();
					if (!StandardCharsets.US_ASCII.newEncoder().canEncode(value) || value.indexOf('\0') >= 0)
					{
						throw new IOException("EXIF ASCII value contains non-ASCII or NUL characters");
					}
					writeBytes(aWriter, dataOutput, dataOffset, (value + "\0").getBytes(StandardCharsets.US_ASCII));
					break;
				}
				case UNDEFINED:
				{
					byte[] chunk;
					if (entry.getValue() instanceof byte[] v)
					{
						chunk = v;
					}
					else
					{
						throw new IOException("EXIF UNDEFINED value must be a byte array");
					}
					writeBytes(aWriter, dataOutput, dataOffset, chunk);
					break;
				}
				default:
					throw new IllegalStateException("not implemented: " + entry);
			}

			assert ((aWriter.position() - 2 - mContentOffset) % 12) == 0;
		}

		aWriter.writeInt32(0);

		mNextPointerOffset = aWriter.position() - 4;

		aWriter.write(dataOutput.toByteArray());

		mContentLength = aWriter.position() - mContentOffset;

		for (ExifTable table : mTables)
		{
			aWriter.position(aWriter.size());
			if ((aWriter.position() & 1) != 0)
			{
				aWriter.writeInt8(0);
			}
			table.write(aWriter, aVisited, aDepth + 1);
		}

		for (ExifTable table : mTables)
		{
			aWriter.position(tablePointerOffset + 8);
			aWriter.writeInt32(table.mContentOffset);
		}

		if (mThumbData != null)
		{
			thumbOffsetEntry.setValue(aWriter.size());

			aWriter.position(aWriter.size());
			aWriter.write(mThumbData);

			aWriter.position(thumbnailRecordOffset + 4);
			aWriter.writeInt32(1);
			aWriter.writeInt32((Integer)thumbOffsetEntry.getValue());
		}

		aWriter.position(mNextPointerOffset + 4);
	}


	void print(Log aLog, String aIndent)
	{
		aLog.println("%s Exif table", aIndent);
		aIndent += "\t";

		for (ExifEntry entry : mEntries)
		{
			aLog.println("%s%s", aIndent, entry);
		}

		for (ExifTable table : mTables)
		{
			table.print(aLog, aIndent);
		}
	}


	int getNextPointerOffset()
	{
		return mNextPointerOffset;
	}


	private byte[] toBuffer(int aValue, int aLength, boolean aBigEndian)
	{
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		for (int i = 0; i < aLength; i++)
		{
			int c = aBigEndian ? 0xff & (aValue >>> (8 * (3 - i))) : 0xff & (aValue >>> (8 * i));
			baos.write((char)c);
		}
		return baos.toByteArray();
	}


	private byte[] readBuffer(Reader aReader, int aOffset, int aLength)
	{
		if (aOffset < 0 || aLength < 0 || aOffset > aReader.capacity() || aLength > aReader.capacity() - aOffset)
		{
			throw new DataAccessException("Invalid EXIF value range");
		}
		aReader.position(aOffset);

		byte[] data = new byte[aLength];
		aReader.read(data);
		return data;
	}


	private void writeBytes(Writer aWriter, Writer aData, int aDataOffset, byte[] aBytes) throws IOException
	{
		aWriter.writeInt32(aBytes.length);
		if (aBytes.length <= 4)
		{
			aWriter.write(aBytes);
			aWriter.write(new byte[4 - aBytes.length]);
		}
		else
		{
			aWriter.writeInt32(aDataOffset + aData.size());
			aData.write(aBytes);
			if ((aData.size() & 1) != 0)
			{
				aData.writeInt8(0);
			}
		}
	}
}

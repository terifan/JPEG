package org.terifan.imageio.jpeg.exif;


public class ExifEntry
{
	private ExifTag mTag;
	private Object mValue;
	private double mOriginalRational;
	private int mNumerator;
	private int mDenominator;
	private boolean mHasOriginalRational;


	public ExifEntry(ExifTag aTag, Object aValue)
	{
		mTag = aTag;
		mValue = aValue;
	}


	public ExifTag getTag()
	{
		return mTag;
	}


	public Object getValue()
	{
		return mValue;
	}


	public ExifEntry setValue(Object aValue)
	{
		mValue = aValue;
		return this;
	}


	void setOriginalRational(int aNumerator, int aDenominator)
	{
		mNumerator = aNumerator;
		mDenominator = aDenominator;
		mOriginalRational = ((Number)mValue).doubleValue();
		mHasOriginalRational = true;
	}


	boolean hasOriginalRational()
	{
		return mHasOriginalRational && mValue instanceof Number && Double.compare(((Number)mValue).doubleValue(), mOriginalRational) == 0;
	}


	int getNumerator()
	{
		return mNumerator;
	}


	int getDenominator()
	{
		return mDenominator;
	}


	@Override
	public String toString()
	{
//		return String.format("%04X  %-10s %-25s %s %s", mCode, mFormat, ExifTag.valueOf(mCode), formatValue(), "");
		return String.format(mTag.name + ": " + formatValue());
	}


	private String formatValue()
	{
		if (mValue instanceof byte[] v)
		{
			StringBuilder sb = new StringBuilder();

			for (int i = 0; i < v.length; i++)
			{
				sb.append(String.format("%02X", 0xff & v[i]));
			}

			return "0x" + sb.toString();
		}

		return mValue.toString();
	}
}

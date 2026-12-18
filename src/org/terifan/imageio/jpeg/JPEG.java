package org.terifan.imageio.jpeg;


/**
 * Mutable JPEG representation containing marker segments and DCT coefficients.
 */
public class JPEG
{
	public APP0Segment mAPP0Segment;
	public APP1Segment mAPP1Segment;
	public APP2Segment mAPP2Segment;
	public SOFSegment mSOFSegment;
	public SOSSegment mSOSSegment;
	public DQTSegment mDQTSegment;
	public DHTSegment mDHTSegment;
	public DACSegment mDACSegment;
	public APP14Segment mColorSpaceTransform;

	public int[][][][] mCoefficients;

	public ColorSpace mColorSpace;

	public int mRestartInterval;
	public int mRestartMarkerIndex;


	/** Creates an empty JPEG representation with default segments and YCbCr color space. */
	public JPEG()
	{
		mAPP0Segment = new APP0Segment();
		mSOFSegment = new SOFSegment();
		mDQTSegment = new DQTSegment();
		mColorSpace = JPEGImageIO.createColorSpaceInstance("ycbcr");
	}


	/**
	 * Returns the mutable coefficients indexed by MCU row, MCU column, block and coefficient.
	 *
	 * @return coefficient array, or null until coefficients are initialized
	 */
	public int[][][][] getCoefficients()
	{
		return mCoefficients;
	}


	/**
	 * Returns the configured color space, guessing and caching it when null.
	 *
	 * @return the current color space
	 */
	public ColorSpace getColorSpace()
	{
		if (mColorSpace == null)
		{
			mColorSpace = guessColorSpace();
		}
		return mColorSpace;
	}


	/**
	 * Guesses the color space from the Adobe transform or frame components without
	 * changing the cached color space.
	 *
	 * @return a color space created by the configured factory
	 * @throws IllegalArgumentException if the factory does not support the detected color space
	 */
	public ColorSpace guessColorSpace()
	{
		if (mSOFSegment.getComponents().length == 1)
		{
			return JPEGImageIO.createColorSpaceInstance("grayscale");
		}
		if (mColorSpaceTransform != null)
		{
			switch (mColorSpaceTransform.getTransform())
			{
				case 1:
					return JPEGImageIO.createColorSpaceInstance("ycbcr");
				case 2:
					return JPEGImageIO.createColorSpaceInstance("ycck");
				default:
					return JPEGImageIO.createColorSpaceInstance(mSOFSegment.getComponents().length == 3 ? "rgb" : "cmyk");
			}
		}

		return JPEGImageIO.createColorSpaceInstance(mSOFSegment.getColorSpaceName());
	}
}

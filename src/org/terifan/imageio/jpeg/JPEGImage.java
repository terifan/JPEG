package org.terifan.imageio.jpeg;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.util.Objects;


/**
 * Mutable pixel buffer used while rendering a JPEG.
 * Instances are configured by the JPEG decoder before pixels can be accessed.
 */
public class JPEGImage
{
	protected BufferedImage mImage;
	protected int[] mIntBuffer;
	protected byte[] mByteBuffer;
	private Runnable mRenderListener;


	void configure(int aWidth, int aHeight, int aType)
	{
		mImage = new BufferedImage(aWidth, aHeight, aType);
		mIntBuffer = null;
		mByteBuffer = null;

		if (aType == BufferedImage.TYPE_INT_RGB)
		{
			DataBufferInt buffer = (DataBufferInt)mImage.getRaster().getDataBuffer();
			mIntBuffer = buffer.getData();
		}
		else if (mImage.getRaster().getDataBuffer() instanceof DataBufferByte buffer)
		{
			mByteBuffer = buffer.getData();
		}
	}


	void setRenderListener(Runnable aRenderListener)
	{
		mRenderListener = aRenderListener;
	}


	/**
	 * Notifies the render listener that a scan has completed.
	 *
	 * @param aProgressionLevel scan progression level
	 */
	public void endOfScan(int aProgressionLevel)
	{
		if (mRenderListener != null)
		{
			mRenderListener.run();
		}
	}


	/**
	 * Returns the backing image, or null before the decoder configures it.
	 *
	 * @return the backing image
	 */
	public BufferedImage getBufferedImage()
	{
		return mImage;
	}


	/** @return the configured image width in pixels */
	public int getWidth()
	{
		return mImage.getWidth();
	}


	/** @return the configured image height in pixels */
	public int getHeight()
	{
		return mImage.getHeight();
	}


	/**
	 * Returns a pixel in the default ARGB color model.
	 *
	 * @param aX horizontal coordinate
	 * @param aY vertical coordinate
	 * @return the packed ARGB pixel
	 */
	public int getRGB(int aX, int aY)
	{
		return mImage.getRGB(aX, aY);
	}


	/**
	 * Sets one pixel from a packed ARGB value.
	 *
	 * @param aX horizontal coordinate
	 * @param aY vertical coordinate
	 * @param aRGB packed ARGB pixel
	 */
	public void setRGB(int aX, int aY, int aRGB)
	{
		mImage.setRGB(aX, aY, aRGB);
	}


	/**
	 * Writes a row-major pixel block, clipping its right and bottom edges to the image.
	 * The source row stride remains {@code aW}, including when clipping occurs.
	 *
	 * @param aX nonnegative destination x coordinate
	 * @param aY nonnegative destination y coordinate
	 * @param aW nonnegative source block width
	 * @param aH nonnegative source block height
	 * @param aRGB packed ARGB pixels
	 * @throws IllegalArgumentException if a coordinate or dimension is negative
	 * @throws IndexOutOfBoundsException if the source lacks pixels needed for the clipped block
	 */
	public void setRGB(int aX, int aY, int aW, int aH, int[] aRGB)
	{
		Objects.requireNonNull(aRGB, "RGB pixels");
		if (aX < 0 || aY < 0 || aW < 0 || aH < 0)
		{
			throw new IllegalArgumentException("Negative image rectangle");
		}
		if (aW == 0 || aH == 0 || aX >= mImage.getWidth() || aY >= mImage.getHeight())
		{
			return;
		}
		int w = Math.min(aW, mImage.getWidth() - aX);
		int h = Math.min(aH, mImage.getHeight() - aY);
		if ((long)(h - 1) * aW + w > aRGB.length)
		{
			throw new IndexOutOfBoundsException("RGB pixel array is too small");
		}
		for (int y = 0, src = 0, dst = aY * mImage.getWidth() + aX; y < h; y++, src += aW, dst += mImage.getWidth())
		{
			if (mIntBuffer != null)
			{
				System.arraycopy(aRGB, src, mIntBuffer, dst, w);
			}
			else
			{
				mImage.setRGB(aX, aY + y, w, 1, aRGB, src, aW);
			}
		}
	}
}

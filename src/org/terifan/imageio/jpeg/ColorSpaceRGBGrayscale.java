package org.terifan.imageio.jpeg;

import java.awt.image.BufferedImage;


public class ColorSpaceRGBGrayscale implements ColorSpace
{
	private final static long serialVersionUID = 1L;
	private static final int[] GRAY_TO_RGB = new int[256];
	private static final int[] RGB_TO_GRAY = new int[256];

	static
	{
		BufferedImage image = new BufferedImage(256, 1, BufferedImage.TYPE_BYTE_GRAY);
		for (int i = 0; i < 256; i++)
		{
			image.getRaster().setSample(i, 0, 0, i);
			GRAY_TO_RGB[i] = image.getRGB(i, 0) & 0xffffff;
		}
		for (int i = 0; i < 256; i++)
		{
			image.setRGB(i, 0, (i << 16) | (i << 8) | i);
			RGB_TO_GRAY[i] = image.getRaster().getSample(i, 0, 0);
		}
	}


	@Override
	public void configureImageBuffer(SOFSegment aSOFSegment, JPEGImage aImage)
	{
		aImage.configure(aSOFSegment.getWidth(), aSOFSegment.getHeight(), BufferedImage.TYPE_INT_RGB);
	}


	@Override
	public void encode(int[] aRGB, int[] aLu, int[] aVoid1, int[] aVoid2)
	{
		for (int i = 0; i < aRGB.length; i++)
		{
			int c = aRGB[i];
			int R = 255 & (c >> 16);
			int G = 255 & (c >> 8);
			int B = 255 & (c);

			int lu = clamp(R * 0.29900 + G * 0.58700 + B * 0.11400);

			aLu[i] = RGB_TO_GRAY[lu];
			aVoid1[i] = 0;
			aVoid2[i] = 0;
		}
	}


	@Override
	public int decode(int aY, int aVoid1, int aVoid2)
	{
		return GRAY_TO_RGB[Math.max(0, Math.min(255, aY))];
	}


	private static int clamp(double aValue)
	{
		return aValue < 0 ? 0 : aValue > 255 ? 255 : (int)(aValue + 0.5);
	}


	@Override
	public String getName()
	{
		return "GrayScale";
	}
}

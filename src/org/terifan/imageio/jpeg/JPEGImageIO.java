package org.terifan.imageio.jpeg;

import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.URL;
import java.util.function.Function;
import org.terifan.imageio.jpeg.decoder.JPEGBitInputStream;
import org.terifan.imageio.jpeg.decoder.IDCT;
import org.terifan.imageio.jpeg.decoder.IDCTIntegerSlow;
import org.terifan.imageio.jpeg.decoder.JPEGImageReaderImpl;
import org.terifan.imageio.jpeg.encoder.JPEGBitOutputStream;
import org.terifan.imageio.jpeg.encoder.FDCT;
import org.terifan.imageio.jpeg.encoder.FDCTFloat;
import org.terifan.imageio.jpeg.encoder.FDCTIntegerSlow;
import org.terifan.imageio.jpeg.encoder.JPEGImageWriterImpl;
import org.terifan.imageio.jpeg.encoder.ProgressionScript;
import org.terifan.imageio.jpeg.encoder.QuantizationTableFactory;


/**
 * Configurable JPEG decoder, encoder and coefficient-domain transcoder.
 * Supplied input and output streams are closed after each operation.
 */
public class JPEGImageIO
{
	private static Function<String, ColorSpace> mColorSpaceFactory = name ->
	{
		switch (name)
		{
			case "grayscale":
				return new ColorSpaceRGBGrayscale();
			case "bg_ycc":
				return new ColorSpaceRGBBGYCCFloat();
			case "ycbcr":
				return new ColorSpaceRGBYCbCrTab();
//				return new ColorSpaceRGBYCbCrFloat();
//				return new ColorSpaceRGBYCbCrFP();
			case "rgb":
				return new ColorSpaceRGBRGB();
			default:
				throw new IllegalArgumentException("Unsupported color space: " + name);
		}
	};

	private Class<? extends IDCT> mIDCT;
	private Class<? extends FDCT> mFDCT;
	private ProgressionScript mProgressionScript;
	private CompressionType mCompressionType;
	private double mQuality;
	private SubsamplingMode mSubsampling;
	private Log mLog;
	private Runnable mRenderListener;


	/** Creates an instance with quality 90, 4:2:2 subsampling and Huffman compression. */
	public JPEGImageIO()
	{
		mQuality = 90;
		mIDCT = IDCTIntegerSlow.class;
		mFDCT = FDCTFloat.class;
		mSubsampling = SubsamplingMode._422;
		mCompressionType = CompressionType.Huffman;
		mProgressionScript = ProgressionScript.DEFAULT;
		mLog = new Log();
	}


	/**
	 * Decodes JPEG content into a buffered image.
	 *
	 * @param aInput a file path string, {@link File}, byte array, {@link URL}, or {@link InputStream}
	 * @return the decoded image
	 * @throws JPEGImageIOException if the input cannot be read or decoded
	 * @throws IllegalArgumentException if the input type is unsupported
	 * @throws IllegalStateException if rendering a decoded scan fails
	 */
	public BufferedImage read(Object aInput) throws JPEGImageIOException
	{
		try (JPEGBitInputStream in = new JPEGBitInputStream(toInputStream(aInput)))
		{
			JPEG jpeg = new JPEG();

			IDCT idct = createIDCTInstance();

			JPEGImageReaderImpl reader = new JPEGImageReaderImpl();

			JPEGImage image = new JPEGImage();
			image.setRenderListener(mRenderListener);

			reader.decode(in, jpeg, mLog, idct, image, false);
			if (jpeg.mSOSSegment == null || image.getBufferedImage() == null)
			{
				throw new IOException("JPEG contains no image scan");
			}

			ColorICCTransform.transform(jpeg, image);

			return image.getBufferedImage();
		}
		catch (IOException e)
		{
			throw new JPEGImageIOException(e);
		}
	}


	/**
	 * Encodes an image using the configured quality, subsampling and compression.
	 *
	 * @param aInput image to encode
	 * @param aOutput a file path string, {@link File}, or {@link OutputStream}
	 * @throws JPEGImageIOException if the output cannot be written
	 * @throws IllegalArgumentException if the output type or progression script is unsupported
	 */
	public void write(BufferedImage aInput, Object aOutput) throws JPEGImageIOException
	{
		FDCT fdct = createFDCTInstance();

		JPEG jpeg = new JPEG();
		ComponentInfo[] components = getComponentsFromImage(aInput);
		jpeg.mColorSpace = JPEGImageIO.createColorSpaceInstance(components.length == 1 ? "grayscale" : "ycbcr");
		jpeg.mSOFSegment = new SOFSegment(mCompressionType, aInput.getWidth(), aInput.getHeight(), 8, components);
		jpeg.mDQTSegment = new DQTSegment()
			.setTable(0, QuantizationTableFactory.buildQuantTable(mQuality, 0))
			.setTable(1, QuantizationTableFactory.buildQuantTable(mQuality, 1));

		ImageSampler.sampleImage(jpeg, aInput, fdct);

		encode(jpeg, aOutput);
	}


	/**
	 * Transcodes JPEG coefficients without recompressing pixels.
	 * Not all metadata segments are retained.
	 *
	 * @param aInput a file path string, {@link File}, byte array, {@link URL}, or {@link InputStream}
	 * @param aOutput a file path string, {@link File}, or {@link OutputStream}
	 * @throws JPEGImageIOException if the input cannot be decoded or the output cannot be written
	 * @throws IllegalArgumentException if an input or output type is unsupported
	 */
	public void transcode(Object aInput, Object aOutput) throws JPEGImageIOException
	{
		JPEG jpeg = decode(aInput);

		if (jpeg.mSOFSegment.getComponents() == null)
		{
			throw new IllegalStateException("Error decoding source image");
		}

		jpeg.mSOFSegment.setCompressionType(mCompressionType);
		jpeg.mRestartInterval = 0;

		encode(jpeg, aOutput);
	}


	/**
	 * Decodes a JPEG into its internal representation, including DCT coefficients.
	 *
	 * @param aInput a file path string, {@link File}, byte array, {@link URL}, or {@link InputStream}
	 * @return the decoded JPEG representation
	 * @throws JPEGImageIOException if the input cannot be read or decoded
	 * @throws IllegalArgumentException if the input type is unsupported
	 */
	public JPEG decode(Object aInput) throws JPEGImageIOException
	{
		JPEG jpeg = new JPEG();

		try (JPEGBitInputStream in = new JPEGBitInputStream(toInputStream(aInput)))
		{
			JPEGImageReaderImpl reader = new JPEGImageReaderImpl();
			reader.decode(in, jpeg, mLog, null, null, true);
			if (jpeg.mSOSSegment == null || jpeg.mCoefficients == null)
			{
				throw new IOException("JPEG contains no image scan");
			}
		}
		catch (IOException e)
		{
			throw new JPEGImageIOException(e);
		}

		return jpeg;
	}


	/**
	 * Encodes a JPEG representation using its frame compression type.
	 * Not all metadata segments are retained.
	 *
	 * @param aJpeg representation containing frame information and coefficients
	 * @param aOutput a file path string, {@link File}, or {@link OutputStream}
	 * @throws JPEGImageIOException if the output cannot be written
	 * @throws IllegalArgumentException if the output type or progression script is unsupported
	 */
	public void encode(JPEG aJpeg, Object aOutput) throws JPEGImageIOException
	{
		ProgressionScript script = progressionScriptFor(aJpeg);
		try (final JPEGBitOutputStream out = new JPEGBitOutputStream(toOutputStream(aOutput)))
		{
			JPEGImageWriterImpl writer = new JPEGImageWriterImpl();
			writer.create(aJpeg, out, mLog);
			writer.encode(aJpeg, out, mLog, aJpeg.mSOFSegment.getCompressionType(), script);
			writer.finish(aJpeg, out, mLog);
		}
		catch (IOException e)
		{
			throw new JPEGImageIOException(e);
		}
	}


	private ProgressionScript progressionScriptFor(JPEG aJpeg)
	{
		if (!aJpeg.mSOFSegment.getCompressionType().isProgressive())
		{
			return mProgressionScript;
		}
		int componentCount = aJpeg.mSOFSegment.getComponents().length;
		StringBuilder grayscale = new StringBuilder();
		for (int[][] scan : mProgressionScript.getParams())
		{
			boolean hasGray = false;
			for (int component : scan[0])
			{
				if (component < 0 || component >= Math.max(3, componentCount))
				{
					throw new IllegalArgumentException("Invalid progression script component: " + component);
				}
				hasGray |= component == 0;
			}
			if (componentCount == 1 && hasGray)
			{
				int[] p = scan[1];
				grayscale.append("0: ").append(p[0]).append('-').append(p[1]).append(", ")
					.append(p[2]).append(", ").append(p[3]).append(';');
			}
		}
		if (componentCount == 1)
		{
			if (grayscale.length() == 0)
			{
				throw new IllegalArgumentException("Progression script contains no grayscale scans");
			}
			return new ProgressionScript(grayscale.toString());
		}
		return mProgressionScript;
	}


	protected FDCT createFDCTInstance() throws JPEGImageIOException
	{
		try
		{
			return mFDCT.newInstance();
		}
		catch (IllegalAccessException | InstantiationException e)
		{
			throw new JPEGImageIOException(e);
		}
	}


	protected IDCT createIDCTInstance()
	{
		try
		{
			return mIDCT.newInstance();
		}
		catch (IllegalAccessException | InstantiationException e)
		{
			throw new JPEGImageIOException(e);
		}
	}


	protected InputStream toInputStream(Object aInput) throws IOException
	{
		if (aInput instanceof File)
		{
			return new BufferedInputStream(new FileInputStream((File)aInput));
		}
		if (aInput instanceof String)
		{
			return new BufferedInputStream(new FileInputStream((String)aInput));
		}
		if (aInput instanceof byte[])
		{
			return new ByteArrayInputStream((byte[])aInput);
		}
		if (aInput instanceof URL)
		{
			return new BufferedInputStream(((URL)aInput).openStream());
		}

		if (aInput instanceof InputStream)
		{
			return (InputStream)aInput;
		}
		throw new IllegalArgumentException("Unsupported JPEG input: " + (aInput == null ? "null" : aInput.getClass().getName()));
	}


	protected OutputStream toOutputStream(Object aOutput) throws IOException
	{
		if (aOutput instanceof File)
		{
			return new BufferedOutputStream(new FileOutputStream((File)aOutput));
		}
		if (aOutput instanceof String)
		{
			return new BufferedOutputStream(new FileOutputStream((String)aOutput));
		}
		if (aOutput instanceof OutputStream)
		{
			return (OutputStream)aOutput;
		}
		throw new IllegalArgumentException("Unsupported JPEG output: " + (aOutput == null ? "null" : aOutput.getClass().getName()));
	}


	protected ComponentInfo[] getComponentsFromImage(BufferedImage aInput) throws IllegalArgumentException
	{
		int[][] samplingFactors = mSubsampling.getSamplingFactors();

		switch (aInput.getType())
		{
			case BufferedImage.TYPE_BYTE_GRAY:
			case BufferedImage.TYPE_USHORT_GRAY:
				return new ComponentInfo[]
				{
					new ComponentInfo(0, 1, 0, 1, 1)
				};
		case BufferedImage.TYPE_BYTE_BINARY:
			IndexColorModel palette = (IndexColorModel)aInput.getColorModel();
			boolean grayscale = true;
			for (int i = 0; i < palette.getMapSize(); i++)
			{
				grayscale &= palette.getRed(i) == palette.getGreen(i) && palette.getGreen(i) == palette.getBlue(i);
			}
			if (grayscale)
			{
				return new ComponentInfo[]{new ComponentInfo(0, 1, 0, 1, 1)};
			}
			// A binary palette can contain colors, so encode it as RGB.
			default:
				return new ComponentInfo[]
				{
					new ComponentInfo(0, 1, 0, samplingFactors[0][0], samplingFactors[0][1]),
					new ComponentInfo(1, 2, 1, samplingFactors[1][0], samplingFactors[1][1]),
					new ComponentInfo(2, 3, 1, samplingFactors[2][0], samplingFactors[2][1])
				};
		}
	}


	/** @return compression used by {@link #write} and {@link #transcode} */
	public CompressionType getCompressionType()
	{
		return mCompressionType;
	}


	/**
	 * Sets the compression used by {@link #write} and {@link #transcode}.
	 * @param aCompressionType compression type
	 * @return this instance
	 */
	public JPEGImageIO setCompressionType(CompressionType aCompressionType)
	{
		mCompressionType = aCompressionType;
		return this;
	}


	/** @return the script used for progressive encoding */
	public ProgressionScript getProgressionScript()
	{
		return mProgressionScript;
	}


	/**
	 * Sets the script used for progressive encoding. For grayscale images, scans
	 * for chroma components are omitted and mixed scans retain only component zero.
	 * @param aProgressionScript progressive scan script
	 * @return this instance
	 */
	public JPEGImageIO setProgressionScript(ProgressionScript aProgressionScript)
	{
		mProgressionScript = aProgressionScript;
		return this;
	}


	/** @return the configured quality before quantization-table clamping */
	public double getQuality()
	{
		return mQuality;
	}


	/**
	 * Sets encoding quality. Values are clamped to 1 through 100 when building
	 * quantization tables; this does not change coefficient-domain transcoding.
	 * @param aQuality requested quality
	 * @return this instance
	 * @throws IllegalArgumentException if the quality is NaN
	 */
	public JPEGImageIO setQuality(double aQuality)
	{
		if (Double.isNaN(aQuality))
		{
			throw new IllegalArgumentException("JPEG quality cannot be NaN");
		}
		mQuality = aQuality;
		return this;
	}


	/** @return the inverse DCT implementation class */
	public Class<? extends IDCT> getIDCT()
	{
		return mIDCT;
	}


	/**
	 * Sets the inverse DCT implementation, which must have an accessible no-argument constructor.
	 * @param aClass inverse DCT class
	 * @return this instance
	 */
	public JPEGImageIO setIDCT(Class<? extends IDCT> aClass)
	{
		mIDCT = aClass;
		return this;
	}


	/** @return the forward DCT implementation class */
	public Class<? extends FDCT> getFDCT()
	{
		return mFDCT;
	}


	/**
	 * Sets the forward DCT implementation, which must have an accessible no-argument constructor.
	 * @param aClass forward DCT class
	 * @return this instance
	 */
	public JPEGImageIO setFDCT(Class<? extends FDCT> aClass)
	{
		mFDCT = aClass;
		return this;
	}


	/** @return the chroma subsampling mode used when writing */
	public SubsamplingMode getSubsampling()
	{
		return mSubsampling;
	}


	/**
	 * Sets chroma subsampling for newly written images.
	 * @param aSubsampling subsampling mode
	 * @return this instance
	 */
	public JPEGImageIO setSubsampling(SubsamplingMode aSubsampling)
	{
		mSubsampling = aSubsampling;
		return this;
	}


	/** @return the current diagnostic log */
	public Log getLog()
	{
		return mLog;
	}


	/**
	 * Sets the diagnostic log.
	 * @param aLog log instance
	 * @return this instance
	 */
	public JPEGImageIO setLog(Log aLog)
	{
		mLog = aLog;
		return this;
	}


	/**
	 * Replaces the diagnostic log with one writing to the given stream.
	 * @param aPrintStream destination, or null to disable output
	 * @return this instance
	 */
	public JPEGImageIO setLog(PrintStream aPrintStream)
	{
		mLog = new Log().setPrintStream(aPrintStream);
		return this;
	}


	/**
	 * Replaces the process-wide factory used to create JPEG color spaces.
	 * @param aFactory factory accepting names such as {@code ycbcr} and {@code grayscale}
	 */
	public static void setColorSpaceFactory(Function<String, ColorSpace> aFactory)
	{
		mColorSpaceFactory = aFactory;
	}


	/**
	 * Creates a color space using the process-wide factory.
	 * @param aComponents color-space name
	 * @return the factory result
	 * @throws IllegalArgumentException if the default factory does not support the name
	 */
	public static ColorSpace createColorSpaceInstance(String aComponents)
	{
		return mColorSpaceFactory.apply(aComponents);
	}


	/** @return the scan-completion listener, or null */
	public Runnable getRenderListener()
	{
		return mRenderListener;
	}


	/**
	 * Sets a callback invoked after image scans during {@link #read}.
	 * @param aRenderListener listener, or null to disable notifications
	 * @return this instance
	 */
	public JPEGImageIO setRenderListener(Runnable aRenderListener)
	{
		mRenderListener = aRenderListener;
		return this;
	}
}

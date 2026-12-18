package org.terifan.imageio.jpeg.exif;


public class DataAccessException extends RuntimeException
{
	private final static long serialVersionUID = 1L;


	public DataAccessException(Throwable aCause)
	{
		super(aCause);
	}


	public DataAccessException(String aMessage)
	{
		super(aMessage);
	}
}

package org.terifan.imageio.jpeg;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;


public class FixedThreadExecutor implements AutoCloseable
{
	private ExecutorService mExecutorService;
	private final ArrayList<Future<?>> mTasks = new ArrayList<>();


	public FixedThreadExecutor(float aFactor)
	{
		int available = ManagementFactory.getOperatingSystemMXBean().getAvailableProcessors();
		int threads = Math.max(1, Math.min(available, (int)Math.round(available * aFactor)));
		mExecutorService = new ThreadPoolExecutor(threads, threads, 5, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
	}


	public void submit(Runnable aRunnable)
	{
		mTasks.add(mExecutorService.submit(aRunnable));
	}


	@Override
	public void close()
	{
		try
		{
			ExecutorService e = mExecutorService;
			mExecutorService = null;
			if (e != null)
			{
				e.shutdown();
				e.awaitTermination(Long.MAX_VALUE, TimeUnit.MILLISECONDS);
				for (Future<?> task : mTasks)
				{
					try
					{
						task.get();
					}
					catch (ExecutionException ex)
					{
						throw new IllegalStateException("JPEG rendering failed", ex.getCause());
					}
				}
			}
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while rendering JPEG", e);
		}
	}
}

package sinanmap.client.map.data;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;

final class SamplePool {

	private static final int MAX_PENDING = 256;

	private final ThreadPoolExecutor workers;

	SamplePool(int threads) {
		this.workers = (ThreadPoolExecutor) Executors.newFixedThreadPool(threads, task -> {
			Thread thread = new Thread(task, "sinanmap-sample");
			thread.setDaemon(true);
			thread.setPriority(Thread.MIN_PRIORITY);
			return thread;
		});
	}

	void setThreads(int threads) {
		if (workers.getMaximumPoolSize() == threads) {
			return;
		}
		if (threads > workers.getMaximumPoolSize()) {
			workers.setMaximumPoolSize(threads);
			workers.setCorePoolSize(threads);
		} else {
			workers.setCorePoolSize(threads);
			workers.setMaximumPoolSize(threads);
		}
	}

	private final List<Pending> pending = new ArrayList<>();

	private record Pending(Future<?> future, int generation, Runnable onCompleted) {
	}

	boolean submit(int generation, Runnable task, Runnable onCompleted) {
		if (pending.size() >= MAX_PENDING) {
			return false;
		}
		pending.add(new Pending(workers.submit(task), generation, onCompleted));
		return true;
	}

	boolean hasPending() {
		return !pending.isEmpty();
	}

	int drainCompleted(int currentGeneration) {
		int drained = 0;
		Iterator<Pending> iterator = pending.iterator();
		while (iterator.hasNext()) {
			Pending item = iterator.next();
			if (item.generation() != currentGeneration) {
				item.future().cancel(false);
				iterator.remove();
				drained++;
				continue;
			}
			if (!item.future().isDone()) {
				continue;
			}
			item.onCompleted().run();
			iterator.remove();
			drained++;
		}
		return drained;
	}
}

package local.magicpointer.starter;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.util.Log;

/** Starts the receiver: once after a boot, then every 15 minutes in case it stopped. */
public final class StartJob extends JobService {
    private static final String TAG = "MagicPointerStarter";
    private static final int NOW = 1, REGULAR = 2;
    private volatile Thread worker;

    static void schedule(Context c) {
        JobScheduler s = c.getSystemService(JobScheduler.class);
        ComponentName me = new ComponentName(c, StartJob.class);
        s.schedule(new JobInfo.Builder(NOW, me).setOverrideDeadline(0).build());
        if (s.getPendingJob(REGULAR) == null)
            s.schedule(new JobInfo.Builder(REGULAR, me).setPeriodic(15 * 60_000L).setPersisted(true).build());
    }

    @Override public boolean onStartJob(JobParameters p) {
        // Right after a boot the debugging port may not be open yet, so that run keeps trying.
        int tries = p.getJobId() == NOW ? 24 : 1;
        worker = new Thread(() -> {
            for (int i = 1; i <= tries; i++) {
                try {
                    Log.i(TAG, Starter.start(this, false));
                    break;
                } catch (Adb.NotAllowed e) {
                    // Never ask from the background: the question would pop up over a film.
                    Log.w(TAG, "not allowed yet, open the app once");
                    break;
                } catch (Exception e) {
                    Log.w(TAG, "try " + i + ": " + e);
                }
                try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
            }
            jobFinished(p, false);
        });
        worker.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) {
        Thread t = worker;
        if (t != null) t.interrupt();
        return p.getJobId() == NOW;
    }
}

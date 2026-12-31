package local.magicpointer.starter;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.TextView;

/** Opened once: has Android ask whether this app may use debugging, then checks that it stays allowed. */
public final class SetupActivity extends Activity {
    private TextView text;
    private boolean busy;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        text = new TextView(this);
        text.setTextSize(24);
        text.setGravity(Gravity.CENTER);
        text.setPadding(120, 60, 120, 60);
        text.setFocusable(true);
        text.setOnClickListener(v -> run());
        setContentView(text);
        text.requestFocus();
        run();
    }

    private void run() {
        if (busy) return;
        busy = true;
        text.setText(R.string.ask);
        new Thread(() -> {
            String result;
            try {
                Starter.start(this, true);
                Starter.start(this, false);
                StartJob.schedule(this);
                result = getString(R.string.ready);
            } catch (Adb.NotAllowed e) {
                result = getString(R.string.once);
            } catch (Exception e) {
                Log.w("MagicPointerStarter", e);
                result = getString(R.string.failed, String.valueOf(e.getMessage()));
            }
            String r = result;
            runOnUiThread(() -> { text.setText(r); busy = false; });
        }).start();
    }
}

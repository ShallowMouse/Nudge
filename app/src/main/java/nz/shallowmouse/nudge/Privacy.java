package nz.shallowmouse.nudge;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shown when she taps the privacy link on Android's Health Connect screen. */
public class Privacy extends Activity {
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        TextView text = new TextView(this);
        text.setText(R.string.privacy);
        text.setTextSize(17);
        text.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(text);
        setContentView(scroll);
    }
}

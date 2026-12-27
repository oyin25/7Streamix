package org.mayweb.streamix;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Entry point for Streamix Share links opened outside the app (phone camera, browser, chat).
 * It only validates the link and forwards it, so StreamixShareActivity itself can stay
 * exported="false" and cannot be driven by other apps.
 */
public class StreamixShareLinkActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Uri data = getIntent() != null ? getIntent().getData() : null;
        String raw = data != null ? data.toString() : "";

        if (StreamixShareLan.parseQrPayload(raw) == null) {
            Toast.makeText(this, "This Streamix Share link is not valid.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        Intent next = new Intent(this, StreamixShareActivity.class);
        next.putExtra(StreamixShareActivity.EXTRA_MODE, StreamixShareActivity.MODE_RECEIVE);
        next.putExtra(StreamixShareActivity.EXTRA_SHARE_LINK, raw);
        startActivity(next);
        finish();
    }
}

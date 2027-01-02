package com.soloplay.taxkeep;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(SharedInPlugin.class);
        // After a rotation or restore the old share is still attached; only a fresh start counts.
        if (savedInstanceState == null) SharedInPlugin.hold(getIntent());
        super.onCreate(savedInstanceState);
    }
}

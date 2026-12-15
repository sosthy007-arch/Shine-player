package com.shineplayer.app;

import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(ShinePlayerPlugin.class);
        super.onCreate(savedInstanceState);
    }
}

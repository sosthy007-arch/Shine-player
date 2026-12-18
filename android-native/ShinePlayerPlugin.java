package com.shineplayer.app;

import android.content.Intent;

import androidx.activity.result.ActivityResult;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONException;

import java.util.List;

/** Ouvre le lecteur plein écran ExoPlayer (PlayerActivity) depuis la page web. */
@CapacitorPlugin(name = "ShinePlayer")
public class ShinePlayerPlugin extends Plugin {

    @PluginMethod
    public void play(PluginCall call) {
        JSArray array = call.getArray("urls");
        if (array == null || array.length() == 0) {
            call.reject("Aucune adresse de lecture.");
            return;
        }
        String[] urls;
        try {
            List<String> list = array.<String>toList();
            urls = list.toArray(new String[0]);
        } catch (JSONException e) {
            call.reject("Adresses de lecture invalides.");
            return;
        }
        Intent intent = new Intent(getContext(), PlayerActivity.class);
        intent.putExtra("urls", urls);
        intent.putExtra("title", call.getString("title", ""));
        intent.putExtra("live", Boolean.TRUE.equals(call.getBoolean("live", false)));
        intent.putExtra("nextButton", Boolean.TRUE.equals(call.getBoolean("next", false)));
        intent.putExtra("prevButton", Boolean.TRUE.equals(call.getBoolean("prev", false)));
        intent.putExtra("startMs", (long) call.getInt("startMs", 0));
        startActivityForResult(call, intent, "playerResult");
    }

    @ActivityCallback
    private void playerResult(PluginCall call, ActivityResult result) {
        if (call == null) return;
        JSObject out = new JSObject();
        Intent data = result.getData();
        if (data != null) {
            String error = data.getStringExtra("error");
            String action = data.getStringExtra("action");
            if (error != null) out.put("error", error);
            if (action != null) out.put("action", action);
            if (data.hasExtra("positionMs")) {
                out.put("positionMs", (double) data.getLongExtra("positionMs", 0L));
                out.put("durationMs", (double) data.getLongExtra("durationMs", 0L));
            }
        }
        call.resolve(out);
    }
}

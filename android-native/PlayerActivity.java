package com.shineplayer.app;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

/**
 * Lecteur plein écran basé sur ExoPlayer (Media3) : MKV, MPEG-TS, HLS, HEVC, AC3/EAC3.
 * Renvoie à la page web soit rien (fermeture normale), soit "error", soit "action" (next/prev).
 */
@UnstableApi
public class PlayerActivity extends AppCompatActivity {

    private ExoPlayer player;
    private PlayerView playerView;
    private TextView statusView;
    private LinearLayout topBar;
    private LinearLayout outerBar;
    private String[] urls;
    private int urlIndex = 0;
    private int retries = 0;
    private boolean live;
    private boolean finished = false;
    // TV en direct : liste des chaînes affichée dans le lecteur, changement de chaîne sans fermer l'écran.
    private String[] chNames;
    private String[][] chUrls;
    private int chIndex = 0;
    private TextView titleViewRef;
    private FrameLayout channelPanel;
    private ListView channelList;
    private Button playPauseButton;
    private long startMs = 0;
    private boolean startApplied = false;
    private String firstError = null;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        urls = getIntent().getStringArrayExtra("urls");
        String title = getIntent().getStringExtra("title");
        live = getIntent().getBooleanExtra("live", false);
        startMs = getIntent().getLongExtra("startMs", 0L);
        String[] names = getIntent().getStringArrayExtra("chNames");
        String[] joined = getIntent().getStringArrayExtra("chUrls");
        if (live && names != null && joined != null && names.length == joined.length && names.length > 0) {
            chNames = names;
            chUrls = new String[joined.length][];
            for (int i = 0; i < joined.length; i++) chUrls[i] = joined[i].split("\n");
            chIndex = Math.max(0, Math.min(names.length - 1, getIntent().getIntExtra("chIndex", 0)));
        }
        if (urls == null || urls.length == 0) {
            close("Aucune adresse de lecture.", null);
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        playerView = new PlayerView(this);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS);
        playerView.setShowNextButton(false);
        playerView.setShowPreviousButton(false);
        playerView.setControllerShowTimeoutMs(4000);
        root.addView(playerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0x99000000);
        int pad = dp(10);
        topBar.setPadding(pad, pad, pad, pad);

        Button back = makeButton(live ? "✕" : "← Retour");
        back.setOnClickListener(v -> close(null, live ? null : "back"));
        topBar.addView(back);

        TextView titleView = new TextView(this);
        titleView.setText(title == null ? "" : title);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(16);
        titleView.setSingleLine(true);
        titleView.setPadding(dp(12), 0, dp(12), 0);
        titleViewRef = titleView;
        topBar.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (live) {
            Button prev = makeButton("⏮");
            prev.setOnClickListener(v -> { if (chNames != null) switchChannel(-1); else close(null, "prev"); });
            Button next = makeButton("⏭");
            next.setOnClickListener(v -> { if (chNames != null) switchChannel(1); else close(null, "next"); });
            playPauseButton = makeButton("⏸");
            playPauseButton.setOnClickListener(v -> togglePlayPause());
            topBar.addView(prev);
            topBar.addView(playPauseButton);
            topBar.addView(next);
            if (chNames != null) {
                Button list = makeButton("☰ Chaînes");
                list.setOnClickListener(v -> toggleChannelPanel());
                topBar.addView(list);
            }
        }
        // Films et séries : précédent, suivant et volume descendent dans la barre du bas, à côté de la progression.
        // La barre du lecteur est cherchée par son nom ; si elle est introuvable, on garde la barre du haut.
        LinearLayout bottomControls = null;
        if (!live) {
            int basicId = getResources().getIdentifier("exo_basic_controls", "id", getPackageName());
            View found = basicId != 0 ? playerView.findViewById(basicId) : null;
            if (found instanceof LinearLayout) bottomControls = (LinearLayout) found;
        }
        int slot = 0;
        if (!live && getIntent().getBooleanExtra("prevButton", false)) {
            Button prevEpisode = makeButton("⏮");
            prevEpisode.setOnClickListener(v -> close(null, "prev"));
            if (bottomControls != null) bottomControls.addView(prevEpisode, slot++);
            else topBar.addView(prevEpisode);
        }
        if (!live && getIntent().getBooleanExtra("nextButton", false)) {
            Button nextEpisode = makeButton("⏭");
            nextEpisode.setOnClickListener(v -> close(null, "next"));
            if (bottomControls != null) bottomControls.addView(nextEpisode, slot++);
            else topBar.addView(nextEpisode);
        }
        // Volume : bouton muet + curseur, pour les trois lecteurs.
        final Button mute = makeButton("🔊");
        final SeekBar volume = new SeekBar(this);
        volume.setMax(100);
        volume.setProgress(100);
        volume.setLayoutParams(new LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT));
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (player != null) player.setVolume(progress / 100f);
                mute.setText(progress == 0 ? "🔇" : "🔊");
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        mute.setOnClickListener(v -> {
            if (volume.getProgress() == 0) volume.setProgress(100);
            else volume.setProgress(0);
        });
        LinearLayout volumeRow = new LinearLayout(this);
        volumeRow.setOrientation(LinearLayout.HORIZONTAL);
        volumeRow.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        volumeRow.setPadding(pad, 0, pad, pad);
        if (bottomControls != null) {
            // Volume dans la barre du bas, de l'autre côté de la progression.
            volume.setLayoutParams(new LinearLayout.LayoutParams(dp(90), ViewGroup.LayoutParams.WRAP_CONTENT));
            bottomControls.addView(mute, slot++);
            bottomControls.addView(volume, slot++);
        } else {
            volumeRow.addView(mute);
            volumeRow.addView(volume);
        }
        outerBar = new LinearLayout(this);
        outerBar.setOrientation(LinearLayout.VERTICAL);
        outerBar.setBackgroundColor(0x99000000);
        topBar.setBackgroundColor(Color.TRANSPARENT);
        outerBar.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (bottomControls == null) {
            outerBar.addView(volumeRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        root.addView(outerBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        playerView.setControllerVisibilityListener(new PlayerView.ControllerVisibilityListener() {
            @Override
            public void onVisibilityChanged(int visibility) {
                outerBar.setVisibility(visibility == View.VISIBLE ? View.VISIBLE : View.GONE);
            }
        });

        if (live && chNames != null) {
            channelPanel = new FrameLayout(this);
            channelPanel.setBackgroundColor(0xE6000000);
            channelPanel.setVisibility(View.GONE);
            channelList = new ListView(this);
            channelList.setDivider(null);
            channelList.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, chNames) {
                @Override
                public View getView(int position, View convertView, ViewGroup parent) {
                    TextView row = (TextView) super.getView(position, convertView, parent);
                    row.setTextColor(position == chIndex ? 0xFFF0CF85 : Color.WHITE);
                    row.setTextSize(16);
                    row.setSingleLine(true);
                    row.setPadding(dp(16), dp(10), dp(16), dp(10));
                    row.setText((position == chIndex ? "▶ " : "") + chNames[position]);
                    return row;
                }
            });
            channelList.setOnItemClickListener((parent, view, position, id) -> {
                switchTo(position);
                channelPanel.setVisibility(View.GONE);
            });
            channelPanel.addView(channelList, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
                    dp(340), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
            panelParams.topMargin = dp(64);
            root.addView(channelPanel, panelParams);
        }

        statusView = new TextView(this);
        statusView.setTextColor(Color.WHITE);
        statusView.setTextSize(15);
        statusView.setGravity(Gravity.CENTER);
        statusView.setBackgroundColor(0x88000000);
        statusView.setPadding(dp(14), dp(8), dp(14), dp(8));
        statusView.setText("Connexion au flux…");
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        statusParams.bottomMargin = dp(90);
        root.addView(statusView, statusParams);

        setContentView(root);
        hideSystemBars();
        initPlayer();
    }

    private void togglePlayPause() {
        if (player == null) return;
        boolean playing = player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
        player.setPlayWhenReady(!playing);
        if (playPauseButton != null) playPauseButton.setText(playing ? "▶" : "⏸");
    }

    private void toggleChannelPanel() {
        if (channelPanel == null) return;
        boolean show = channelPanel.getVisibility() != View.VISIBLE;
        channelPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            ((ArrayAdapter<?>) channelList.getAdapter()).notifyDataSetChanged();
            channelList.setSelection(Math.max(0, chIndex - 3));
            channelList.requestFocus();
        }
    }

    private void switchChannel(int step) {
        if (chNames == null) return;
        switchTo((chIndex + step + chNames.length) % chNames.length);
    }

    private void switchTo(int index) {
        if (chNames == null || index < 0 || index >= chNames.length || player == null) return;
        chIndex = index;
        urls = chUrls[index];
        urlIndex = 0;
        retries = 0;
        firstError = null;
        if (titleViewRef != null) titleViewRef.setText(chNames[index]);
        if (playPauseButton != null) playPauseButton.setText("⏸");
        statusView.setText("Connexion au flux…");
        statusView.setVisibility(View.VISIBLE);
        loadCurrent();
        if (channelList != null) ((ArrayAdapter<?>) channelList.getAdapter()).notifyDataSetChanged();
    }

    private Button makeButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(0x44FFFFFF);
        b.setMinWidth(dp(48));
        b.setMinimumWidth(dp(48));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = dp(6);
        b.setLayoutParams(p);
        return b;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (c != null) {
            c.hide(WindowInsetsCompat.Type.systemBars());
            c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    private void initPlayer() {
        // Beaucoup de panels IPTV refusent les User-Agent inconnus et redirigent http -> https.
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("VLC/3.0.20 LibVLC/3.0.20")
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(20000);
        DefaultExtractorsFactory extractors = new DefaultExtractorsFactory()
                .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES
                        | DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS);
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(this).setEnableDecoderFallback(true);
        player = new ExoPlayer.Builder(this, renderers)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(http, extractors))
                .setHandleAudioBecomingNoisy(true)
                .build();
        playerView.setPlayer(player);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY) {
                    retries = 0;
                    statusView.setVisibility(View.GONE);
                } else if (state == Player.STATE_BUFFERING) {
                    statusView.setText("Mise en mémoire tampon…");
                    statusView.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
                if (playPauseButton != null) playPauseButton.setText(playWhenReady ? "⏸" : "▶");
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                handleError(error);
            }
        });
        loadCurrent();
    }

    private void loadCurrent() {
        if (!live && !startApplied && startMs > 0) {
            startApplied = true;
            player.setMediaItem(MediaItem.fromUri(urls[urlIndex]), startMs);
            long total = startMs / 1000;
            String where = String.format(java.util.Locale.FRANCE, "%d:%02d:%02d", total / 3600, (total % 3600) / 60, total % 60);
            statusView.setText("Reprise à " + where);
            statusView.setVisibility(View.VISIBLE);
            handler.postDelayed(() -> {
                if (!finished && statusView != null && player != null
                        && player.getPlaybackState() == Player.STATE_READY) statusView.setVisibility(View.GONE);
            }, 2500L);
        } else {
            player.setMediaItem(MediaItem.fromUri(urls[urlIndex]));
        }
        player.setPlayWhenReady(true);
        player.prepare();
    }

    private void handleError(PlaybackException error) {
        int code = error.errorCode;
        boolean network = code >= 2000 && code < 3000;
        // Un refus HTTP (401, 403, 404...) ne se règle pas en réessayant : passer au format suivant.
        boolean httpRefusal = error.getCause() instanceof HttpDataSource.InvalidResponseCodeException;
        if (live && network && !httpRefusal && retries < 3) {
            retries++;
            statusView.setText("Reconnexion… (" + retries + "/3)");
            statusView.setVisibility(View.VISIBLE);
            handler.postDelayed(() -> {
                if (!finished && player != null) player.prepare();
            }, 1500L * retries);
            return;
        }
        if (urlIndex + 1 < urls.length) {
            if (firstError == null) firstError = describe(error);
            urlIndex++;
            retries = 0;
            statusView.setText("Autre format du flux…");
            statusView.setVisibility(View.VISIBLE);
            loadCurrent();
            return;
        }
        String last = describe(error);
        close(firstError != null && !firstError.equals(last)
                ? "Flux TS : " + firstError + " Flux HLS : " + last : last, null);
    }

    private String describe(PlaybackException error) {
        Throwable cause = error.getCause();
        if (cause instanceof HttpDataSource.InvalidResponseCodeException) {
            int status = ((HttpDataSource.InvalidResponseCodeException) cause).responseCode;
            if (status == 401 || status == 403) return "Accès refusé par le fournisseur (HTTP " + status + ").";
            if (status == 404) return "Flux introuvable chez le fournisseur (HTTP 404).";
            if (status == 884 || status == 458 || status == 509) return "Limite de connexions atteinte chez le fournisseur (HTTP " + status + ").";
            return "Le fournisseur répond HTTP " + status + ".";
        }
        int code = error.errorCode;
        if (code >= 4000 && code < 5000) {
            return "Format vidéo ou audio non pris en charge par cet appareil (" + error.getErrorCodeName() + ").";
        }
        if (code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                || code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT) {
            return "Connexion au fournisseur impossible ou trop lente (" + error.getErrorCodeName() + ").";
        }
        return "Lecture impossible (" + error.getErrorCodeName() + ").";
    }

    private void close(String error, String action) {
        if (finished) return;
        finished = true;
        Intent result = new Intent();
        if (error != null) result.putExtra("error", error);
        if (action != null) result.putExtra("action", action);
        if (chNames != null) result.putExtra("channelIndex", chIndex);
        if (!live && player != null) {
            long duration = player.getDuration();
            result.putExtra("positionMs", Math.max(0L, player.getCurrentPosition()));
            result.putExtra("durationMs", duration > 0 ? duration : 0L);
        }
        setResult(RESULT_OK, result);
        finish();
    }

    @Override
    public void onBackPressed() {
        if (channelPanel != null && channelPanel.getVisibility() == View.VISIBLE) {
            channelPanel.setVisibility(View.GONE);
            return;
        }
        close(null, null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null) player.pause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (playerView != null) playerView.setPlayer(null);
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}

package com.shineplayer.app;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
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

import java.util.ArrayList;
import java.util.Locale;

/**
 * Lecteur plein écran basé sur ExoPlayer (Media3) : MKV, MPEG-TS, HLS, HEVC, AC3/EAC3.
 * Renvoie à la page web soit rien (fermeture normale), soit "error", soit "action"
 * (next, prev, back, episode) avec, selon le cas, la chaîne, l'épisode et la position atteints.
 */
@UnstableApi
public class PlayerActivity extends AppCompatActivity {

    /** Panneau latéral avec une liste (chaînes ou épisodes). */
    private interface Pick { void pick(int index); }
    private interface Current { int get(); }

    private static class Panel {
        FrameLayout view;
        ListView list;
        EditText search;
        ArrayAdapter<Integer> adapter;
        final ArrayList<Integer> shown = new ArrayList<>();
    }

    private ExoPlayer player;
    private PlayerView playerView;
    private TextView statusView;
    private TextView bannerView;
    private LinearLayout topBar;
    private LinearLayout outerBar;
    private LinearLayout fallbackBar;
    private LinearLayout barHost;
    private int barSlot = 0;
    private String[] urls;
    private int urlIndex = 0;
    private int retries = 0;
    private boolean live;
    private boolean finished = false;
    private long startMs = 0;
    private boolean startApplied = false;
    private String firstError = null;

    // TV en direct
    private String[] chNames;
    private String[][] chUrls;
    private int chIndex = 0;
    private int lastIndex = -1;
    private Panel channelsPanel;
    private final StringBuilder digits = new StringBuilder();
    private final Runnable applyDigits = new Runnable() {
        @Override
        public void run() {
            int n = 0;
            try { n = Integer.parseInt(digits.toString()); } catch (NumberFormatException ignored) { }
            digits.setLength(0);
            if (chNames != null && n >= 1 && n <= chNames.length) switchTo(n - 1);
            else showBanner("Chaîne introuvable");
        }
    };

    // Séries
    private String[] epNames;
    private boolean[] epWatched;
    private int epIndex = 0;
    private int pendingEpisode = -1;
    private String nextTitle = "";
    private Panel episodesPanel;
    private FrameLayout nextCard;
    private TextView nextCardText;
    private int nextCountdown = 0;

    private TextView titleViewRef;
    private Button playPauseButton;
    private SeekBar volumeBar;
    private int resizeIndex = 0;
    private boolean gestureActive = false;
    private float brightness = -1f;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideBanner = new Runnable() {
        @Override
        public void run() { if (bannerView != null) bannerView.setVisibility(View.GONE); }
    };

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
        String[] eps = getIntent().getStringArrayExtra("epNames");
        if (!live && eps != null && eps.length > 0) {
            epNames = eps;
            epWatched = getIntent().getBooleanArrayExtra("epWatched");
            if (epWatched == null || epWatched.length != eps.length) epWatched = new boolean[eps.length];
            epIndex = Math.max(0, Math.min(eps.length - 1, getIntent().getIntExtra("epIndex", 0)));
        }
        String nt = getIntent().getStringExtra("nextTitle");
        nextTitle = nt == null ? "" : nt;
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
        installGestures();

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

        // Toutes les commandes de lecture sont dans la barre du bas, discrète et transparente.
        // Seul « Retour » reste en haut. La barre du lecteur est cherchée par son nom ; sinon on utilise la nôtre.
        LinearLayout bottomControls = null;
        int basicId = getResources().getIdentifier("exo_basic_controls", "id", getPackageName());
        View found = basicId != 0 ? playerView.findViewById(basicId) : null;
        if (found instanceof LinearLayout) bottomControls = (LinearLayout) found;
        // Les grosses commandes rondes du centre sont remplacées par la barre du bas.
        int centerId = getResources().getIdentifier("exo_center_controls", "id", getPackageName());
        View center = centerId != 0 ? playerView.findViewById(centerId) : null;
        if (center != null) center.setVisibility(View.GONE);
        if (bottomControls == null) {
            fallbackBar = new LinearLayout(this);
            fallbackBar.setOrientation(LinearLayout.HORIZONTAL);
            fallbackBar.setGravity(Gravity.CENTER);
            fallbackBar.setBackgroundColor(0x66000000);
            fallbackBar.setPadding(pad, pad / 2, pad, pad / 2);
        }
        barHost = bottomControls != null ? bottomControls : fallbackBar;
        barSlot = 0;

        playPauseButton = makeButton("⏸");
        playPauseButton.setOnClickListener(v -> togglePlayPause());
        addToBar(playPauseButton);
        if (!live) {
            Button back10 = makeButton("⏪");
            back10.setOnClickListener(v -> seekBy(-10000L));
            addToBar(back10);
            Button forward10 = makeButton("⏩");
            forward10.setOnClickListener(v -> seekBy(10000L));
            addToBar(forward10);
        }
        if (live) {
            Button prev = makeButton("⏮");
            prev.setOnClickListener(v -> { if (chNames != null) switchChannel(-1); else close(null, "prev"); });
            Button next = makeButton("⏭");
            next.setOnClickListener(v -> { if (chNames != null) switchChannel(1); else close(null, "next"); });
            addToBar(prev);
            addToBar(next);
            if (chNames != null) {
                Button last = makeButton("↺");
                last.setOnClickListener(v -> {
                    if (lastIndex >= 0) switchTo(lastIndex);
                    else showBanner("Aucune chaîne précédente");
                });
                addToBar(last);
                Button list = makeButton("☰");
                list.setOnClickListener(v -> togglePanel(channelsPanel));
                addToBar(list);
            }
        } else {
            if (getIntent().getBooleanExtra("prevButton", false)) {
                Button prevEpisode = makeButton("⏮");
                prevEpisode.setOnClickListener(v -> close(null, "prev"));
                addToBar(prevEpisode);
            }
            if (getIntent().getBooleanExtra("nextButton", false)) {
                Button nextEpisode = makeButton("⏭");
                nextEpisode.setOnClickListener(v -> close(null, "next"));
                addToBar(nextEpisode);
            }
            if (epNames != null) {
                Button episodes = makeButton("☰");
                episodes.setOnClickListener(v -> togglePanel(episodesPanel));
                addToBar(episodes);
            }
        }

        // Format de l'image : ajusté, étiré, rempli (tous les lecteurs).
        final Button aspect = makeButton("▭");
        aspect.setOnClickListener(v -> cycleAspect(aspect));
        addToBar(aspect);

        // Volume : bouton muet, et curseur seulement sur un grand écran (le téléphone en portrait manque de place).
        final Button mute = makeButton("🔊");
        final SeekBar volume = new SeekBar(this);
        volumeBar = volume;
        volume.setMax(100);
        volume.setProgress(100);
        volume.setFocusable(true);
        volume.setLayoutParams(new LinearLayout.LayoutParams(dp(80), ViewGroup.LayoutParams.WRAP_CONTENT));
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
        addToBar(mute);
        if (getResources().getConfiguration().screenWidthDp >= 600) addToBar(volume);

        outerBar = new LinearLayout(this);
        outerBar.setOrientation(LinearLayout.VERTICAL);
        topBar.setBackgroundColor(Color.TRANSPARENT);
        outerBar.setBackgroundColor(0x66000000);
        outerBar.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(outerBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        if (fallbackBar != null) {
            root.addView(fallbackBar, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        }

        playerView.setControllerVisibilityListener(new PlayerView.ControllerVisibilityListener() {
            @Override
            public void onVisibilityChanged(int visibility) {
                int v = visibility == View.VISIBLE ? View.VISIBLE : View.GONE;
                outerBar.setVisibility(v);
                if (fallbackBar != null) fallbackBar.setVisibility(v);
            }
        });

        // Panneaux latéraux : chaînes (TV) et épisodes (séries).
        if (live && chNames != null) {
            channelsPanel = buildPanel(chNames, null, true, () -> chIndex, index -> {
                switchTo(index);
                slideOut(channelsPanel);
            }, true);
            addPanel(root, channelsPanel);
        }
        if (epNames != null) {
            episodesPanel = buildPanel(epNames, epWatched, false, () -> epIndex, index -> {
                pendingEpisode = index;
                close(null, "episode");
            }, false);
            addPanel(root, episodesPanel);
        }

        // Bandeau d'information (numéro et nom de la chaîne, format, volume...), affiché quelques secondes.
        bannerView = new TextView(this);
        bannerView.setTextColor(Color.WHITE);
        bannerView.setTextSize(18);
        bannerView.setSingleLine(true);
        bannerView.setBackgroundColor(0xCC06143D);
        bannerView.setPadding(dp(16), dp(10), dp(16), dp(10));
        bannerView.setVisibility(View.GONE);
        FrameLayout.LayoutParams bannerParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        bannerParams.topMargin = dp(84);
        bannerParams.leftMargin = dp(16);
        root.addView(bannerView, bannerParams);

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

        // Carte « Épisode suivant » affichée à la fin d'un épisode.
        nextCard = new FrameLayout(this);
        nextCard.setBackgroundColor(0xF006143D);
        nextCard.setVisibility(View.GONE);
        LinearLayout cardBox = new LinearLayout(this);
        cardBox.setOrientation(LinearLayout.VERTICAL);
        cardBox.setPadding(dp(16), dp(14), dp(16), dp(14));
        nextCardText = new TextView(this);
        nextCardText.setTextColor(Color.WHITE);
        nextCardText.setTextSize(16);
        cardBox.addView(nextCardText);
        LinearLayout cardButtons = new LinearLayout(this);
        cardButtons.setOrientation(LinearLayout.HORIZONTAL);
        Button playNow = makeButton("Lire maintenant");
        playNow.setOnClickListener(v -> close(null, "next"));
        Button cancel = makeButton("Annuler");
        cancel.setOnClickListener(v -> hideNextCard());
        cardButtons.addView(playNow);
        cardButtons.addView(cancel);
        cardBox.addView(cardButtons);
        nextCard.addView(cardBox);
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        cardParams.bottomMargin = dp(96);
        cardParams.rightMargin = dp(16);
        root.addView(nextCard, cardParams);

        setContentView(root);
        hideSystemBars();
        initPlayer();
        if (live && chNames != null) showBanner((chIndex + 1) + "  " + chNames[chIndex]);
    }

    // ---------- panneaux de liste

    private Panel buildPanel(final String[] labels, final boolean[] marks, final boolean numbered,
                             final Current current, final Pick onPick, boolean withSearch) {
        final Panel panel = new Panel();
        panel.view = new FrameLayout(this);
        panel.view.setBackgroundColor(0x8C06143D);
        panel.view.setVisibility(View.GONE);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        if (withSearch) {
            panel.search = new EditText(this);
            panel.search.setHint("Rechercher…");
            panel.search.setHintTextColor(0xFF9FC0F7);
            panel.search.setTextColor(Color.WHITE);
            panel.search.setSingleLine(true);
            panel.search.setPadding(dp(16), dp(12), dp(16), dp(12));
            column.addView(panel.search, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        panel.list = new ListView(this);
        panel.list.setDivider(null);
        panel.adapter = new ArrayAdapter<Integer>(this, android.R.layout.simple_list_item_1, panel.shown) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView row = (TextView) super.getView(position, convertView, parent);
                int index = panel.shown.get(position);
                boolean now = index == current.get();
                boolean seen = marks != null && index < marks.length && marks[index];
                row.setTextColor(now ? 0xFFF0CF85 : (seen ? 0xFF9FC0F7 : Color.WHITE));
                row.setTextSize(16);
                row.setSingleLine(true);
                row.setPadding(dp(16), dp(10), dp(16), dp(10));
                String number = numbered ? (index + 1) + "  " : "";
                row.setText((now ? "▶ " : (seen ? "✓ " : "")) + number + labels[index]);
                return row;
            }
        };
        panel.list.setAdapter(panel.adapter);
        panel.list.setOnItemClickListener((parent, view, position, id) -> onPick.pick(panel.shown.get(position)));
        column.addView(panel.list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        panel.view.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final Runnable refill = new Runnable() {
            @Override
            public void run() {
                String query = panel.search == null ? "" : panel.search.getText().toString().trim().toLowerCase(Locale.getDefault());
                panel.shown.clear();
                for (int i = 0; i < labels.length; i++) {
                    if (query.isEmpty() || labels[i].toLowerCase(Locale.getDefault()).contains(query)) panel.shown.add(i);
                }
                panel.adapter.notifyDataSetChanged();
            }
        };
        panel.list.setTag(refill);
        if (panel.search != null) {
            panel.search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(Editable s) { refill.run(); }
            });
        }
        refill.run();
        return panel;
    }

    private void addPanel(FrameLayout root, Panel panel) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                dp(340), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        params.topMargin = dp(56);
        params.bottomMargin = dp(84);
        root.addView(panel.view, params);
    }

    private void togglePanel(Panel panel) {
        if (panel == null) return;
        boolean show = panel.view.getVisibility() != View.VISIBLE;
        hidePanels();
        if (!show) return;
        panel.view.setVisibility(View.VISIBLE);
        panel.view.setTranslationX(dp(340));
        panel.view.animate().translationX(0f).setDuration(240L).start();
        panel.adapter.notifyDataSetChanged();
        int current = panel == channelsPanel ? chIndex : epIndex;
        int at = panel.shown.indexOf(current);
        panel.list.setSelection(Math.max(0, at - 3));
        panel.list.requestFocus();
    }

    /** Ferme les panneaux avec un glissement vers le bord. */
    private void hidePanels() {
        slideOut(channelsPanel);
        slideOut(episodesPanel);
    }

    private void slideOut(final Panel panel) {
        if (panel == null || panel.view.getVisibility() != View.VISIBLE) return;
        panel.view.animate().translationX(dp(340)).setDuration(200L)
                .withEndAction(() -> panel.view.setVisibility(View.GONE)).start();
    }

    private boolean panelOpen() {
        return (channelsPanel != null && channelsPanel.view.getVisibility() == View.VISIBLE)
                || (episodesPanel != null && episodesPanel.view.getVisibility() == View.VISIBLE);
    }

    // ---------- commandes

    private void addToBar(View view) {
        if (barHost == null) return;
        if (barHost == fallbackBar) barHost.addView(view);
        else barHost.addView(view, Math.min(barSlot++, barHost.getChildCount()));
    }

    private void seekBy(long deltaMs) {
        if (player == null) return;
        long target = player.getCurrentPosition() + deltaMs;
        long duration = player.getDuration();
        if (duration > 0) target = Math.min(target, duration - 1000L);
        player.seekTo(Math.max(0L, target));
        showBanner(deltaMs < 0 ? "⏪ −10 s" : "⏩ +10 s");
    }

    private void togglePlayPause() {
        if (player == null) return;
        boolean playing = player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
        player.setPlayWhenReady(!playing);
        if (playPauseButton != null) playPauseButton.setText(playing ? "▶" : "⏸");
    }

    private void cycleAspect(Button button) {
        resizeIndex = (resizeIndex + 1) % 3;
        int[] modes = {AspectRatioFrameLayout.RESIZE_MODE_FIT, AspectRatioFrameLayout.RESIZE_MODE_FILL,
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM};
        String[] labels = {"Ajusté", "Étiré", "Rempli"};
        playerView.setResizeMode(modes[resizeIndex]);
        showBanner("Format : " + labels[resizeIndex]);
    }

    private void showBanner(String text) {
        if (bannerView == null) return;
        bannerView.setText(text);
        bannerView.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideBanner);
        handler.postDelayed(hideBanner, 3000L);
    }

    private void switchChannel(int step) {
        if (chNames == null) return;
        switchTo((chIndex + step + chNames.length) % chNames.length);
    }

    private void switchTo(int index) {
        if (chNames == null || index < 0 || index >= chNames.length || player == null) return;
        if (index != chIndex) lastIndex = chIndex;
        chIndex = index;
        urls = chUrls[index];
        urlIndex = 0;
        retries = 0;
        firstError = null;
        if (titleViewRef != null) titleViewRef.setText(chNames[index]);
        if (playPauseButton != null) playPauseButton.setText("⏸");
        statusView.setText("Connexion au flux…");
        statusView.setVisibility(View.VISIBLE);
        showBanner((index + 1) + "  " + chNames[index]);
        loadCurrent();
        if (channelsPanel != null) channelsPanel.adapter.notifyDataSetChanged();
    }

    // ---------- gestes : double toucher ±10 s, volume (droite) et luminosité (gauche)

    private void installGestures() {
        final GestureDetector detector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (live || player == null) return false;
                boolean backwards = e.getX() < playerView.getWidth() / 2f;
                long target = player.getCurrentPosition() + (backwards ? -10000L : 10000L);
                long duration = player.getDuration();
                if (duration > 0) target = Math.min(target, duration - 1000L);
                player.seekTo(Math.max(0L, target));
                showBanner(backwards ? "⏪ −10 s" : "⏩ +10 s");
                gestureActive = true;
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (e1 == null || Math.abs(dy) < Math.abs(dx) * 1.5f) return false;
                float height = Math.max(1f, playerView.getHeight());
                float delta = dy / height;
                if (e1.getX() > playerView.getWidth() / 2f) {
                    if (volumeBar == null) return false;
                    int value = Math.max(0, Math.min(100, volumeBar.getProgress() + Math.round(delta * 120f)));
                    volumeBar.setProgress(value);
                    showBanner("Volume " + value + " %");
                } else {
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    if (brightness < 0f) brightness = lp.screenBrightness < 0f ? 0.5f : lp.screenBrightness;
                    brightness = Math.max(0.03f, Math.min(1f, brightness + delta * 1.2f));
                    lp.screenBrightness = brightness;
                    getWindow().setAttributes(lp);
                    showBanner("Luminosité " + Math.round(brightness * 100f) + " %");
                }
                gestureActive = true;
                return true;
            }
        });
        playerView.setOnTouchListener((v, event) -> {
            boolean handled = detector.onTouchEvent(event);
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (gestureActive) {
                    gestureActive = false;
                    return true; // après un geste, ne pas afficher ni masquer les commandes
                }
            }
            return handled;
        });
    }

    // ---------- carte « Épisode suivant »

    private void showNextCard() {
        nextCountdown = 8;
        updateNextCard();
        nextCard.setVisibility(View.VISIBLE);
        handler.removeCallbacks(nextTick);
        handler.postDelayed(nextTick, 1000L);
    }

    private final Runnable nextTick = new Runnable() {
        @Override
        public void run() {
            if (finished || nextCard.getVisibility() != View.VISIBLE) return;
            nextCountdown--;
            if (nextCountdown <= 0) {
                close(null, "next");
                return;
            }
            updateNextCard();
            handler.postDelayed(this, 1000L);
        }
    };

    private void updateNextCard() {
        String title = nextTitle.isEmpty() ? "" : "\n" + nextTitle;
        nextCardText.setText("Épisode suivant dans " + nextCountdown + " s" + title);
    }

    private void hideNextCard() {
        handler.removeCallbacks(nextTick);
        if (nextCard != null) nextCard.setVisibility(View.GONE);
    }

    // ---------- télécommande : saisie du numéro de chaîne

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (live && chNames != null && keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9
                && !panelOpen()) {
            if (digits.length() >= 4) digits.setLength(0);
            digits.append((char) ('0' + (keyCode - KeyEvent.KEYCODE_0)));
            showBanner("Chaîne " + digits);
            handler.removeCallbacks(applyDigits);
            handler.postDelayed(applyDigits, 1500L);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---------- boutons

    private Button makeButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {}},
                new int[]{0xFF10224F, 0xEEFFFFFF}));
        // Transparent par défaut ; cadre doré visible quand le bouton est sélectionné à la télécommande.
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(0xFFF0CF85));
        background.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(0x55FFFFFF));
        background.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        b.setBackground(background);
        b.setFocusable(true);
        b.setPadding(dp(6), 0, dp(6), 0);
        b.setMinWidth(dp(40));
        b.setMinimumWidth(dp(40));
        b.setMinHeight(dp(40));
        b.setMinimumHeight(dp(40));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = dp(2);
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

    // ---------- lecteur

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
                .setSeekBackIncrementMs(10000L)
                .setSeekForwardIncrementMs(10000L)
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
                } else if (state == Player.STATE_ENDED && !live
                        && getIntent().getBooleanExtra("nextButton", false)) {
                    statusView.setVisibility(View.GONE);
                    showNextCard();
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
            String where = String.format(Locale.FRANCE, "%d:%02d:%02d", total / 3600, (total % 3600) / 60, total % 60);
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
        if (pendingEpisode >= 0) result.putExtra("episodeIndex", pendingEpisode);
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
        if (panelOpen()) {
            hidePanels();
            return;
        }
        if (nextCard != null && nextCard.getVisibility() == View.VISIBLE) {
            hideNextCard();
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

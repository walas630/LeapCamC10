package com.plai.leapcam;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.content.IntentFilter;
import android.widget.AdapterView;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.util.DisplayMetrics;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.util.HashMap;
import java.util.Map;
import android.content.ContentValues;
import android.content.Intent;
import android.content.Context;
import android.content.UriPermission;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Android 10+ offline Leapmotor C10 dashcam player (prototype). */
public final class MainActivity extends Activity {
    private static final int OPEN_CLIP = 110;
    private static final int OPEN_FOLDER = 111;
    private static final int SAVE_MOVIE = 112;
    private static final int SCREEN_CAPTURE_PERMISSION = 113;
    private static final String PREF_LANGUAGE = "language";
    private static final String PREF_QUADRANT = "last_quadrant";
    private static final String PREF_FLAT = "last_flat";
    private static final String PREF_CORRECTION = "correction";
    private static final String PREF_ZOOM = "zoom";
    private static final String PREF_FILL = "fill";
    private static final String[] LANGUAGE_TAGS =
            {"system", "es", "en", "ca", "fr", "de", "it", "ro", "pt", "zh-CN"};
    private static final String PREFS = "leapcam_settings";
    private static final String PREF_FOLDER_URI = "last_folder_uri";

    private final ExecutorService jobs = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Clip> clips = new ArrayList<>();
    private Uri selectedFolder;
    private int selectedClipIndex = -1;
    private Button previousClip, nextClip, refreshFolder;
    private MediaPlayer player;
    private CameraVideoView video;
    private FrameLayout videoPanel;
    private ScrollView rootScroll;
    private LinearLayout contentLayout;
    private View fullToolbar, fullBottom;
    private Button fullScreenButton, fullExit, fullFlat, fullFit, fullPlay, fullSpeed;
    private Button fullShot, fullRecord, fullPrev, fullNext;
    private Spinner languageSpinner;
    private boolean askingForRecording = false;
    private boolean resumeAfterScreenConsent = false;
    private final BroadcastReceiver recordingEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!ScreenRecorderService.ACTION_STATE.equals(intent.getAction())) return;
            askingForRecording = false;
            refreshRecordControls();
            String error = intent.getStringExtra(ScreenRecorderService.EXTRA_ERROR);
            if (error != null) toast(getString(R.string.recording_error, error));
            else if (intent.getBooleanExtra(ScreenRecorderService.EXTRA_RECORDING, false)) {
                toast(getString(R.string.recording_started));
                // Avoid recording the menu itself in the first few seconds.
                main.removeCallbacks(hideFullHud);
                setFullscreenHud(false);
            } else if (intent.getBooleanExtra(ScreenRecorderService.EXTRA_SAVED, false)) {
                toast(getString(R.string.recording_saved));
            }
        }
    };
    private TextView fullTitle, fullClock, zoomValue;
    private SeekBar zoomStrength, fullSeek;
    private boolean fullScreen = false;
    private boolean fillFrame = false;
    private final Map<View,Integer> savedVisibility = new HashMap<>();
    private LinearLayout.LayoutParams savedPanelParams;
    private int[] savedPadding = new int[4];
    private final Runnable hideFullHud = () -> setFullscreenHud(false);
    private TextView status, clock, viewLabel, videoHint;
    private ProgressBar loading;
    private SeekBar seek;
    private Spinner fpsSpinner;
    private Button fileButton, folderButton, playPause, speedButton, screenshotButton, exportButton, planarButton;
    private SeekBar planarStrength;
    private TextView planarValue;
    private boolean planarEnabled = false;
    private int correctionPercent = 65;
    private int zoomPercent = 120;
    private ListView fileList;
    private ArrayAdapter<String> fileAdapter;
    private File playableFile;
    private String displayName = "grabacion";
    private int quadrant = -1;
    private int currentFps = 25;
    private float currentSpeed = 1f;
    private boolean seeking = false;
    private boolean working = false;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (player != null) {
                try {
                    int duration = player.getDuration();
                    int position = player.getCurrentPosition();
                    if (!seeking && duration > 0) {
                        int progress=(int)(1000L*position/duration);
                        seek.setProgress(progress);
                        fullSeek.setProgress(progress);
                    }
                    String time=formatTime(position) + " / " + formatTime(duration);
                    clock.setText(time);
                    fullClock.setText(time);
                    String label=player.isPlaying() ? getString(R.string.pause) : getString(R.string.play);
                    playPause.setText(label);
                    fullPlay.setText(label);
                } catch (IllegalStateException ignored) { }
            }
            main.postDelayed(this, 400);
        }
    };

    private static final class Clip {
        final Uri uri; final String name; final long modified;
        Clip(Uri uri, String name, long modified) {
            this.uri = uri; this.name = name; this.modified = modified;
        }
    }

    @Override protected void attachBaseContext(Context base) {
        String language = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(PREF_LANGUAGE, "system");
        if ("system".equals(language)) {
            super.attachBaseContext(base);
        } else {
            Configuration configuration = new Configuration(base.getResources().getConfiguration());
            configuration.setLocale(Locale.forLanguageTag(language));
            super.attachBaseContext(base.createConfigurationContext(configuration));
        }
    }

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        videoPanel = findViewById(R.id.videoPanel);
        rootScroll = findViewById(R.id.rootScroll);
        contentLayout = findViewById(R.id.contentLayout);
        fullToolbar = findViewById(R.id.fullToolbar);
        fullBottom = findViewById(R.id.fullBottom);
        fullScreenButton = findViewById(R.id.fullScreenButton);
        fullExit = findViewById(R.id.fullExit);
        fullFlat = findViewById(R.id.fullFlat);
        fullFit = findViewById(R.id.fullFit);
        fullPlay = findViewById(R.id.fullPlay);
        fullSpeed = findViewById(R.id.fullSpeed);
        fullShot = findViewById(R.id.fullShot);
        fullRecord = findViewById(R.id.fullRecord);
        fullPrev = findViewById(R.id.fullPrev);
        fullNext = findViewById(R.id.fullNext);
        languageSpinner = findViewById(R.id.languageSpinner);
        fullTitle = findViewById(R.id.fullTitle);
        fullClock = findViewById(R.id.fullClock);
        fullSeek = findViewById(R.id.fullSeek);
        zoomValue = findViewById(R.id.zoomValue);
        zoomStrength = findViewById(R.id.zoomStrength);
        video = findViewById(R.id.video);
        status = findViewById(R.id.status);
        clock = findViewById(R.id.clock);
        viewLabel = findViewById(R.id.viewLabel);
        videoHint = findViewById(R.id.videoHint);
        loading = findViewById(R.id.loading);
        seek = findViewById(R.id.seek);
        fpsSpinner = findViewById(R.id.fpsSpinner);
        fileButton = findViewById(R.id.openFile);
        folderButton = findViewById(R.id.openFolder);
        previousClip = findViewById(R.id.previousClip);
        nextClip = findViewById(R.id.nextClip);
        refreshFolder = findViewById(R.id.refreshFolder);
        playPause = findViewById(R.id.playPause);
        speedButton = findViewById(R.id.speed);
        screenshotButton = findViewById(R.id.screenshot);
        exportButton = findViewById(R.id.export);
        fileList = findViewById(R.id.fileList);
        planarButton = findViewById(R.id.planarButton);
        planarStrength = findViewById(R.id.planarStrength);
        planarValue = findViewById(R.id.planarValue);
        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        quadrant = prefs.getInt(PREF_QUADRANT, -1);
        if (quadrant < -1 || quadrant > 3) quadrant = -1;
        planarEnabled = prefs.getBoolean(PREF_FLAT, false);
        correctionPercent = Math.min(100, Math.max(0, prefs.getInt(PREF_CORRECTION, 65)));
        zoomPercent = Math.min(180, Math.max(100, prefs.getInt(PREF_ZOOM, 120)));
        fillFrame = prefs.getBoolean(PREF_FILL, false);
        initializeLanguagePicker();
        IntentFilter recordingFilter = new IntentFilter(ScreenRecorderService.ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(recordingEvents, recordingFilter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(recordingEvents, recordingFilter);
        refreshRecordControls();
        setBusy(false);

        ArrayAdapter<String> fpsAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[] {"25 FPS", "20 FPS", "30 FPS", "15 FPS"});
        fpsSpinner.setAdapter(fpsAdapter);
        fpsSpinner.setSelection(0);
        fileAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
        fileList.setAdapter(fileAdapter);
        fileList.setOnItemClickListener((parent, view, index, id) -> {
            if (!working && index < clips.size()) openClipAt(index);
        });
        previousClip.setOnClickListener(v -> moveClip(-1));
        nextClip.setOnClickListener(v -> moveClip(1));
        refreshFolder.setOnClickListener(v -> {
            if (selectedFolder == null) toast(getString(R.string.no_folder));
            else if (!working) listFolder(selectedFolder);
        });

        fileButton.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.setType("*/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, OPEN_CLIP);
        });
        folderButton.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, OPEN_FOLDER);
        });
        findViewById(R.id.allCameras).setOnClickListener(v -> selectView(-1));
        findViewById(R.id.front).setOnClickListener(v -> selectView(0));
        findViewById(R.id.right).setOnClickListener(v -> selectView(2));
        findViewById(R.id.back).setOnClickListener(v -> selectView(1));
        findViewById(R.id.left).setOnClickListener(v -> selectView(3));
        playPause.setOnClickListener(v -> togglePlayback());
        speedButton.setOnClickListener(v -> cycleSpeed());
        planarButton.setOnClickListener(v -> {
            if (quadrant < 0) { toast(getString(R.string.choose_camera_first)); return; }
            planarEnabled = !planarEnabled;
            savePresentationPrefs();
            updateCameraPresentation();
        });
        planarStrength.setMax(100);
        planarStrength.setProgress(correctionPercent);
        zoomStrength.setMax(80);
        zoomStrength.setProgress(zoomPercent-100);
        zoomStrength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar,int value,boolean fromUser) {
                zoomPercent=100+value;
                if (fromUser) savePresentationPrefs();
                updateCameraPresentation();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        planarStrength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                correctionPercent = value;
                if (fromUser) savePresentationPrefs();
                updateCameraPresentation();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        screenshotButton.setOnClickListener(v -> saveScreenshot());
        exportButton.setOnClickListener(v -> requestExport());
        seek.setOnSeekBarChangeListener(createSeekListener());
        fullSeek.setOnSeekBarChangeListener(createSeekListener());

        fullScreenButton.setOnClickListener(v -> enterFullScreen());
        fullExit.setOnClickListener(v -> exitFullScreen());
        fullFlat.setOnClickListener(v -> {
            if (quadrant < 0) { toast(getString(R.string.choose_one_camera)); return; }
            planarEnabled=!planarEnabled;
            savePresentationPrefs();
            updateCameraPresentation();
            showFullscreenHud();
        });
        fullFit.setOnClickListener(v -> {
            fillFrame=!fillFrame;
            fullFit.setText(fillFrame ? R.string.fill : R.string.fit);
            savePresentationPrefs();
            video.setFillFrame(fullScreen && fillFrame);
            showFullscreenHud();
        });
        fullPlay.setOnClickListener(v -> {togglePlayback(); showFullscreenHud();});
        fullSpeed.setOnClickListener(v -> {cycleSpeed(); showFullscreenHud();});
        fullShot.setOnClickListener(v -> { saveScreenshot(); showFullscreenHud(); });
        fullRecord.setOnClickListener(v -> toggleScreenRecording());
        fullPrev.setOnClickListener(v -> { moveClip(-1); showFullscreenHud(); });
        fullNext.setOnClickListener(v -> { moveClip(1); showFullscreenHud(); });
        findViewById(R.id.fullAll).setOnClickListener(v -> {selectView(-1); showFullscreenHud();});
        findViewById(R.id.fullFront).setOnClickListener(v -> {selectView(0); showFullscreenHud();});
        findViewById(R.id.fullBack).setOnClickListener(v -> {selectView(1); showFullscreenHud();});
        findViewById(R.id.fullRight).setOnClickListener(v -> {selectView(2); showFullscreenHud();});
        findViewById(R.id.fullLeft).setOnClickListener(v -> {selectView(3); showFullscreenHud();});
        video.setOnClickListener(v -> {
            if (fullScreen) {
                if (fullToolbar.getVisibility()==View.VISIBLE) setFullscreenHud(false);
                else showFullscreenHud();
            }
        });
        video.setSurfaceCallback(newSurface -> {
            if (player != null) {
                try { player.setSurface(newSurface); }
                catch (IllegalStateException ignored) { }
            }
        });
        updateCameraPresentation();
        fullFit.setText(fillFrame ? R.string.fill : R.string.fit);
        videoPanel.post(() -> {
            ViewGroup.LayoutParams lp = videoPanel.getLayoutParams();
            int height = Math.round(videoPanel.getWidth() * 0.75f);
            if (height > 0 && lp.height != height) { lp.height = height; videoPanel.setLayoutParams(lp); }
        });
        main.post(tick);
        restoreLastFolder();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SCREEN_CAPTURE_PERMISSION) {
            if (resultCode != RESULT_OK || data == null) {
                restorePlaybackAfterConsent();
                askingForRecording = false;
                refreshRecordControls();
                toast(getString(R.string.record_cancelled));
                return;
            }
            restorePlaybackAfterConsent();
            Intent service = new Intent(this, ScreenRecorderService.class);
            service.setAction(ScreenRecorderService.ACTION_START);
            service.putExtra(ScreenRecorderService.EXTRA_RESULT_CODE, resultCode);
            service.putExtra(ScreenRecorderService.EXTRA_PERMISSION_DATA, data);
            try {
                startForegroundService(service);
            } catch (Exception e) {
                askingForRecording = false;
                refreshRecordControls();
                toast(getString(R.string.recording_error, e.getMessage()));
            }
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == OPEN_CLIP) {
            persistRead(uri, data);
            selectedClipIndex = -1;
            importClip(uri, nameOf(uri));
        } else if (requestCode == OPEN_FOLDER) {
            persistRead(uri, data);
            selectedFolder = uri;
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(PREF_FOLDER_URI, uri.toString()).apply();
            listFolder(uri);
        } else if (requestCode == SAVE_MOVIE) {
            saveMovie(uri);
        }
    }

    private void persistRead(Uri uri, Intent data) {
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) { }
    }

    private String nameOf(Uri uri) {
        String name = "grabacion.h264";
        try (Cursor cursor = getContentResolver().query(uri,
                new String[] {DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        } catch (Exception ignored) { }
        return name == null ? "grabacion.h264" : name;
    }

    /** Reabre una carpeta concedida expresamente por el usuario, sin solicitar permisos generales. */
    private void restoreLastFolder() {
        String saved = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(PREF_FOLDER_URI, null);
        if (saved == null) return;
        try {
            Uri uri = Uri.parse(saved);
            boolean allowed = false;
            for (UriPermission permission : getContentResolver().getPersistedUriPermissions()) {
                if (permission.isReadPermission() && uri.equals(permission.getUri())) {
                    allowed = true;
                    break;
                }
            }
            if (allowed) {
                selectedFolder = uri;
                listFolder(uri);
            } else {
                forgetFolder();
                setStatus(getString(R.string.folder_expired));
            }
        } catch (Exception e) {
            forgetFolder();
        }
    }

    private void forgetFolder() {
        selectedFolder = null;
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(PREF_FOLDER_URI).apply();
    }

    private void openClipAt(int index) {
        if (working || index < 0 || index >= clips.size()) return;
        selectedClipIndex = index;
        Clip clip = clips.get(index);
        importClip(clip.uri, clip.name);
    }

    private void moveClip(int direction) {
        if (working || clips.isEmpty()) return;
        if (selectedClipIndex < 0) {
            openClipAt(direction > 0 ? 0 : clips.size()-1);
            return;
        }
        int target = selectedClipIndex + direction;
        if (target >= 0 && target < clips.size()) openClipAt(target);
        else toast(getString(R.string.no_more_clips));
    }

    private void listFolder(Uri tree) {
        setBusy(true);
        setStatus(getString(R.string.scanning));
        jobs.submit(() -> {
            List<Clip> found = new ArrayList<>();
            try {
                String id = DocumentsContract.getTreeDocumentId(tree);
                scanTree(tree, id, 0, found);
                // Primero las grabaciones recientes; ante fechas ausentes, nombre descendente.
                found.sort((a, b) -> {
                    int cmp = Long.compare(b.modified, a.modified);
                    return cmp != 0 ? cmp : b.name.compareToIgnoreCase(a.name);
                });
                runOnUiThread(() -> {
                    clips.clear(); clips.addAll(found); fileAdapter.clear();
                    selectedClipIndex = -1;
                    for (Clip clip : found) fileAdapter.add(clip.name);
                    fileAdapter.notifyDataSetChanged();
                    setStatus(found.isEmpty() ? getString(R.string.no_clips)
                            : getString(R.string.clips_found, found.size()));
                    setBusy(false);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    forgetFolder();
                    clips.clear(); fileAdapter.clear();
                    setBusy(false);
                    setStatus(getString(R.string.folder_inaccessible));
                });
            }
        });
    }

    private void scanTree(Uri tree, String parentId, int depth, List<Clip> found) {
        if (depth > 4 || found.size() >= 500) return;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId);
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED};
        try (Cursor cursor = getContentResolver().query(children, columns, null, null, null)) {
            if (cursor == null) return;
            while (cursor.moveToNext() && found.size() < 500) {
                String id = cursor.getString(0);
                String name = cursor.getString(1);
                String mime = cursor.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    scanTree(tree, id, depth + 1, found);
                } else if (isSupported(name)) {
                    Uri item = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                    long modified = cursor.isNull(3) ? 0L : cursor.getLong(3);
                    found.add(new Clip(item, name, modified));
                }
            }
        }
    }

    private boolean isSupported(String name) {
        if (name == null) return false;
        String s = name.toLowerCase(Locale.ROOT);
        return s.endsWith(".h264") || s.endsWith(".264") || s.endsWith(".avc") ||
                s.endsWith(".mp4") || s.endsWith(".m4v");
    }

    private void importClip(Uri uri, String name) {
        if (!isSupported(name)) {
            toast(getString(R.string.invalid_format)); return;
        }
        final int fps = new int[] {25, 20, 30, 15}[fpsSpinner.getSelectedItemPosition()];
        currentFps = fps;
        displayName = name;
        releasePlayer();
        playableFile = null;
        setBusy(true);
        setStatus(getString(R.string.reading, name));
        jobs.submit(() -> {
            File folder = new File(getCacheDir(), "leapcam-work");
            if (!folder.exists() && !folder.mkdirs()) { fail(getString(R.string.temp_dir_fail)); return; }
            File raw = new File(folder, "original-video.bin");
            File mp4 = new File(folder, "video-reproducible.mp4");
            try {
                // Keep one processed video at a time, preventing unbounded phone storage use.
                raw.delete(); mp4.delete();
                try (InputStream input = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(raw)) {
                    if (input == null) throw new Exception(getString(R.string.usb_access_fail));
                    byte[] buffer = new byte[128 * 1024];
                    int read;
                    while ((read = input.read(buffer)) != -1) out.write(buffer, 0, read);
                }
                boolean isRaw = name.toLowerCase(Locale.ROOT).matches(".*\\.(h264|264|avc)$");
                if (isRaw) {
                    runOnUiThread(() -> setStatus(getString(R.string.converting_raw, fps)));
                    H264ToMp4.convert(raw, mp4, fps, percent -> {
                        if (percent % 10 == 0) runOnUiThread(() -> setStatus(getString(R.string.preparing_progress, percent)));
                    });
                    raw.delete();
                } else {
                    if (!raw.renameTo(mp4)) {
                        copyFile(raw, mp4);
                        raw.delete();
                    }
                }
                runOnUiThread(() -> {
                    playableFile = mp4;
                    setBusy(false);
                    setStatus(getString(R.string.ready, name, fps));
                    playFile(mp4);
                });
            } catch (Exception e) {
                mp4.delete(); raw.delete();
                fail(getString(R.string.video_prepare_fail, e.getMessage()));
            }
        });
    }

    private static void copyFile(File source, File dest) throws Exception {
        try (InputStream in = new FileInputStream(source); OutputStream out = new FileOutputStream(dest)) {
            byte[] buffer = new byte[131072]; int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
        }
    }

    private void playFile(File file) {
        releasePlayer();
        videoHint.setVisibility(View.GONE);
        try {
            player = new MediaPlayer();
            player.setDataSource(file.getAbsolutePath());
            Surface ready = video.getPlaybackSurface();
            if (ready != null) player.setSurface(ready);
            player.setOnPreparedListener(p -> {
                p.start();
                currentSpeed = 1f; speedButton.setText("1×"); fullSpeed.setText("1×");
                setStatus(getString(R.string.playing, displayName));
                updateCameraPresentation();
            });
            player.setOnCompletionListener(p -> playPause.setText(R.string.play));
            player.setOnErrorListener((p, what, extra) -> {
                setStatus(getString(R.string.decode_fail, what, extra));
                return true;
            });
            player.prepareAsync();
        } catch (Exception e) { fail(getString(R.string.open_fail, e.getMessage())); }
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.reset(); player.release(); } catch (Exception ignored) { }
            player = null;
        }
        seek.setProgress(0);
        clock.setText("00:00 / 00:00");
        playPause.setText(R.string.play);
        fullPlay.setText(R.string.play);
    }

    private void togglePlayback() {
        if (player == null) return;
        try { if (player.isPlaying()) player.pause(); else player.start(); }
        catch (IllegalStateException ignored) { }
    }

    private void cycleSpeed() {
        if (player == null) return;
        currentSpeed = (currentSpeed == 1f) ? 1.5f : (currentSpeed == 1.5f) ? 2f :
                (currentSpeed == 2f) ? 0.5f : 1f;
        try {
            boolean wasPlaying = player.isPlaying();
            PlaybackParams params = player.getPlaybackParams();
            params.setSpeed(currentSpeed);
            player.setPlaybackParams(params);
            if (!wasPlaying) player.pause();
            speedButton.setText(currentSpeed + "×");
            fullSpeed.setText(currentSpeed + "×");
        } catch (Exception e) { toast(getString(R.string.speed_unsupported)); }
    }

    private void selectView(int n) {
        quadrant = n;
        savePresentationPrefs();
        updateCameraPresentation();
    }

    private void updateCameraPresentation() {
        // Orden confirmado con las grabaciones reales: 0 delante, 1 detrás,
        // 2 derecha, 3 izquierda (cuadrantes TL, TR, BL, BR).
        String[] names = {getString(R.string.front_location), getString(R.string.back_location),
                getString(R.string.right_location), getString(R.string.left_location)};
        String[] simple = {getString(R.string.front), getString(R.string.back),
                getString(R.string.right), getString(R.string.left)};
        boolean single = quadrant >= 0;
        planarButton.setEnabled(single);
        planarStrength.setEnabled(single && planarEnabled);
        zoomStrength.setEnabled(single && planarEnabled);
        planarButton.setText(planarEnabled && single ? R.string.planar_on : R.string.planar_off);
        planarValue.setText(correctionPercent + "%");
        zoomValue.setText(zoomPercent + "%");
        fullFlat.setEnabled(single);
        fullFlat.setText(planarEnabled && single ? R.string.flat_short_on : R.string.flat_short_off);
        fullTitle.setText(single ? simple[quadrant] : getString(R.string.four_cameras));
        viewLabel.setText(single ? names[quadrant] + " · " +
                (planarEnabled ? getString(R.string.flat_approx) : getString(R.string.fisheye))
                : getString(R.string.four_cameras));
        video.setPresentation(quadrant, single && planarEnabled,
                correctionPercent / 100f, zoomPercent / 100f);
    }

    private void savePresentationPrefs() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(PREF_QUADRANT, quadrant)
                .putBoolean(PREF_FLAT, planarEnabled)
                .putInt(PREF_CORRECTION, correctionPercent)
                .putInt(PREF_ZOOM, zoomPercent)
                .putBoolean(PREF_FILL, fillFrame)
                .apply();
    }

    private void initializeLanguagePicker() {
        String[] names = {getString(R.string.system_language), "Español", "English",
                "Català", "Français", "Deutsch", "Italiano", "Română", "Português", "简体中文"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, names);
        languageSpinner.setAdapter(adapter);
        String current = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(PREF_LANGUAGE, "system");
        for (int i=0; i<LANGUAGE_TAGS.length; i++) {
            if (LANGUAGE_TAGS[i].equals(current)) {
                languageSpinner.setSelection(i);
                break;
            }
        }
        languageSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String target = LANGUAGE_TAGS[position];
                String current = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .getString(PREF_LANGUAGE, "system");
                if (!target.equals(current)) {
                    if (ScreenRecorderService.isRecording()) requestStopRecording();
                    getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                            .putString(PREF_LANGUAGE, target).apply();
                    recreate();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
    }

    private void refreshRecordControls() {
        if (fullRecord == null) return;
        boolean recording = ScreenRecorderService.isRecording();
        fullRecord.setText(recording ? R.string.stop_button : R.string.record_button);
        fullRecord.setEnabled(recording || (!working && !askingForRecording && player != null));
        if (fullPrev != null) fullPrev.setEnabled(!recording);
        if (fullNext != null) fullNext.setEnabled(!recording);
    }

    private void toggleScreenRecording() {
        if (ScreenRecorderService.isRecording()) {
            requestStopRecording();
            return;
        }
        if (!fullScreen || player == null) {
            toast(getString(R.string.open_first));
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.recording_permission_title)
                .setMessage(R.string.recording_permission_body)
                .setNegativeButton(R.string.cancel_button, (dialog, which) -> { })
                .setPositiveButton(R.string.continue_button, (dialog, which) -> {
                    try {
                        askingForRecording = true;
                        try { resumeAfterScreenConsent = player != null && player.isPlaying(); }
                        catch (IllegalStateException ignored) { resumeAfterScreenConsent = false; }
                        refreshRecordControls();
                        MediaProjectionManager manager = (MediaProjectionManager)
                                getSystemService(Context.MEDIA_PROJECTION_SERVICE);
                        startActivityForResult(manager.createScreenCaptureIntent(), SCREEN_CAPTURE_PERMISSION);
                    } catch (Exception e) {
                        askingForRecording = false;
                        refreshRecordControls();
                        toast(getString(R.string.recording_error, e.getMessage()));
                    }
                })
                .show();
    }

    private void restorePlaybackAfterConsent() {
        if (resumeAfterScreenConsent) {
            resumeAfterScreenConsent = false;
            main.postDelayed(() -> {
                if (player != null && fullScreen) {
                    try { player.start(); } catch (IllegalStateException ignored) { }
                }
            }, 350L);
        }
    }

    private void requestStopRecording() {
        if (!ScreenRecorderService.isRecording()) return;
        Intent stop = new Intent(this, ScreenRecorderService.class);
        stop.setAction(ScreenRecorderService.ACTION_STOP);
        startService(stop);
    }

    private void saveScreenshot() {
        if (player == null) { toast(getString(R.string.play_first)); return; }
        video.requestScreenshot(this::storeScreenshot);
    }

    private void storeScreenshot(Bitmap bmp) {
        if (bmp == null) { toast(getString(R.string.capture_failed)); return; }
        String[] cameraCodes = {"Front", "Rear", "Right", "Left"};
        String camera = quadrant < 0 ? "All" : cameraCodes[quadrant];
        String filename = "LeapCam_C10_" + camera + "_" +
                new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT)
                        .format(new Date()) + ".jpg";
        Uri result = null;
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, filename);
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            values.put(MediaStore.Images.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/LeapCamC10");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
            result = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (result == null) throw new Exception(getString(R.string.create_capture_failed));
            try (OutputStream out = getContentResolver().openOutputStream(result)) {
                if (out == null || !bmp.compress(Bitmap.CompressFormat.JPEG, 95, out))
                    throw new Exception(getString(R.string.jpg_failed));
            }
            values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0);
            getContentResolver().update(result, values, null, null);
            toast(getString(R.string.capture_saved));
        } catch (Exception e) {
            if (result != null) getContentResolver().delete(result, null, null);
            toast(getString(R.string.capture_save_error, e.getMessage()));
        } finally { bmp.recycle(); }
    }

    private void requestExport() {
        if (playableFile == null || !playableFile.exists()) {
            toast(getString(R.string.select_clip)); return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("video/mp4");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        String base = displayName.replaceFirst("(?i)\\.(h264|264|avc|mp4|m4v)$", "");
        intent.putExtra(Intent.EXTRA_TITLE, base + ".mp4");
        startActivityForResult(intent, SAVE_MOVIE);
    }

    private void saveMovie(Uri target) {
        if (playableFile == null || !playableFile.exists()) return;
        File source = playableFile;
        setBusy(true);
        setStatus(getString(R.string.exporting));
        jobs.submit(() -> {
            try (InputStream in = new FileInputStream(source);
                 OutputStream out = getContentResolver().openOutputStream(target, "w")) {
                if (out == null) throw new Exception(getString(R.string.output_write_error));
                byte[] buffer = new byte[131072]; int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                runOnUiThread(() -> {
                    setBusy(false); setStatus(getString(R.string.exported));
                    toast(getString(R.string.mp4_saved));
                });
            } catch (Exception e) { fail(getString(R.string.export_error, e.getMessage())); }
        });
    }

    private void setBusy(boolean yes) {
        working = yes;
        if (loading != null) loading.setVisibility(yes ? View.VISIBLE : View.GONE);
        if (fileButton != null) fileButton.setEnabled(!yes);
        if (folderButton != null) folderButton.setEnabled(!yes);
        if (fileList != null) fileList.setEnabled(!yes);
        if (exportButton != null) exportButton.setEnabled(!yes);
        if (previousClip != null) previousClip.setEnabled(!yes);
        if (nextClip != null) nextClip.setEnabled(!yes);
        if (refreshFolder != null) refreshFolder.setEnabled(!yes);
        refreshRecordControls();
    }
    private void setStatus(String message) { status.setText(message); }
    private void fail(String message) {
        runOnUiThread(() -> { setBusy(false); setStatus(message); toast(message); });
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    private String formatTime(int milli) {
        int sec = Math.max(0, milli / 1000);
        return String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60);
    }
    private SeekBar.OnSeekBarChangeListener createSeekListener() {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar,int value,boolean byUser) {
                if (byUser && player!=null) {
                    try {
                        String time=formatTime(player.getDuration()*value/1000)
                                + " / " + formatTime(player.getDuration());
                        clock.setText(time);
                        fullClock.setText(time);
                    } catch (IllegalStateException ignored) { }
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {
                seeking=true;
                main.removeCallbacks(hideFullHud);
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (player!=null) {
                    try { player.seekTo((int)(player.getDuration()*bar.getProgress()/1000L)); }
                    catch (IllegalStateException ignored) { }
                }
                seeking=false;
                if (fullScreen) showFullscreenHud();
            }
        };
    }

    private void enterFullScreen() {
        if (fullScreen) return;
        if (player==null) { toast(getString(R.string.open_first)); return; }
        fullScreen=true;
        savedPanelParams=new LinearLayout.LayoutParams(
                (LinearLayout.LayoutParams)videoPanel.getLayoutParams());
        savedPadding=new int[]{contentLayout.getPaddingLeft(),contentLayout.getPaddingTop(),
                contentLayout.getPaddingRight(),contentLayout.getPaddingBottom()};
        savedVisibility.clear();
        for (int i=0;i<contentLayout.getChildCount();i++) {
            View child=contentLayout.getChildAt(i);
            savedVisibility.put(child,child.getVisibility());
            if (child!=videoPanel) child.setVisibility(View.GONE);
        }
        contentLayout.setPadding(0,0,0,0);
        videoPanel.setPadding(0,0,0,0);
        viewLabel.setVisibility(View.GONE);
        fullScreenButton.setVisibility(View.GONE);
        rootScroll.setVerticalScrollBarEnabled(false);
        video.setFillFrame(fillFrame);
        showFullscreenHud();
        setFullscreenUi(true);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        videoPanel.post(this::resizeFullScreenPanel);
    }

    private void resizeFullScreenPanel() {
        if (!fullScreen) return;
        DisplayMetrics metrics=new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(metrics);
        LinearLayout.LayoutParams params=(LinearLayout.LayoutParams) videoPanel.getLayoutParams();
        params.setMargins(0,0,0,0);
        params.height=Math.max(1,metrics.heightPixels);
        videoPanel.setLayoutParams(params);
        video.requestLayout();
    }

    private void exitFullScreen() {
        if (!fullScreen) return;
        requestStopRecording();
        fullScreen=false;
        main.removeCallbacks(hideFullHud);
        setFullscreenHud(false);
        video.setFillFrame(false);
        contentLayout.setPadding(savedPadding[0],savedPadding[1],savedPadding[2],savedPadding[3]);
        for (Map.Entry<View,Integer> entry : savedVisibility.entrySet())
            entry.getKey().setVisibility(entry.getValue());
        if (savedPanelParams!=null) videoPanel.setLayoutParams(
                new LinearLayout.LayoutParams(savedPanelParams));
        viewLabel.setVisibility(View.VISIBLE);
        fullScreenButton.setVisibility(View.VISIBLE);
        rootScroll.setVerticalScrollBarEnabled(true);
        setFullscreenUi(false);
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        videoPanel.post(this::resizePortraitPanel);
    }

    private void resizePortraitPanel() {
        if (fullScreen || videoPanel.getWidth() <= 0) return;
        ViewGroup.LayoutParams lp = videoPanel.getLayoutParams();
        int height = Math.round(videoPanel.getWidth() * .75f);
        if (lp.height != height) {
            lp.height = height;
            videoPanel.setLayoutParams(lp);
        }
    }

    private void setFullscreenUi(boolean enabled) {
        getWindow().getDecorView().setSystemUiVisibility(enabled
                ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                : View.SYSTEM_UI_FLAG_VISIBLE);
    }

    private void setFullscreenHud(boolean show) {
        fullToolbar.setVisibility(show && fullScreen?View.VISIBLE:View.GONE);
        fullBottom.setVisibility(show && fullScreen?View.VISIBLE:View.GONE);
    }

    private void showFullscreenHud() {
        if (!fullScreen) return;
        setFullscreenHud(true);
        main.removeCallbacks(hideFullHud);
        main.postDelayed(hideFullHud,5000L);
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (fullScreen) videoPanel.post(this::resizeFullScreenPanel);
        else videoPanel.post(this::resizePortraitPanel);
    }

    @Override public void onBackPressed() {
        if (fullScreen) exitFullScreen();
        else super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        if (video != null) video.onResume();
        refreshRecordControls();
    }
    @Override protected void onPause() {
        if (player != null) {
            try { if (player.isPlaying()) player.pause(); }
            catch (IllegalStateException ignored) { }
        }
        if (video != null) video.onPause();
        super.onPause();
    }
    @Override protected void onStop() {
        // Stop recording when the user leaves LeapCam: never keep capturing other apps.
        if (ScreenRecorderService.isRecording() && !isChangingConfigurations()) requestStopRecording();
        super.onStop();
    }
    @Override protected void onDestroy() {
        try { unregisterReceiver(recordingEvents); } catch (Exception ignored) { }
        main.removeCallbacks(tick);
        main.removeCallbacks(hideFullHud);
        jobs.shutdownNow();
        releasePlayer();
        video.dispose();
        super.onDestroy();
    }
}

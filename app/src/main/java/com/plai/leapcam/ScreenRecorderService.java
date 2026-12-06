package com.plai.leapcam;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Consent-based, offline screen recorder for the enlarged camera view.
 * Records the actual DISPLAY (including UI if the user shows the controls),
 * not the original four-camera H.264 file. No audio, no network requests.
 * Android 14+: a fresh system consent token is required for every session.
 */
public final class ScreenRecorderService extends Service {
    public static final String ACTION_START = "com.plai.leapcam.SCREEN_RECORD_START";
    public static final String ACTION_STOP = "com.plai.leapcam.SCREEN_RECORD_STOP";
    public static final String ACTION_STATE = "com.plai.leapcam.SCREEN_RECORD_STATE";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_PERMISSION_DATA = "permission_data";
    public static final String EXTRA_RECORDING = "recording";
    public static final String EXTRA_SAVED = "saved";
    public static final String EXTRA_ERROR = "error";

    private static final String CHANNEL_ID = "leapcam_recording";
    private static final int NOTICE_ID = 425;
    private static volatile boolean active = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private MediaRecorder recorder;
    private ParcelFileDescriptor outputDescriptor;
    private Uri outputUri;
    private boolean startedRecorder = false;
    private boolean stopping = false;

    public static boolean isRecording() { return active; }

    @Override protected void attachBaseContext(Context base) {
        String tag = base.getSharedPreferences("leapcam_settings", Context.MODE_PRIVATE)
                .getString("language", "system");
        if ("system".equals(tag)) {
            super.attachBaseContext(base);
        } else {
            Configuration configuration = new Configuration(base.getResources().getConfiguration());
            configuration.setLocale(Locale.forLanguageTag(tag));
            super.attachBaseContext(base.createConfigurationContext(configuration));
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_STOP.equals(intent.getAction())) {
            finishRecording();
            return START_NOT_STICKY;
        }
        if (ACTION_START.equals(intent.getAction())) {
            if (active || startedRecorder) {
                announce(true, false, null);
                return START_NOT_STICKY;
            }
            int code = intent.getIntExtra(EXTRA_RESULT_CODE, -1);
            Intent permissionData;
            if (Build.VERSION.SDK_INT >= 33) {
                permissionData = intent.getParcelableExtra(EXTRA_PERMISSION_DATA, Intent.class);
            } else {
                permissionData = intent.getParcelableExtra(EXTRA_PERMISSION_DATA);
            }
            if (code != android.app.Activity.RESULT_OK || permissionData == null) {
                announce(false, false, "Screen capture permission missing");
                stopSelf();
                return START_NOT_STICKY;
            }
            try {
                beginRecording(code, permissionData);
            } catch (Exception e) {
                finishInternal(false, e.getMessage());
            }
        }
        return START_NOT_STICKY;
    }

    private void beginRecording(int resultCode, Intent permissionData) throws Exception {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL_ID,
                getString(R.string.recording_channel), NotificationManager.IMPORTANCE_LOW));

        Intent stopIntent = new Intent(this, ScreenRecorderService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.recording_notif))
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,
                        getString(R.string.stop_button), stopPending).build())
                .build();
        startForeground(NOTICE_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);

        DisplayMetrics display = new DisplayMetrics();
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        wm.getDefaultDisplay().getRealMetrics(display);
        int screenWidth = Math.max(display.widthPixels, display.heightPixels);
        int screenHeight = Math.min(display.widthPixels, display.heightPixels);
        // H.264 hardware encoders on common phones support these aligned sizes.
        float scale = Math.min(1f, 1920f / screenWidth);
        int width = Math.max(320, ((int) (screenWidth * scale) / 16) * 16);
        int height = Math.max(240, ((int) (screenHeight * scale) / 16) * 16);

        String filename = "LeapCam_C10_Screen_" +
                new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date()) + ".mp4";
        ContentValues metadata = new ContentValues();
        metadata.put(MediaStore.Video.Media.DISPLAY_NAME, filename);
        metadata.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        metadata.put(MediaStore.Video.Media.RELATIVE_PATH,
                Environment.DIRECTORY_MOVIES + "/LeapCamC10");
        metadata.put(MediaStore.Video.Media.IS_PENDING, 1);
        outputUri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, metadata);
        if (outputUri == null) throw new IllegalStateException("MediaStore insert returned null");
        outputDescriptor = getContentResolver().openFileDescriptor(outputUri, "w");
        if (outputDescriptor == null) throw new IllegalStateException("MediaStore output is unavailable");

        recorder = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(this) : new MediaRecorder();
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        recorder.setVideoSize(width, height);
        recorder.setVideoFrameRate(24);
        recorder.setVideoEncodingBitRate(4_000_000);
        recorder.setOutputFile(outputDescriptor.getFileDescriptor());
        recorder.prepare();

        MediaProjectionManager manager = (MediaProjectionManager)
                getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        projection = manager.getMediaProjection(resultCode, permissionData);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() {
                // Android/user can revoke screen capture at any moment.
                handler.post(() -> finishRecording());
            }
        }, handler);
        virtualDisplay = projection.createVirtualDisplay("LeapCam C10",
                width, height, display.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                recorder.getSurface(), null, handler);
        if (virtualDisplay == null) throw new IllegalStateException("Virtual display not created");
        recorder.start();
        startedRecorder = true;
        active = true;
        announce(true, false, null);
    }

    private void finishRecording() { finishInternal(true, null); }

    private void finishInternal(boolean save, String error) {
        if (stopping) return;
        stopping = true;
        active = false;
        boolean success = save && startedRecorder;
        if (recorder != null) {
            if (startedRecorder) {
                try { recorder.stop(); }
                catch (RuntimeException e) { success = false; error = e.getMessage(); }
            }
            try { recorder.reset(); recorder.release(); }
            catch (RuntimeException ignored) { }
            recorder = null;
        }
        startedRecorder = false;
        if (virtualDisplay != null) { virtualDisplay.release(); virtualDisplay = null; }
        if (projection != null) {
            projection.stop();
            projection = null;
        }
        if (outputDescriptor != null) {
            try { outputDescriptor.close(); }
            catch (Exception ignored) { }
            outputDescriptor = null;
        }
        if (outputUri != null) {
            try {
                if (success) {
                    ContentValues visible = new ContentValues();
                    visible.put(MediaStore.Video.Media.IS_PENDING, 0);
                    getContentResolver().update(outputUri, visible, null, null);
                } else {
                    getContentResolver().delete(outputUri, null, null);
                }
            } catch (Exception e) { success = false; error = e.getMessage(); }
            outputUri = null;
        }
        announce(false, success, success ? null : error);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void announce(boolean recording, boolean saved, String error) {
        Intent status = new Intent(ACTION_STATE);
        status.setPackage(getPackageName());
        status.putExtra(EXTRA_RECORDING, recording);
        status.putExtra(EXTRA_SAVED, saved);
        if (error != null) status.putExtra(EXTRA_ERROR, error);
        sendBroadcast(status);
    }

    @Override public void onDestroy() {
        if (!stopping && (projection != null || recorder != null)) finishInternal(false, "Recording interrupted");
        active = false;
        super.onDestroy();
    }
}

package com.example.screenreader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.nio.ByteBuffer;
import java.util.Locale;

public class ScreenReaderService extends Service implements TextToSpeech.OnInitListener {

    public static boolean isServiceRunning = false;
    private static final String CHANNEL_ID = "ScreenReaderChannel";
    private static final int NOTIFICATION_ID = 1;
    private static final String TAG = "ScreenReaderService";

    private WindowManager windowManager;
    private View floatingBubbleView;
    private RectOverlayView rectOverlayView;
    private View ttsPopupView;

    private MediaProjectionManager projectionManager;
    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;

    private TextRecognizer textRecognizer;
    private TextToSpeech textToSpeech;
    private boolean isTtsInitialized = false;

    private int screenWidth;
    private int screenHeight;
    private int screenDensity;

    private Handler backgroundHandler;
    private HandlerThread backgroundThread;

    @Override
    public void onCreate() {
        super.onCreate();
        isServiceRunning = true;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        projectionManager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        textToSpeech = new TextToSpeech(this, this);

        backgroundThread = new HandlerThread("ImageProcessingThread");
        backgroundThread.start();
        backgroundHandler = new Handler(backgroundThread.getLooper());

        createNotificationChannel();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, createNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIFICATION_ID, createNotification());
        }

        DisplayMetrics metrics = getResources().getDisplayMetrics();
        screenWidth = metrics.widthPixels;
        screenHeight = metrics.heightPixels;
        screenDensity = metrics.densityDpi;

        showFloatingBubble();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            int resultCode = intent.getIntExtra("RESULT_CODE", -1);
            Intent data = intent.getParcelableExtra("DATA");
            if (resultCode != -1 && data != null) {
                mediaProjection = projectionManager.getMediaProjection(resultCode, data);

                mediaProjection.registerCallback(new MediaProjection.Callback() {
                    @Override
                    public void onStop() {
                        super.onStop();
                        if (mediaProjection != null) {
                            mediaProjection = null;
                            stopSelf();
                        }
                    }
                }, null);
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        isServiceRunning = false;
        if (floatingBubbleView != null && floatingBubbleView.getParent() != null) windowManager.removeView(floatingBubbleView);
        if (rectOverlayView != null && rectOverlayView.getParent() != null) windowManager.removeView(rectOverlayView);
        if (ttsPopupView != null && ttsPopupView.getParent() != null) windowManager.removeView(ttsPopupView);
        if (textToSpeech != null) {
            textToSpeech.stop();
            textToSpeech.shutdown();
        }
        stopCapture();
        if (mediaProjection != null) {
            mediaProjection.stop();
            mediaProjection = null;
        }
        if (backgroundThread != null) {
            backgroundThread.quitSafely();
            backgroundThread = null;
            backgroundHandler = null;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            int result = textToSpeech.setLanguage(Locale.getDefault());
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.e(TAG, "TTS Language not supported");
            } else {
                isTtsInitialized = true;
            }
        } else {
            Log.e(TAG, "TTS Initialization failed");
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Screen Reader Service",
                    NotificationManager.IMPORTANCE_DEFAULT
            );
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification createNotification() {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, notificationIntent, PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Screen Reader Active")
                .setContentText("Tap the bubble to read screen text")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pendingIntent)
                .build();
    }

    private void showFloatingBubble() {
        floatingBubbleView = LayoutInflater.from(this).inflate(R.layout.floating_bubble, null);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );

        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 0;
        params.y = 100;

        floatingBubbleView.setOnClickListener(v -> startScreenCapture());

        floatingBubbleView.setOnTouchListener(new View.OnTouchListener() {
            private int initialX;
            private int initialY;
            private float initialTouchX;
            private float initialTouchY;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        initialX = params.x;
                        initialY = params.y;
                        initialTouchX = event.getRawX();
                        initialTouchY = event.getRawY();
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (Math.abs(event.getRawX() - initialTouchX) < 10 && Math.abs(event.getRawY() - initialTouchY) < 10) {
                             v.performClick();
                        }
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        params.x = initialX + (int) (event.getRawX() - initialTouchX);
                        params.y = initialY + (int) (event.getRawY() - initialTouchY);
                        windowManager.updateViewLayout(floatingBubbleView, params);
                        return true;
                }
                return false;
            }
        });

        windowManager.addView(floatingBubbleView, params);
    }

    private void startScreenCapture() {
        if (mediaProjection == null) {
            Toast.makeText(this, "Media Projection not initialized", Toast.LENGTH_SHORT).show();
            return;
        }

        stopCapture();

        imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 1);

        virtualDisplay = mediaProjection.createVirtualDisplay("ScreenCapture",
                screenWidth, screenHeight, screenDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.getSurface(), null, null);

        imageReader.setOnImageAvailableListener(reader -> {
            Image image = null;
            try {
                image = reader.acquireLatestImage();
                if (image != null) {
                    final Bitmap bitmap = imageToBitmap(image);
                    stopCapture();
                    new Handler(Looper.getMainLooper()).post(() -> processImage(bitmap));
                }
            } catch (Exception e) {
                Log.e(TAG, "Error acquiring image", e);
            } finally {
                if (image != null) image.close();
            }
        }, backgroundHandler);
    }

    private void stopCapture() {
        if (virtualDisplay != null) {
            virtualDisplay.release();
            virtualDisplay = null;
        }
        if (imageReader != null) {
            imageReader.close();
            imageReader = null;
        }
    }

    private Bitmap imageToBitmap(Image image) {
        Image.Plane[] planes = image.getPlanes();
        ByteBuffer buffer = planes[0].getBuffer();
        int pixelStride = planes[0].getPixelStride();
        int rowStride = planes[0].getRowStride();

        Bitmap bitmap = Bitmap.createBitmap(rowStride / pixelStride, screenHeight, Bitmap.Config.ARGB_8888);
        bitmap.copyPixelsFromBuffer(buffer);
        return Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight);
    }

    private void processImage(Bitmap bitmap) {
        InputImage image = InputImage.fromBitmap(bitmap, 0);
        textRecognizer.process(image)
                .addOnSuccessListener(this::showTextOverlay)
                .addOnFailureListener(e -> Toast.makeText(this, "Text recognition failed", Toast.LENGTH_SHORT).show());
    }

    private void showTextOverlay(Text text) {
        if (rectOverlayView == null) {
            rectOverlayView = new RectOverlayView(this);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
            );
            windowManager.addView(rectOverlayView, params);
        } else {
             if (rectOverlayView.getParent() == null) {
                 WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                );
                windowManager.addView(rectOverlayView, params);
             }
        }
        rectOverlayView.setTextBlocks(text);
        rectOverlayView.setVisibility(View.VISIBLE);
    }

    private void showTtsPopup(String text) {
        if (ttsPopupView == null) {
            ttsPopupView = LayoutInflater.from(this).inflate(R.layout.tts_popup, null);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.CENTER;
            windowManager.addView(ttsPopupView, params);
        } else {
             if (ttsPopupView.getParent() == null) {
                 WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT
                );
                params.gravity = Gravity.CENTER;
                windowManager.addView(ttsPopupView, params);
             }
             ttsPopupView.setVisibility(View.VISIBLE);
        }

        TextView selectedTextView = ttsPopupView.findViewById(R.id.selected_text);
        selectedTextView.setText(text);

        ImageButton btnSpeak = ttsPopupView.findViewById(R.id.btn_speak);
        ProgressBar loadingSpinner = ttsPopupView.findViewById(R.id.loading_spinner);
        Button btnClose = ttsPopupView.findViewById(R.id.btn_close);

        btnSpeak.setVisibility(View.VISIBLE);
        loadingSpinner.setVisibility(View.GONE);

        btnSpeak.setOnClickListener(v -> {
            if (isTtsInitialized) {
                loadingSpinner.setVisibility(View.VISIBLE);
                btnSpeak.setVisibility(View.INVISIBLE);

                textToSpeech.speak(text, TextToSpeech.QUEUE_FLUSH, null, "TTS_ID");

                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                     loadingSpinner.setVisibility(View.GONE);
                     btnSpeak.setVisibility(View.VISIBLE);
                }, 1000);
            } else {
                Toast.makeText(this, "TTS not ready", Toast.LENGTH_SHORT).show();
            }
        });

        btnClose.setOnClickListener(v -> {
            ttsPopupView.setVisibility(View.GONE);
            if (rectOverlayView != null) {
                rectOverlayView.setVisibility(View.GONE);
            }
        });
    }

    private class RectOverlayView extends View {
        private Text text;
        private Paint paint;

        public RectOverlayView(Context context) {
            super(context);
            paint = new Paint();
            paint.setColor(Color.parseColor("#80FF9800"));
            paint.setStyle(Paint.Style.FILL);
        }

        public void setTextBlocks(Text text) {
            this.text = text;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (text == null) return;

            for (Text.TextBlock block : text.getTextBlocks()) {
                Rect rect = block.getBoundingBox();
                if (rect != null) {
                    canvas.drawRect(rect, paint);
                }
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                if (text != null) {
                    int x = (int) event.getX();
                    int y = (int) event.getY();
                    for (Text.TextBlock block : text.getTextBlocks()) {
                        Rect rect = block.getBoundingBox();
                        if (rect != null && rect.contains(x, y)) {
                            showTtsPopup(block.getText());
                            return true;
                        }
                    }
                }
                this.setVisibility(View.GONE);
                return true;
            }
            return super.onTouchEvent(event);
        }
    }
}

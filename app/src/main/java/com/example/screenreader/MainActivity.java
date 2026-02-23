package com.example.screenreader;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;
import android.widget.ToggleButton;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {

    private MediaProjectionManager mProjectionManager;
    private ToggleButton mToggleButton;

    private final ActivityResultLauncher<Intent> mediaProjectionLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    startScreenReaderService(result.getResultCode(), result.getData());
                } else {
                    Toast.makeText(this, "Media Projection permission denied", Toast.LENGTH_SHORT).show();
                    mToggleButton.setChecked(false);
                }
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        mProjectionManager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        mToggleButton = findViewById(R.id.toggleService);

        mToggleButton.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                if (!Settings.canDrawOverlays(this)) {
                    requestOverlayPermission();
                    buttonView.setChecked(false);
                } else {
                    requestMediaProjection();
                }
            } else {
                stopScreenReaderService();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ScreenReaderService.isServiceRunning) {
             mToggleButton.setChecked(true);
        }
    }

    private void requestOverlayPermission() {
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        startActivity(intent);
        Toast.makeText(this, "Please grant overlay permission", Toast.LENGTH_LONG).show();
    }

    private void requestMediaProjection() {
        if (mProjectionManager != null) {
            mediaProjectionLauncher.launch(mProjectionManager.createScreenCaptureIntent());
        }
    }

    private void startScreenReaderService(int resultCode, Intent data) {
        Intent serviceIntent = new Intent(this, ScreenReaderService.class);
        serviceIntent.putExtra("RESULT_CODE", resultCode);
        serviceIntent.putExtra("DATA", data);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }

    private void stopScreenReaderService() {
        Intent serviceIntent = new Intent(this, ScreenReaderService.class);
        stopService(serviceIntent);
    }
}

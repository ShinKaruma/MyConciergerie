package com.ShinKaruma.conciergerie;

import android.Manifest;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.notifications.RentalReminders;

public class MainActivity extends AppCompatActivity {
    private final ActivityResultLauncher<String> notificationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    RentalReminders.ensureScheduled(this);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.mainContainer), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.mainContainer, new HomeFragment())
                    .commit();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        requestNotificationPermission();
        RentalReminders.ensureScheduled(this);
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                || !SessionManager.getInstance(this).hasValidAccessToken()) {
            return;
        }

        SharedPreferences preferences = getSharedPreferences("notification_permissions", MODE_PRIVATE);
        if (!preferences.getBoolean("asked_for_reminders", false)) {
            preferences.edit().putBoolean("asked_for_reminders", true).apply();
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }
}

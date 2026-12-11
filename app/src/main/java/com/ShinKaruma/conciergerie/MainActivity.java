package com.ShinKaruma.conciergerie;

import android.Manifest;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.User;
import com.ShinKaruma.conciergerie.sync.BusinessSync;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import com.ShinKaruma.conciergerie.notifications.RentalReminders;

public class MainActivity extends AccountProtectedActivity {
    private Call<User> sessionCheck;
    private boolean watchingNetwork;
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        private boolean validated;

        @Override
        public void onAvailable(Network network) {
            validated = false;
            runOnUiThread(() -> checkSessionOnReconnect());
        }

        @Override
        public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
            boolean available = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            if (available && !validated) runOnUiThread(() -> checkSessionOnReconnect());
            validated = available;
        }
    };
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

        SessionManager sessions = SessionManager.getInstance(this);
        sessions.observeActiveSession().observe(this, generation -> {
            if (generation != null && sessions.isSessionActive(generation)) {
                BusinessSync.schedule(this);
                BusinessSync.request(this);
            }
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
        if (!isFinishing()) {
            watchingNetwork = true;
            getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(networkCallback);
        }
    }

    @Override
    protected void onStop() {
        if (watchingNetwork) {
            watchingNetwork = false;
            getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networkCallback);
        }
        if (sessionCheck != null) {
            sessionCheck.cancel();
            sessionCheck = null;
        }
        super.onStop();
    }

    private void checkSessionOnReconnect() {
        SessionManager sessions = SessionManager.getInstance(this);
        if (!watchingNetwork || sessionCheck != null || sessions.hasLocalSession()
                || !sessions.hasCredentials() || !BusinessSync.isOnline(this)) return;

        long generation = sessions.getSessionGeneration();
        sessionCheck = APIClient.createApi(this).getMe();
        sessionCheck.enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<User> call, Response<User> response) {
                if (sessionCheck != call) return;
                sessionCheck = null;
                if (response.isSuccessful()) sessions.setCurrentUser(generation, response.body());
            }

            @Override
            public void onFailure(Call<User> call, Throwable error) {
                if (sessionCheck == call) sessionCheck = null;
            }
        });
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

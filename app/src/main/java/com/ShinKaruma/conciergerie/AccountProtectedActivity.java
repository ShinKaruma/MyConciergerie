package com.ShinKaruma.conciergerie;

import android.app.Activity;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.Intent;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.sync.BusinessSync;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

/** Protects account screens when opening or returning to the app. */
public abstract class AccountProtectedActivity extends AppCompatActivity {
    private static long unlockedGeneration = Long.MIN_VALUE;
    private static int startedScreens;

    private SessionManager sessions;
    private long generation;
    private FrameLayout content;
    private View gate;
    private int[] previousVisibility;
    private boolean prompting;
    private boolean leaving;
    private boolean syncing;
    private CancellationSignal biometric;
    private Dialog offlineBlocker;
    private boolean resumed;
    private final Handler offlineTimer = new Handler(Looper.getMainLooper());
    private final Runnable offlineTick = this::checkOfflineAccess;

    private final ActivityResultLauncher<Intent> credential = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                prompting = false;
                if (result.getResultCode() == Activity.RESULT_OK) {
                    unlock();
                }
            });

    private final ActivityResultLauncher<Intent> settings = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> updateGate());

    @Override
    protected void onCreate(Bundle state) {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        super.onCreate(state);
        sessions = SessionManager.getInstance(this);
        generation = sessions.getSessionGeneration();
        sessions.observeOnlineVerification().observe(this, verified -> checkOfflineAccess());
        sessions.observeActiveSession().observe(this, active -> {
            if (!sessions.isGenerationCurrent(generation)) {
                openSignIn();
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        startedScreens++;
        if (!sessions.hasCredentials() || !sessions.isGenerationCurrent(generation)) {
            showGate();
            openSignIn();
            return;
        }
        updateGate();
        BusinessSync.enterForeground(this);
        syncing = true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        checkOfflineAccess();
    }

    @Override
    protected void onPause() {
        resumed = false;
        offlineTimer.removeCallbacks(offlineTick);
        hideOfflineBlocker();
        super.onPause();
    }

    @Override
    protected void onStop() {
        if (syncing) {
            syncing = false;
            BusinessSync.leaveForeground();
        }
        if (--startedScreens == 0) {
            unlockedGeneration = Long.MIN_VALUE;
        }
        // Hide the screen before a later foreground transition can draw it.
        showGate();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (biometric != null) {
            biometric.cancel();
            biometric = null;
        }
        super.onDestroy();
    }

    private void checkOfflineAccess() {
        offlineTimer.removeCallbacks(offlineTick);
        if (!resumed || leaving || !sessions.isGenerationCurrent(generation)) return;

        updateGate();
        int remaining = sessions.takeOfflineWarningMinutes();
        if (remaining > 0) {
            Toast.makeText(this, getString(R.string.offline_access_warning, remaining / 60, remaining % 60),
                    Toast.LENGTH_LONG).show();
        }
        offlineTimer.postDelayed(offlineTick, sessions.nextOfflineCheckDelay());
    }

    private void updateGate() {
        if (sessions.requiresOnlineVerification()) {
            showGate();
            if (resumed) showOfflineBlocker();
            return;
        }

        hideOfflineBlocker();
        if (unlockedGeneration == generation && deviceGuard().isDeviceSecure()) {
            hideGate();
            return;
        }

        showGate();
        TextView message = gate.findViewById(R.id.localLockMessage);
        MaterialButton unlock = gate.findViewById(R.id.localLockUnlock);
        boolean secure = deviceGuard().isDeviceSecure();
        message.setText(secure ? R.string.local_lock_message : R.string.local_lock_setup_message);
        unlock.setText(secure ? R.string.local_lock_unlock : R.string.local_lock_setup);
    }

    private void showGate() {
        if (gate != null) return;
        content = findViewById(android.R.id.content);
        if (content == null) return;

        previousVisibility = new int[content.getChildCount()];
        for (int i = 0; i < previousVisibility.length; i++) {
            View view = content.getChildAt(i);
            previousVisibility[i] = view.getVisibility();
            view.setVisibility(View.INVISIBLE);
        }

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        panel.setPadding(padding, padding, padding, padding);
        panel.setBackgroundColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface, 0));
        panel.setClickable(true);

        TextView message = new TextView(this);
        message.setId(R.id.localLockMessage);
        message.setGravity(Gravity.CENTER);
        message.setPadding(0, 0, 0, padding);
        message.setText(R.string.local_lock_message);
        message.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        panel.addView(message);
        MaterialButton unlock = new MaterialButton(this);
        unlock.setId(R.id.localLockUnlock);
        unlock.setText(R.string.local_lock_unlock);
        unlock.setOnClickListener(v -> authenticate());
        panel.addView(unlock);
        MaterialButton signOut = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        signOut.setText(R.string.logout);
        signOut.setOnClickListener(v -> confirmSignOut());
        panel.addView(signOut);

        gate = panel;
        content.addView(panel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void hideGate() {
        if (gate == null) return;
        content.removeView(gate);
        gate = null;
        for (int i = 0; i < previousVisibility.length; i++) {
            content.getChildAt(i).setVisibility(previousVisibility[i]);
        }
    }

    private void showOfflineBlocker() {
        if (offlineBlocker != null || isFinishing()) return;

        // This window also covers an edit dialog that was open when the 24-hour limit elapsed.
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_NoActionBar);
        dialog.setCancelable(false);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        panel.setPadding(padding, padding, padding, padding);
        panel.setBackgroundColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface, 0));

        TextView message = new TextView(this);
        message.setGravity(Gravity.CENTER);
        message.setPadding(0, 0, 0, padding);
        message.setText(R.string.offline_access_expired);
        message.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        panel.addView(message);
        MaterialButton retry = new MaterialButton(this);
        retry.setText(R.string.offline_access_retry);
        retry.setOnClickListener(v -> {
            if (BusinessSync.isOnline(this)) {
                BusinessSync.request(this);
            } else {
                Toast.makeText(this, R.string.sync_offline, Toast.LENGTH_SHORT).show();
            }
        });
        panel.addView(retry);
        MaterialButton signOut = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        signOut.setText(R.string.logout);
        signOut.setOnClickListener(v -> confirmSignOut());
        panel.addView(signOut);
        dialog.setContentView(panel);
        offlineBlocker = dialog;
        dialog.show();
        dialog.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
    }

    private void confirmSignOut() {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setMessage(R.string.local_lock_confirm_logout)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.logout, (dialog, button) -> {
                    sessions.clear();
                    openSignIn();
                })
                .show();
    }

    private void hideOfflineBlocker() {
        if (offlineBlocker != null) {
            offlineBlocker.dismiss();
            offlineBlocker = null;
        }
    }

    private KeyguardManager deviceGuard() {
        return getSystemService(KeyguardManager.class);
    }

    private void authenticate() {
        if (prompting || leaving) return;
        if (sessions.requiresOnlineVerification()) {
            showOfflineBlocker();
            return;
        }
        if (!deviceGuard().isDeviceSecure()) {
            settings.launch(new Intent(Settings.ACTION_SECURITY_SETTINGS));
            return;
        }
        if (Build.VERSION.SDK_INT < 28) {
            confirmDeviceCredential();
            return;
        }

        prompting = true;
        biometric = new CancellationSignal();
        BiometricPrompt.Builder builder = new BiometricPrompt.Builder(this)
                .setTitle(getString(R.string.local_lock_unlock));
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG
                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        } else {
            builder.setNegativeButton(getString(R.string.local_lock_use_credential), getMainExecutor(),
                    (dialog, which) -> {
                        prompting = false;
                        confirmDeviceCredential();
                    });
        }
        builder.build().authenticate(biometric, getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                prompting = false;
                unlock();
            }

            @Override
            public void onAuthenticationError(int code, @NonNull CharSequence message) {
                prompting = false;
                if (!isFinishing() && Build.VERSION.SDK_INT < 30
                        && code != BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                        && code != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED) {
                    confirmDeviceCredential();
                }
            }
        });
    }

    @SuppressWarnings("deprecation")
    private void confirmDeviceCredential() {
        if (prompting) return;
        Intent intent = deviceGuard().createConfirmDeviceCredentialIntent(
                getString(R.string.local_lock_unlock), getString(R.string.local_lock_message));
        if (intent != null) {
            prompting = true;
            credential.launch(intent);
        }
    }

    private void unlock() {
        if (sessions.isGenerationCurrent(generation) && sessions.hasCredentials()) {
            unlockedGeneration = generation;
            updateGate();
        } else {
            openSignIn();
        }
    }

    private void openSignIn() {
        if (leaving) return;
        leaving = true;
        hideOfflineBlocker();
        showGate();
        Intent intent = new Intent(this, AuthActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}

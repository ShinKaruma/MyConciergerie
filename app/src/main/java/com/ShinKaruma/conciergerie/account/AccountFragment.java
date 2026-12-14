package com.ShinKaruma.conciergerie.account;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Patterns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;

import com.ShinKaruma.conciergerie.AuthActivity;
import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.databinding.FragmentAccountBinding;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.ProfessionalContact;
import com.ShinKaruma.conciergerie.pojo.User;
import com.ShinKaruma.conciergerie.sync.BusinessSync;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.skydoves.colorpickerview.ColorPickerDialog;
import com.skydoves.colorpickerview.listeners.ColorEnvelopeListener;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class AccountFragment extends Fragment {
    private static final String DRAFT_COLOR = "draft_color";

    private FragmentAccountBinding binding;
    private SessionManager session;
    private APIInterface api;
    private long generation;
    private User user;
    private String color;
    private boolean busy;
    private boolean professionalContactLoaded;
    private AlertDialog emailPrompt;

    public static void open(Fragment source) {
        source.getParentFragmentManager().beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.mainContainer, new AccountFragment())
                .addToBackStack(null)
                .commit();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle state) {
        binding = FragmentAccountBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        session = SessionManager.getInstance(requireContext());
        generation = session.getSessionGeneration();
        api = APIClient.createApi(requireContext());
        binding.accountToolbar.setNavigationOnClickListener(v -> getParentFragmentManager().popBackStack());
        binding.accountSave.setOnClickListener(v -> saveProfile());
        professionalContactLoaded = false;
        binding.saveProfessionalContact.setOnClickListener(v -> editProfessionalContact());
        binding.copyAccountEmail.setOnClickListener(v -> {
            if (canEditProfessionalContact() && user.getEmail() != null) {
                binding.professionalEmail.setText(user.getEmail());
            }
        });
        binding.copyAccountPhone.setOnClickListener(v -> {
            if (canEditProfessionalContact() && user.getTelephone() != null) {
                binding.professionalPhone.setText(user.getTelephone());
            }
        });
        binding.accountChangePassword.setOnClickListener(v -> changePassword());
        binding.accountColor.setOnClickListener(v -> chooseColor());
        binding.accountLogout.setOnClickListener(v -> signOut(requireContext(), R.string.logout_success));

        ViewCompat.setOnApplyWindowInsetsListener(view, (root, insets) -> {
            int keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            int navigation = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
            root.setPadding(0, 0, 0, Math.max(0, keyboard - navigation));
            return insets;
        });
        ViewCompat.requestApplyInsets(view);

        user = session.getCurrentUser();
        if (user != null) {
            populate(user);
            if (state != null && isOwner()) {
                color = state.getString(DRAFT_COLOR, color);
                renderColor();
            }
            setBusy(false);
            loadProfessionalContactIfOnline();
        } else {
            run(api.getMe(), profile -> {
                if (profile != null && session.setCurrentUser(generation, profile) && binding != null) {
                    populate(profile);
                    setBusy(false);
                    loadProfessionalContactIfOnline();
                }
            });
        }
    }

    private void populate(User profile) {
        user = profile;
        binding.accountFirstName.setText(profile.getPrenom());
        binding.accountLastName.setText(profile.getNom());
        binding.accountEmail.setText(profile.getEmail());
        binding.accountPhone.setText(profile.getTelephone());
        color = profile.getProprietaire() == null ? null : profile.getProprietaire().getCouleur();
        binding.accountColor.setVisibility(isOwner() ? View.VISIBLE : View.GONE);
        binding.professionalContactSection.setVisibility(isConcierge() ? View.VISIBLE : View.GONE);
        if (isOwner()) {
            renderColor();
        }
    }

    private boolean isConcierge() {
        return user != null && "CONCIERGE".equals(user.getType());
    }

    private boolean canEditProfessionalContact() {
        var current = session.getCurrentUser();
        return isConcierge() && current != null && "CONCIERGE".equals(current.getType())
                && session.getDirectoryScope(generation) != null;
    }

    private void loadProfessionalContactIfOnline() {
        if (canEditProfessionalContact() && BusinessSync.isOnline(requireContext())) {
            runProfessionalContact(api.getProfessionalContact(), false);
        }
    }

    private void editProfessionalContact() {
        if (busy || !canEditProfessionalContact()) return;
        if (!BusinessSync.isOnline(requireContext())) {
            professionalStatus(R.string.account_connection_error);
            return;
        }
        if (!professionalContactLoaded) {
            runProfessionalContact(api.getProfessionalContact(), false);
            return;
        }
        String email = text(binding.professionalEmail).trim();
        if (!email.isEmpty() && !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.professionalEmail.setError(getString(R.string.account_invalid_email));
            return;
        }
        JsonObject fields = new JsonObject();
        fields.addProperty("professionalEmail", email);
        fields.addProperty("professionalPhone", text(binding.professionalPhone));
        runProfessionalContact(api.updateProfessionalContact(fields), true);
    }

    private void runProfessionalContact(Call<ProfessionalContact> call, boolean saving) {
        Context app = requireContext().getApplicationContext();
        long requestGeneration = generation;
        FragmentAccountBinding view = binding;
        binding.professionalContactStatus.setVisibility(View.GONE);
        run(call, contact -> {
            if (contact == null || !session.isSessionActive(requestGeneration)) return;
            if (saving) BusinessSync.requestAfterWrite(app);
            if (binding != view || !canEditProfessionalContact()) return;
            professionalContactLoaded = true;
            binding.professionalEmail.setText(contact.professionalEmail());
            binding.professionalPhone.setText(contact.professionalPhone());
            setBusy(false);
            if (saving) professionalStatus(R.string.pro_contact_saved);
        }, error -> {
            if (binding == view) professionalStatus(error);
        });
    }

    private void professionalStatus(int message) {
        binding.professionalContactStatus.setText(message);
        binding.professionalContactStatus.setVisibility(View.VISIBLE);
    }

    private boolean isOwner() {
        return user != null && "PROPRIETAIRE".equals(user.getType());
    }

    private void renderColor() {
        if (color == null || !color.matches("#[0-9A-Fa-f]{6}")) {
            binding.accountColor.setIcon(null);
            binding.accountColor.setText(R.string.color_choice);
            return;
        }
        binding.accountColor.setText(getString(R.string.account_color_value, color));
        binding.accountColor.setIconResource(R.drawable.bg_dot);
        binding.accountColor.setIconTint(ColorStateList.valueOf(Color.parseColor(color)));
    }

    private void chooseColor() {
        if (!isOwner() || busy) {
            return;
        }
        ColorPickerDialog.Builder picker = new ColorPickerDialog.Builder(requireContext())
                .setTitle(getString(R.string.color_choice))
                .setPositiveButton(getString(R.string.ok), (ColorEnvelopeListener) (envelope, fromUser) -> {
                    if (binding != null) {
                        color = String.format(Locale.ROOT, "#%06X", 0xFFFFFF & envelope.getColor());
                        renderColor();
                    }
                })
                .setNegativeButton(getString(R.string.cancel), (dialog, which) -> dialog.dismiss());
        if (color != null && color.matches("#[0-9A-Fa-f]{6}")) {
            picker.getColorPickerView().setInitialColor(Color.parseColor(color));
        }
        picker.show();
    }

    private void saveProfile() {
        if (user == null || busy) {
            return;
        }
        String firstName = text(binding.accountFirstName).trim();
        String lastName = text(binding.accountLastName).trim();
        String email = text(binding.accountEmail).trim();
        String phone = text(binding.accountPhone).trim();
        if (firstName.isEmpty() || lastName.isEmpty() || phone.isEmpty()) {
            status(R.string.account_invalid_profile);
            return;
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.accountEmail.setError(getString(R.string.account_invalid_email));
            return;
        }

        JsonObject fields = new JsonObject();
        putChanged(fields, "prenom", firstName, user.getPrenom());
        putChanged(fields, "nom", lastName, user.getNom());
        putChanged(fields, "email", email, user.getEmail());
        putChanged(fields, "telephone", phone, user.getTelephone());
        if (isOwner() && color != null) {
            putChanged(fields, "couleur", color,
                    user.getProprietaire() == null ? null : user.getProprietaire().getCouleur());
        }
        if (fields.size() == 0) {
            status(R.string.account_no_changes);
        } else if (fields.has("email")) {
            confirmEmailChange(fields);
        } else {
            submitProfile(fields);
        }
    }

    private void confirmEmailChange(JsonObject fields) {
        View prompt = getLayoutInflater().inflate(R.layout.dialog_account_password, null);
        TextInputLayout input = prompt.findViewById(R.id.accountConfirmPasswordLayout);
        TextInputEditText password = prompt.findViewById(R.id.accountConfirmPassword);
        emailPrompt = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.account_confirm_email)
                .setView(prompt)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.account_save, null)
                .create();
        emailPrompt.setOnShowListener(dialog -> emailPrompt.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(button -> {
                    String value = text(password);
                    if (value.isEmpty()) {
                        input.setError(getString(R.string.account_current_password_required));
                        return;
                    }
                    fields.addProperty("currentPassword", value);
                    emailPrompt.dismiss();
                    submitProfile(fields);
                }));
        emailPrompt.show();
    }

    private void submitProfile(JsonObject fields) {
        run(api.updateProfile(fields), profile -> {
            if (profile != null && session.setCurrentUser(generation, profile) && binding != null) {
                populate(profile);
                status(fields.has("email") && !fields.get("email").getAsString().equalsIgnoreCase(profile.getEmail())
                        ? R.string.account_email_pending : R.string.account_profile_saved);
            }
        });
    }

    private void changePassword() {
        if (user == null || busy) {
            return;
        }
        String current = text(binding.accountCurrentPassword);
        String next = text(binding.accountNewPassword);
        if (current.isEmpty()) {
            binding.accountCurrentPassword.setError(getString(R.string.account_current_password_required));
            return;
        }
        if (next.codePointCount(0, next.length()) < 8
                || next.getBytes(StandardCharsets.UTF_8).length > 72 || next.equals(current)) {
            binding.accountNewPassword.setError(getString(R.string.account_invalid_password));
            return;
        }
        if (!next.equals(text(binding.accountRepeatPassword))) {
            binding.accountRepeatPassword.setError(getString(R.string.account_password_mismatch));
            return;
        }
        Context context = requireContext().getApplicationContext();
        JsonObject passwords = new JsonObject();
        passwords.addProperty("currentPassword", current);
        passwords.addProperty("newPassword", next);
        run(api.changePassword(passwords), ignored -> signOut(context, R.string.account_password_changed));
    }

    private <T> void run(Call<T> call, Consumer<T> success) {
        run(call, success, this::status);
    }

    private <T> void run(Call<T> call, Consumer<T> success, java.util.function.IntConsumer failure) {
        long requestGeneration = generation;
        FragmentAccountBinding view = binding;
        setBusy(true);
        binding.accountStatus.setVisibility(View.GONE);
        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<T> request, @NonNull Response<T> response) {
                if (!session.isGenerationCurrent(requestGeneration) || (binding != null && binding != view)) {
                    if (response.errorBody() != null) response.errorBody().close();
                    return;
                }
                if (binding != null) {
                    setBusy(false);
                }
                if (response.isSuccessful()) {
                    success.accept(response.body());
                } else if (binding != null) {
                    failure.accept(errorMessage(response));
                } else if (response.errorBody() != null) {
                    response.errorBody().close();
                }
            }

            @Override
            public void onFailure(@NonNull Call<T> request, @NonNull Throwable error) {
                if (binding == view && session.isGenerationCurrent(requestGeneration)) {
                    setBusy(false);
                    failure.accept(R.string.account_connection_error);
                }
            }
        });
    }

    private int errorMessage(Response<?> response) {
        if (response.errorBody() != null) {
            try {
                String error = JsonParser.parseString(response.errorBody().string()).getAsJsonObject()
                        .get("error").getAsString();
                return switch (error) {
                    case "email_in_use" -> R.string.account_email_in_use;
                    case "incorrect_password" -> R.string.account_incorrect_password;
                    case "invalid_email", "invalid_professional_email" -> R.string.account_invalid_email;
                    case "invalid_professional_phone" -> R.string.pro_contact_invalid_phone;
                    case "invalid_profile" -> R.string.account_invalid_profile;
                    case "invalid_new_password" -> R.string.account_invalid_password;
                    default -> R.string.account_request_error;
                };
            } catch (IOException | RuntimeException ignored) {
                // Older API deployments can return a different error format.
            }
        }
        return R.string.account_request_error;
    }

    private void setBusy(boolean loading) {
        busy = loading;
        boolean editable = user != null && !loading;
        binding.accountProgress.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.accountFirstName.setEnabled(editable);
        binding.accountLastName.setEnabled(editable);
        binding.accountEmail.setEnabled(editable);
        binding.accountPhone.setEnabled(editable);
        binding.accountColor.setEnabled(editable);
        binding.accountSave.setEnabled(editable);
        binding.accountCurrentPassword.setEnabled(editable);
        binding.accountNewPassword.setEnabled(editable);
        binding.accountRepeatPassword.setEnabled(editable);
        binding.accountChangePassword.setEnabled(editable);
        binding.accountLogout.setEnabled(!loading);
        boolean professionalEditable = editable && professionalContactLoaded && canEditProfessionalContact();
        binding.professionalEmail.setEnabled(professionalEditable);
        binding.professionalPhone.setEnabled(professionalEditable);
        binding.copyAccountEmail.setEnabled(professionalEditable && user.getEmail() != null);
        binding.copyAccountPhone.setEnabled(professionalEditable && user.getTelephone() != null);
        binding.saveProfessionalContact.setEnabled(editable && isConcierge());
        binding.saveProfessionalContact.setText(professionalContactLoaded ? R.string.pro_contact_save : R.string.pro_contact_load);
    }

    private void status(int message) {
        binding.accountStatus.setText(message);
        binding.accountStatus.setVisibility(View.VISIBLE);
    }

    private void signOut(Context context, int message) {
        if (!session.isGenerationCurrent(generation)) {
            return;
        }
        session.clear();
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
        Intent intent = new Intent(context, AuthActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        context.startActivity(intent);
    }

    private static String text(TextInputEditText field) {
        return field.getText() == null ? "" : field.getText().toString();
    }

    private static void putChanged(JsonObject fields, String name, String value, String original) {
        if (!Objects.equals(value, original)) {
            fields.addProperty(name, value);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(DRAFT_COLOR, color);
    }

    @Override
    public void onDestroyView() {
        if (emailPrompt != null) {
            emailPrompt.dismiss();
            emailPrompt = null;
        }
        binding = null;
        super.onDestroyView();
    }
}

package com.ShinKaruma.conciergerie;

import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.ShinKaruma.conciergerie.network.AuthApi;
import com.ShinKaruma.conciergerie.network.AuthApiClient;
import com.ShinKaruma.conciergerie.network.LoginRequest;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.network.TokenPair;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;


public class LoginFragment extends Fragment {

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        // Inflate the layout for this fragment
        return inflater.inflate(R.layout.fragment_login, container, false);

    }


    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Button btnLogin = view.findViewById(R.id.btnLogin);
        btnLogin.setOnClickListener(v -> login());
        String[] purposes = {"verify", "reset", "activate"};
        view.findViewById(R.id.accountLinkHelp).setOnClickListener(v ->
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.account_links)
                        .setItems(new CharSequence[]{getString(R.string.account_link_verify), getString(R.string.account_link_reset),
                                        getString(R.string.owner_activate)},
                                (dialog, index) -> requestLink(view, purposes[index]))
                        .show());
    }

    private void requestLink(View view, String purpose) {
        TextView email = view.findViewById(R.id.pEmail);
        String address = email.getText().toString().trim();
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(address).matches()) {
            email.setError(getString(R.string.account_invalid_email));
            return;
        }
        com.google.gson.JsonObject data = new com.google.gson.JsonObject();
        data.addProperty("email", address);
        AuthApiClient.getInstance().requestLink(purpose, data).enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<Void> call, Response<Void> response) {
                if (response.errorBody() != null) response.errorBody().close();
                showLinkStatus(view, response.isSuccessful());
            }

            @Override
            public void onFailure(Call<Void> call, Throwable error) {
                showLinkStatus(view, false);
            }
        });
    }

    private void showLinkStatus(View view, boolean accepted) {
        if (getView() != view) return;
        ((TextView) view.findViewById(R.id.lblError)).setText(
                accepted ? R.string.account_link_sent : R.string.error_api_access);
    }

    private static boolean needsVerification(Response<?> response) {
        try (okhttp3.ResponseBody body = response.errorBody()) {
            return body != null && body.string().contains("EMAIL_VERIFICATION_REQUIRED");
        } catch (java.io.IOException ignored) {
            return false;
        }
    }

    private void login(){
        TextView txtEmail = requireView().findViewById(R.id.pEmail);
        TextView txtPassword = requireView().findViewById(R.id.pPassword);

        String email = txtEmail.getText().toString();
        String password = txtPassword.getText().toString();

        if (email.isEmpty() || password.isEmpty()) {
            TextView lblError = requireView().findViewById(R.id.lblError);
            lblError.setText(getString(R.string.error_empty_fields));
            return;
        }

        SessionManager sessionManager = SessionManager.getInstance(requireContext());
        long generation = sessionManager.beginLogin();
        LoginRequest loginRequest = new LoginRequest(email, password);
        AuthApi api = AuthApiClient.getInstance();

        api.login(loginRequest).enqueue(new Callback<TokenPair>() {
            @Override
            public void onResponse(Call<TokenPair> call, Response<TokenPair> response) {
                if (!isAdded() || getView() == null) {
                    sessionManager.cancelLogin(generation);
                    return;
                }
                if (!sessionManager.isGenerationCurrent(generation)) return;
                if (response.isSuccessful()
                        && sessionManager.completeLogin(generation, response.body())) {
                    Toast.makeText(requireContext(), getString(R.string.auth_success),
                            Toast.LENGTH_SHORT).show();
                    startActivity(new Intent(requireContext(), MainActivity.class));
                    requireActivity().finish();
                } else {
                    sessionManager.cancelLogin(generation);
                    TextView lblError = requireView().findViewById(R.id.lblError);
                    lblError.setText(needsVerification(response) ? R.string.account_verify_first : R.string.error_api_access);
                }
            }

            @Override
            public void onFailure(Call<TokenPair> call, Throwable t) {
                if (!sessionManager.isGenerationCurrent(generation)) return;
                sessionManager.cancelLogin(generation);
                if (!isAdded() || getView() == null) return;
                TextView lblError = requireView().findViewById(R.id.lblError);
                lblError.setText(getString(R.string.error_api_access));
            }
        });
    }
}

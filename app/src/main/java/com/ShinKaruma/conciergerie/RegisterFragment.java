package com.ShinKaruma.conciergerie;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.ShinKaruma.conciergerie.network.AuthApi;
import com.ShinKaruma.conciergerie.network.AuthApiClient;
import com.ShinKaruma.conciergerie.network.ConciergeRegister;

import com.ShinKaruma.conciergerie.network.ProprietaireRegister;
import com.skydoves.colorpickerview.ColorPickerDialog;
import com.skydoves.colorpickerview.listeners.ColorEnvelopeListener;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;


public class RegisterFragment extends Fragment {

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        // Inflate the layout for this fragment
        return inflater.inflate(R.layout.fragment_register, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);


        TextView txtColor = view.findViewById(R.id.txtColor);
        txtColor.setVisibility(View.GONE);
        showColorPicker(txtColor);

        Switch userTypeSwitch = view.findViewById(R.id.userTypeSwitch);
        userTypeSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> userTypeChange(userTypeSwitch, txtColor));

        Button btnInscription = view.findViewById(R.id.btnInscription);
        btnInscription.setOnClickListener(v -> register());



    }


    private void showColorPicker(TextView txtColor){
        txtColor.setOnClickListener(v ->{
                    new ColorPickerDialog.Builder(requireContext())
                            .setTitle(requireContext().getString(R.string.color_choice))
                            .setPositiveButton(
                                    requireContext().getString(R.string.ok),
                                    (ColorEnvelopeListener) (envelope, fromUser) -> {
                                        int color = envelope.getColor();
                                        txtColor.setTextColor(color);
                                        String hex = String.format("#%06X", (0xFFFFFF & color));
                                        txtColor.setText(hex);

                                    }
                            )
                            .setNegativeButton(
                                    requireContext().getString(R.string.cancel),
                                    (dialog, which) -> dialog.dismiss()
                            )
                            .show();


                }

        );
    }

    private void userTypeChange(Switch userTypeSwitch, TextView txtColor){
        if (userTypeSwitch.isChecked()) {
            txtColor.setVisibility(View.VISIBLE);
        } else {
            txtColor.setVisibility(View.GONE);
        }
    }

    private void register(){
        Switch userTypeSwitch = requireView().findViewById(R.id.userTypeSwitch);
        EditText txtEmail = requireView().findViewById(R.id.txtEmail);
        EditText txtPassword = requireView().findViewById(R.id.txtPassword);
        EditText txtName = requireView().findViewById(R.id.txtName);
        EditText txtSurname = requireView().findViewById(R.id.txtSurname);
        EditText txtPhone = requireView().findViewById(R.id.txtPhone);
        EditText txtCodeSynchro = requireView().findViewById(R.id.txtCodeSynchro);
        TextView txtColor = requireView().findViewById(R.id.txtColor);

        String email = txtEmail.getText().toString();
        String password = txtPassword.getText().toString();
        String name = txtName.getText().toString();
        String surname = txtSurname.getText().toString();
        String phone = txtPhone.getText().toString();
        String codeSynchro = txtCodeSynchro.getText().toString();
        int colorInt = txtColor.getCurrentTextColor();
        String colorHex = String.format("#%06X", (0xFFFFFF & colorInt));




        if (email.isEmpty() || password.isEmpty() || name.isEmpty() || surname.isEmpty() || phone.isEmpty() || codeSynchro.isEmpty()){
            TextView lblError = requireView().findViewById(R.id.lblErrorRegister);
            lblError.setText(getString(R.string.error_empty_fields));
            return;
        } else if (userTypeSwitch.isChecked() && colorHex.equals("#FFFFFF")) {
            TextView lblError = requireView().findViewById(R.id.lblErrorRegister);
            lblError.setText(getString(R.string.error_empty_fields));
            return;
        }

        AuthApi api = AuthApiClient.getInstance();
        if (userTypeSwitch.isChecked()) {
            submit(api.registerProprietaire(new ProprietaireRegister(email, password, name, surname, phone, codeSynchro, colorHex)));
        } else {
            submit(api.registerConcierge(new ConciergeRegister(email, password, name, surname, phone, codeSynchro)));
        }
    }

    private <T> void submit(Call<T> call) {
        View view = requireView();
        Button submit = view.findViewById(R.id.btnInscription);
        submit.setEnabled(false);
        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<T> request, Response<T> response) {
                int message = response.isSuccessful()
                        ? R.string.registration_check_email
                        : R.string.error_account_creation;

                if (!response.isSuccessful()) {
                    try (okhttp3.ResponseBody problem = response.errorBody()) {
                        if (problem != null) {
                            String error = new org.json.JSONObject(problem.string())
                                    .optString("error");

                            switch (error) {
                                case "registration_unavailable":
                                    message = R.string.registration_unavailable;
                                    break;

                                case "concierge_quota_reached":
                                    message = R.string.registration_quota_full;
                                    break;

                                case "invalid_registration":
                                    message = R.string.registration_invalid;
                                    break;

                                case "try_later":
                                    message = R.string.registration_try_later;
                                    break;
                            }
                        }
                    } catch (java.io.IOException | org.json.JSONException ignored) {
                        // Conservation du message générique.
                    }

                    if (response.code() == 429) {
                        message = R.string.registration_try_later;
                    }
                }
            }

            @Override
            public void onFailure(Call<T> request, Throwable error) {
                if (getView() != view) return;
                submit.setEnabled(true);
                ((TextView) view.findViewById(R.id.lblErrorRegister)).setText(R.string.error_api_access);
            }
        });
    }
}
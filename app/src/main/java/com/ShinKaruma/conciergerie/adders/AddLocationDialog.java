package com.ShinKaruma.conciergerie.adders;

import android.app.Dialog;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.database.AppartementEntity;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.LocationDetail;
import com.ShinKaruma.conciergerie.sync.BusinessSync;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class AddLocationDialog extends DialogFragment {
    private static final String TAG = "add_location";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT);
    private SessionManager sessions;
    private long generation;
    private Spinner apartmentPicker;
    private TextView status;
    private Button startButton;
    private Button endButton;
    private EditText name;
    private EditText firstName;
    private EditText phone;
    private ZonedDateTime arrival;
    private ZonedDateTime departure;
    private int chosenApartment;
    private Call<LocationDetail> pending;

    public static void open(FragmentManager manager) {
        if (manager.findFragmentByTag(TAG) == null) new AddLocationDialog().show(manager, TAG);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle state) {
        sessions = SessionManager.getInstance(requireContext());
        generation = sessions.getSessionGeneration();
        arrival = ZonedDateTime.now(RentalDatePicker.ZONE).plusHours(1).withSecond(0).withNano(0);
        departure = arrival.plusDays(1).withHour(10).withMinute(0);
        if (state != null) {
            arrival = restore(state, "arrival", arrival);
            departure = restore(state, "departure", departure);
            chosenApartment = state.getInt("apartment");
        }

        View form = requireActivity().getLayoutInflater().inflate(R.layout.dialog_add_location, null);
        apartmentPicker = form.findViewById(R.id.addLocationApartment);
        status = form.findViewById(R.id.addLocationStatus);
        startButton = form.findViewById(R.id.addLocationStart);
        endButton = form.findViewById(R.id.addLocationEnd);
        name = form.findViewById(R.id.addLocationTenantName);
        firstName = form.findViewById(R.id.addLocationTenantFirstName);
        phone = form.findViewById(R.id.addLocationTenantPhone);
        renderDates();
        startButton.setOnClickListener(v -> RentalDatePicker.pick(requireContext(), arrival, value -> {
            arrival = value;
            renderDates();
        }));
        endButton.setOnClickListener(v -> RentalDatePicker.pick(requireContext(), departure, value -> {
            departure = value;
            renderDates();
        }));

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.add_location_title)
                .setView(form)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.detail_save, null)
                .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> submit(dialog));
            if (sessions.isSessionActive(generation)) {
                sessions.getDatabase(generation).appartementDao()
                        .observeForUser(sessions.getCurrentUserId()).observe(this, this::showApartments);
                BusinessSync.request(requireContext());
            } else {
                showStatus(R.string.add_location_access_error);
            }
        });
        return dialog;
    }

    private void showApartments(List<AppartementEntity> apartments) {
        if (!sessions.isSessionActive(generation) || getDialog() == null) return;
        ApartmentChoice old = (ApartmentChoice) apartmentPicker.getSelectedItem();
        int expected = old == null ? chosenApartment : old.id();
        List<ApartmentChoice> choices = new ArrayList<>(apartments.size());
        for (AppartementEntity row : apartments) {
            choices.add(new ApartmentChoice(row.serverId, row.name, row.address));
        }
        ArrayAdapter<ApartmentChoice> adapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_dropdown_item, choices);
        apartmentPicker.setAdapter(adapter);
        for (int i = 0; i < choices.size(); i++) {
            if (choices.get(i).id() == expected) apartmentPicker.setSelection(i);
        }
        status.setVisibility(choices.isEmpty() ? View.VISIBLE : View.GONE);
        if (choices.isEmpty()) status.setText(R.string.add_location_no_apartment);
        ((AlertDialog) getDialog()).getButton(AlertDialog.BUTTON_POSITIVE)
                .setEnabled(!choices.isEmpty() && pending == null);
    }

    private void submit(AlertDialog dialog) {
        if (pending != null || !sessions.isSessionActive(generation)) return;
        ApartmentChoice apartment = (ApartmentChoice) apartmentPicker.getSelectedItem();
        if (apartment == null) {
            showStatus(R.string.add_location_no_apartment);
            return;
        }
        if (!departure.isAfter(arrival)) {
            showStatus(R.string.add_location_invalid_dates);
            return;
        }
        if (!BusinessSync.isOnline(requireContext())) {
            showStatus(R.string.add_location_network_error);
            return;
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        status.setVisibility(View.GONE);
        Call<LocationDetail> call = APIClient.createApi(requireContext()).createLocation(new LocationCreateRequest(
                apartment.id(), arrival.toInstant(), departure.toInstant(),
                name.getText().toString(), firstName.getText().toString(), phone.getText().toString()));
        pending = call;
        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<LocationDetail> request, @NonNull Response<LocationDetail> response) {
                if (!isCurrent(request)) return;
                if (response.isSuccessful()) {
                    BusinessSync.requestAfterWrite(requireContext());
                    Toast.makeText(requireContext(), R.string.add_location_success, Toast.LENGTH_SHORT).show();
                    dismiss();
                    return;
                }
                if (response.errorBody() != null) response.errorBody().close();
                showStatus(switch (response.code()) {
                    case 409 -> R.string.add_location_overlap;
                    case 401, 403, 404 -> R.string.add_location_access_error;
                    case 400, 422 -> R.string.add_location_invalid_data;
                    default -> R.string.error_api_access;
                });
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(apartmentPicker.getCount() > 0);
            }

            @Override
            public void onFailure(@NonNull Call<LocationDetail> request, @NonNull Throwable error) {
                if (!isCurrent(request)) return;
                showStatus(R.string.add_location_network_error);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(apartmentPicker.getCount() > 0);
            }
        });
    }

    private boolean isCurrent(Call<?> call) {
        if (pending != call) return false;
        pending = null;
        return isAdded() && getDialog() != null && sessions.isSessionActive(generation);
    }

    private void showStatus(int message) {
        status.setText(message);
        status.setVisibility(View.VISIBLE);
    }

    private void renderDates() {
        DateTimeFormatter format = DATE_TIME.withLocale(getResources().getConfiguration().getLocales().get(0));
        startButton.setText(getString(R.string.location_arrival_date, arrival.format(format)));
        endButton.setText(getString(R.string.location_departure_date, departure.format(format)));
    }

    private static ZonedDateTime restore(Bundle state, String key, ZonedDateTime fallback) {
        return Instant.ofEpochMilli(state.getLong(key, fallback.toInstant().toEpochMilli())).atZone(RentalDatePicker.ZONE);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong("arrival", arrival.toInstant().toEpochMilli());
        out.putLong("departure", departure.toInstant().toEpochMilli());
        ApartmentChoice apartment = (ApartmentChoice) apartmentPicker.getSelectedItem();
        out.putInt("apartment", apartment == null ? chosenApartment : apartment.id());
    }

    @Override
    public void onDestroyView() {
        if (pending != null) pending.cancel();
        pending = null;
        super.onDestroyView();
    }

    private record ApartmentChoice(int id, String name, String address) {
        @NonNull
        @Override public String toString() {
            return address == null || address.trim().isEmpty() ? String.valueOf(name) : name + " · " + address;
        }
    }
}

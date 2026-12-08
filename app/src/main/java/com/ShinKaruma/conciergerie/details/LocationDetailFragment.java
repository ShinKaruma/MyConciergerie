package com.ShinKaruma.conciergerie.details;

import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.text.InputType;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.adders.LocationDates;
import com.ShinKaruma.conciergerie.adders.RentalDatePicker;
import com.ShinKaruma.conciergerie.adders.PrestationActionRequest;
import com.ShinKaruma.conciergerie.database.AppDatabase;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.LocationDetail;
import com.ShinKaruma.conciergerie.pojo.LocationServiceSummary;
import com.ShinKaruma.conciergerie.pojo.User;
import com.ShinKaruma.conciergerie.sync.BusinessSync;
import com.ShinKaruma.conciergerie.repository.ScheduleRepository;
import com.ShinKaruma.conciergerie.repository.BusinessSyncRepository;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.List;
import java.util.function.Consumer;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class LocationDetailFragment extends Fragment {
    private static final String ARG_ID = "location_id";
    private static final String TAG = "LocationDetailFragment";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT);

    private int locationId;
    private long generation;
    private SessionManager session;
    private APIInterface api;
    private Call<LocationDetail> load;
    private Call<?> mutation;
    private LocationDetail location;
    private BusinessSyncRepository cache;
    private MaterialToolbar toolbar;

    public static void open(Fragment source, int id) {
        if (id <= 0 || !source.isAdded()) {
            return;
        }
        LocationDetailFragment detail = new LocationDetailFragment();
        Bundle args = new Bundle();
        args.putInt(ARG_ID, id);
        detail.setArguments(args);
        source.requireActivity().getSupportFragmentManager().beginTransaction()
                .setReorderingAllowed(true)
                .setCustomAnimations(R.anim.slide_in_right, R.anim.slide_out_left,
                        R.anim.slide_in_left, R.anim.slide_out_right)
                .replace(R.id.mainContainer, detail)
                .addToBackStack(null)
                .commit();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_location_detail, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mutation = null;
        locationId = requireArguments().getInt(ARG_ID);
        session = SessionManager.getInstance(requireContext());
        generation = session.getSessionGeneration();
        api = APIClient.createApi(requireContext());

        getChildFragmentManager().setFragmentResultListener(
                AddLocationServiceDialog.RESULT, getViewLifecycleOwner(), (key, result) -> {
                    LocationServiceSummary service = AddLocationServiceDialog.readService(result);
                    if (service != null && location != null && session.isGenerationCurrent(generation)) {
                        location.addService(service);
                        render(view, location);
                        saveCachedLocation(location);
                        BusinessSync.requestAfterWrite(requireContext());
                    }
                });

        toolbar = view.findViewById(R.id.locationDetailToolbar);
        toolbar.setTitle(getString(R.string.location_detail_title, locationId));
        toolbar.setNavigationOnClickListener(v -> getParentFragmentManager().popBackStack());
        toolbar.inflateMenu(R.menu.detail_actions);
        setActionsEnabled(false);
        toolbar.setOnMenuItemClickListener(item -> {
            if (location == null || mutation != null) {
                return false;
            }
            if (item.getItemId() == R.id.action_edit_detail) {
                editDates();
                return true;
            }
            if (item.getItemId() == R.id.action_delete_detail) {
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.delete_location_title)
                        .setMessage(R.string.delete_location_confirm)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.detail_delete, (dialog, button) -> deleteLocation())
                        .show();
                return true;
            }
            return false;
        });
        if (session.isSessionActive(generation)) {
            cache = new BusinessSyncRepository(session, generation, api);
            cache.observeLocation(locationId).observe(getViewLifecycleOwner(), cached -> {
                if (cached != null && mutation == null && session.isSessionActive(generation)) {
                    hideProgress(view);
                    render(view, cached);
                }
            });
        }
        loadLocation(view);
    }

    private void loadLocation(View view) {
        long revision = session.getWriteRevision();
        load = api.getLocation(locationId);
        load.enqueue(result(view, response -> {
            hideProgress(view);
            if (response.isSuccessful() && response.body() != null) {
                if (revision == session.getWriteRevision() && mutation == null) {
                    render(view, response.body());
                    saveCachedLocation(response.body());
                }
            } else if (location == null) {
                view.findViewById(R.id.locationDetailError).setVisibility(View.VISIBLE);
            }
        }, () -> {
            hideProgress(view);
            if (location == null) view.findViewById(R.id.locationDetailError).setVisibility(View.VISIBLE);
        }));
    }

    private void saveCachedLocation(LocationDetail value) {
        BusinessSyncRepository target = cache;
        if (target == null || !session.isSessionActive(generation)) return;
        AppDatabase db = session.getDatabase(generation);
        long revision = session.getWriteRevision();
        db.getTransactionExecutor().execute(() -> {
            synchronized (session) {
                if (session.isSessionActive(generation) && revision == session.getWriteRevision()) {
                    target.saveLocation(locationId, value);
                }
            }
        });
    }

    private void render(View view, LocationDetail value) {
        location = value;
        view.findViewById(R.id.locationDetailError).setVisibility(View.GONE);
        view.findViewById(R.id.locationDetailContent).setVisibility(View.VISIBLE);
        text(view, R.id.locationApartment, value.getAppartementNom());
        text(view, R.id.locationTenant, value.getLocataire() == null
                ? getString(R.string.no_locataire_name) : value.getLocataire().toString());
        text(view, R.id.locationArrival, value.getDateDebut() == null ? ""
                : getString(R.string.location_arrival_date, value.getDateDebut().toInstant().atZone(ZoneId.systemDefault()).format(DATE_TIME)));
        text(view, R.id.locationDeparture, value.getDateFin() == null ? ""
                : getString(R.string.location_departure_date, value.getDateFin().toInstant().atZone(ZoneId.systemDefault()).format(DATE_TIME)));

        LinearLayout services = view.findViewById(R.id.locationServices);
        services.removeAllViews();
        List<LocationServiceSummary> entries = value.getServices();
        view.findViewById(R.id.locationNoServices)
                .setVisibility(entries == null || entries.isEmpty() ? View.VISIBLE : View.GONE);
        if (entries != null) {
            for (LocationServiceSummary service : entries) {
                addServiceRow(services, service);
            }
        }
        setActionsEnabled(true);
    }

    private void addServiceRow(LinearLayout services, LocationServiceSummary service) {
        View row = getLayoutInflater().inflate(R.layout.item_location_service, services, false);
        text(row, R.id.locationServiceName, service.getNomServiceApplique());
        String summary = getString(R.string.location_service_quantity, service.getQuantite(), serviceStatus(service.getStatut()));
        if (service.getMontantTotal() != null) {
            NumberFormat euro = NumberFormat.getCurrencyInstance(getResources().getConfiguration().getLocales().get(0));
            euro.setCurrency(Currency.getInstance("EUR"));
            summary += getString(R.string.service_summary_separator)
                    + euro.format(BigDecimal.valueOf(service.getMontantTotal(), 2));
        }
        if (service.getDureeReelle() != null) {
            summary += getString(R.string.service_summary_separator)
                    + getString(R.string.service_duration_value, service.getDureeReelle());
        }
        text(row, R.id.locationServiceSummary, summary);

        User user = session.getCurrentUser();
        boolean canAct = user != null && "CONCIERGE".equals(user.getType())
                && service.getId() > 0 && "PREVUE".equals(service.getStatut());
        row.findViewById(R.id.locationServiceActions).setVisibility(canAct ? View.VISIBLE : View.GONE);
        View complete = row.findViewById(R.id.locationServiceComplete);
        complete.setEnabled(service.getTypeTarificationApplique() != null);
        complete.setOnClickListener(v -> confirmServiceAction(service, true));
        row.findViewById(R.id.locationServiceCancel).setOnClickListener(v -> confirmServiceAction(service, false));
        services.addView(row);
    }

    private void confirmServiceAction(LocationServiceSummary service, boolean realize) {
        if (mutation != null) return;
        String type = service.getTypeTarificationApplique();
        boolean hourly = realize && "HORAIRE".equals(type);
        boolean custom = realize && "PERSONNALISE".equals(type);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(realize ? R.string.service_complete_action : R.string.service_cancel_action)
                .setMessage(getString(realize ? R.string.service_complete_confirm : R.string.service_cancel_confirm,
                        service.getNomServiceApplique()))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(realize ? R.string.service_complete_action : R.string.service_cancel_action, null);

        EditText input;
        if (hourly || custom) {
            View form = getLayoutInflater().inflate(R.layout.dialog_service_action, null);
            input = form.findViewById(R.id.serviceActionValue);
            com.google.android.material.textfield.TextInputLayout field = form.findViewById(R.id.serviceActionField);
            field.setHint(hourly ? R.string.service_actual_duration : R.string.service_custom_amount);
            input.setInputType(InputType.TYPE_CLASS_NUMBER | (custom ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0));
            builder.setView(form);
        } else {
            input = null;
        }
        AlertDialog confirm = builder.create();
        confirm.show();
        confirm.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            Integer minutes = null;
            Integer cents = null;
            if (input != null) {
                try {
                    String value = input.getText().toString().trim();
                    if (hourly) minutes = PrestationActionRequest.minutes(value);
                    if (custom) cents = PrestationActionRequest.cents(value);
                } catch (IllegalArgumentException | ArithmeticException error) {
                    input.setError(getString(hourly ? R.string.service_invalid_duration : R.string.service_invalid_amount));
                    return;
                }
            }
            confirm.dismiss();
            submitServiceAction(service, realize, new PrestationActionRequest(minutes, cents));
        });
    }

    private void submitServiceAction(LocationServiceSummary service, boolean realize, PrestationActionRequest data) {
        if (mutation != null || !session.isSessionActive(generation)) return;
        if (!BusinessSync.isOnline(requireContext())) {
            showMutationError(R.string.service_action_network_error);
            return;
        }

        View view = requireView();
        Call<LocationServiceSummary> call = realize
                ? api.completeLocationService(service.getId(), data)
                : api.cancelLocationService(service.getId(), data);
        mutation = call;
        setActionsEnabled(false);
        call.enqueue(result(view, response -> {
            LocationServiceSummary updated = response.body();
            if (response.isSuccessful() && updated != null && location != null) {
                mutation = null;
                location.addService(updated);
                render(view, location);
                saveCachedLocation(location);
                BusinessSync.requestAfterWrite(requireContext());
                return;
            }
            if (response.errorBody() != null) response.errorBody().close();
            showMutationError(switch (response.code()) {
                case 401, 403, 404 -> R.string.service_action_forbidden;
                case 409 -> R.string.service_action_conflict;
                case 400, 422 -> R.string.service_action_invalid;
                default -> R.string.error_api_access;
            });
            if (response.code() == 409) loadLocation(view);
        }, () -> showMutationError(R.string.service_action_network_error)));
    }

    private String serviceStatus(String status) {
        if ("REALISEE".equals(status)) {
            return getString(R.string.location_service_done);
        }
        if ("ANNULEE".equals(status)) {
            return getString(R.string.location_service_canceled);
        }
        return getString(R.string.location_service_planned);
    }

    private void editDates() {
        ZoneId zone = RentalDatePicker.ZONE;
        ZonedDateTime[] dates = {
                location.getDateDebut().toInstant().atZone(zone),
                location.getDateFin().toInstant().atZone(zone)
        };
        View form = getLayoutInflater().inflate(R.layout.dialog_edit_location, null);
        Button arrival = form.findViewById(R.id.editLocationArrival);
        Button departure = form.findViewById(R.id.editLocationDeparture);
        form.findViewById(R.id.addLocationService).setOnClickListener(v -> {
            if (getChildFragmentManager().findFragmentByTag(AddLocationServiceDialog.RESULT) == null) {
                AddLocationServiceDialog.newInstance(locationId)
                        .show(getChildFragmentManager(), AddLocationServiceDialog.RESULT);
            }
        });
        updateDateButton(arrival, R.string.location_arrival_date, dates[0]);
        updateDateButton(departure, R.string.location_departure_date, dates[1]);
        arrival.setOnClickListener(v -> RentalDatePicker.pick(requireContext(), dates[0], date -> {
            dates[0] = date;
            updateDateButton(arrival, R.string.location_arrival_date, date);
        }));
        departure.setOnClickListener(v -> RentalDatePicker.pick(requireContext(), dates[1], date -> {
            dates[1] = date;
            updateDateButton(departure, R.string.location_departure_date, date);
        }));

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.edit_location_title)
                .setView(form)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.detail_save, null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!dates[1].isAfter(dates[0])) {
                form.findViewById(R.id.locationDateError).setVisibility(View.VISIBLE);
                return;
            }
            dialog.dismiss();
            saveDates(new LocationDates(dates[0].toInstant(), dates[1].toInstant()));
        });
    }

    private void updateDateButton(Button button, int label, ZonedDateTime value) {
        button.setText(getString(label, value.format(DATE_TIME)));
    }

    private void saveDates(LocationDates dates) {
        View view = requireView();
        setActionsEnabled(false);
        Call<LocationDetail> request = api.updateLocation(locationId, dates);
        mutation = request;
        request.enqueue(result(view, response -> {
            LocationDetail updated = response.body();
            if (response.isSuccessful() && updated != null) {
                updateCache(view, updated, () -> render(view, updated));
            } else {
                showMutationError(response.code() == 409 ? R.string.add_location_overlap : R.string.error_api_access);
            }
        }, this::showMutationError));
    }

    private void deleteLocation() {
        View view = requireView();
        setActionsEnabled(false);
        Call<Void> request = api.deleteLocation(locationId);
        mutation = request;
        request.enqueue(result(view, response -> {
            if (response.isSuccessful()) {
                updateCache(view, null, () -> getParentFragmentManager().popBackStack());
            } else {
                showMutationError();
            }
        }, this::showMutationError));
    }

    private void updateCache(View view, LocationDetail updated, Runnable after) {
        if (!session.isSessionActive(generation)) {
            mutation = null;
            after.run();
            return;
        }
        AppDatabase db = session.getDatabase(generation);
        ScheduleRepository schedule = new ScheduleRepository(session, generation, api);
        BusinessSyncRepository currentCache = cache;
        db.getTransactionExecutor().execute(() -> {
            try {
                synchronized (session) {
                    if (!session.isSessionActive(generation)) {
                        return;
                    }
                    db.runInTransaction(() -> {
                        if (updated == null) {
                            db.locationDao().deleteByServerId(locationId);
                        } else {
                            db.locationDao().updateDatesByServerId(locationId, updated.getDateDebut(), updated.getDateFin());
                        }
                        if (currentCache != null) currentCache.saveLocation(locationId, updated);
                        schedule.discardLocation(locationId);
                    });
                }
            } catch (RuntimeException error) {
                Log.w(TAG, "Could not update the local location cache", error);
            }
            view.post(() -> {
                if (getView() != view || !session.isGenerationCurrent(generation)) {
                    return;
                }
                schedule.refreshPlanning();
                schedule.refreshCalendar(LocalDate.now());
                mutation = null;
                after.run();
            });
        });
    }

    private <T> Callback<T> result(View view, Consumer<Response<T>> success, Runnable failure) {
        return new Callback<T>() {
            @Override
            public void onResponse(Call<T> call, Response<T> response) {
                if (getView() == view && !call.isCanceled() && session.isGenerationCurrent(generation)) {
                    success.accept(response);
                }
            }

            @Override
            public void onFailure(Call<T> call, Throwable error) {
                if (getView() == view && !call.isCanceled() && session.isGenerationCurrent(generation)) {
                    failure.run();
                }
            }
        };
    }

    private void showMutationError() {
        showMutationError(R.string.error_api_access);
    }

    private void showMutationError(int message) {
        mutation = null;
        setActionsEnabled(true);
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
    }

    private void setActionsEnabled(boolean enabled) {
        toolbar.getMenu().findItem(R.id.action_edit_detail)
                .setEnabled(enabled && location != null && location.getDateDebut() != null && location.getDateFin() != null);
        toolbar.getMenu().findItem(R.id.action_delete_detail).setEnabled(enabled);
    }

    private static void text(View view, int id, String value) {
        ((TextView) view.findViewById(id)).setText(value);
    }

    private static void hideProgress(View view) {
        view.findViewById(R.id.locationDetailProgress).setVisibility(View.GONE);
    }

    @Override
    public void onDestroyView() {
        if (load != null) {
            load.cancel();
            load = null;
        }
        location = null;
        cache = null;
        toolbar = null;
        super.onDestroyView();
    }
}

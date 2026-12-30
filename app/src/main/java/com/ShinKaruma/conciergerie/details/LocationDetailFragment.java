package com.ShinKaruma.conciergerie.details;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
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
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.LocationDetail;
import com.ShinKaruma.conciergerie.pojo.LocationServiceSummary;
import com.ShinKaruma.conciergerie.pojo.User;
import com.ShinKaruma.conciergerie.sync.BusinessSync;
import com.ShinKaruma.conciergerie.repository.OfflineWrites;
import com.ShinKaruma.conciergerie.repository.BusinessSyncRepository;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.ShinKaruma.conciergerie.ui.FormToolbar;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.List;


public class LocationDetailFragment extends Fragment {
    private static final String ARG_ID = "location_id";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT);

    private int locationId;
    private long generation;
    private SessionManager session;
    private APIInterface api;
    private boolean saving;
    private boolean concierge;
    private LocationDetail location;
    private OfflineWrites writes;
    private MaterialToolbar toolbar;

    public static void open(Fragment source, int id) {
        if (id == 0 || !source.isAdded()) {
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
        saving = false;
        locationId = requireArguments().getInt(ARG_ID);
        session = SessionManager.getInstance(requireContext());
        generation = session.getSessionGeneration();
        api = APIClient.createApi(requireContext());

        toolbar = view.findViewById(R.id.locationDetailToolbar);
        toolbar.setTitle(getString(R.string.location_detail_title, locationId));
        toolbar.setNavigationOnClickListener(v -> getParentFragmentManager().popBackStack());
        toolbar.inflateMenu(R.menu.detail_actions);
        setActionsEnabled(false);
        toolbar.setOnMenuItemClickListener(item -> {
            if (location == null || saving) {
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
            writes = new OfflineWrites(requireContext(), session, generation);
            BusinessSyncRepository cache = new BusinessSyncRepository(session, generation, api);
            User user = session.getCurrentUser();
            concierge = user != null && "CONCIERGE".equals(user.getType());
            cache.observeConcierge().observe(getViewLifecycleOwner(), role -> {
                User currentUser = session.getCurrentUser();
                concierge = currentUser == null ? Boolean.TRUE.equals(role) : "CONCIERGE".equals(currentUser.getType());
                if (location != null) render(view, location);
            });
            cache.observeLocation(locationId).observe(getViewLifecycleOwner(), cached -> {
                if (!session.isSessionActive(generation)) return;
                hideProgress(view);
                if (cached != null) {
                    render(view, cached);
                } else {
                    location = null;
                    view.findViewById(R.id.locationDetailContent).setVisibility(View.GONE);
                    view.findViewById(R.id.locationDetailError).setVisibility(View.VISIBLE);
                    setActionsEnabled(false);
                }
            });
            BusinessSync.request(requireContext());
        }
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
        setActionsEnabled(!saving);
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

        boolean canAct = concierge && service.getId() != 0 && "PREVUE".equals(service.getStatut());
        row.findViewById(R.id.locationServiceActions).setVisibility(canAct ? View.VISIBLE : View.GONE);
        View complete = row.findViewById(R.id.locationServiceComplete);
        complete.setEnabled(service.getTypeTarificationApplique() != null);
        complete.setOnClickListener(v -> confirmServiceAction(service, true));
        row.findViewById(R.id.locationServiceCancel).setOnClickListener(v -> confirmServiceAction(service, false));
        services.addView(row);
    }

    private void confirmServiceAction(LocationServiceSummary service, boolean realize) {
        if (saving) return;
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
        if (saving || writes == null || !concierge || !session.isSessionActive(generation)) return;
        View view = requireView();
        saving = true;
        setActionsEnabled(false);
        writes.changeService(location.getId(), service.getId(), realize, data,
                saved -> finishWrite(view, saved, false));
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
                AddLocationServiceDialog.newInstance(location.getId())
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

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext());
        MenuItem saveAction = FormToolbar.attach(builder, R.string.edit_location_title);
        AlertDialog dialog = FormToolbar.create(builder.setView(form)
                .setNegativeButton(android.R.string.cancel, null));
        saveAction.setOnMenuItemClickListener(item -> {
            if (!dates[1].isAfter(dates[0])) {
                form.findViewById(R.id.locationDateError).setVisibility(View.VISIBLE);
                return true;
            }
            dialog.dismiss();
            saveDates(new LocationDates(dates[0].toInstant(), dates[1].toInstant()));
            return true;
        });
        dialog.show();
    }

    private void updateDateButton(Button button, int label, ZonedDateTime value) {
        button.setText(getString(label, value.format(DATE_TIME)));
    }

    private void saveDates(LocationDates dates) {
        if (saving || writes == null || location == null) return;
        View view = requireView();
        saving = true;
        setActionsEnabled(false);
        writes.editRental(location.getId(), dates, saved -> finishWrite(view, saved, false));
    }

    private void deleteLocation() {
        if (saving || writes == null || location == null) return;
        View view = requireView();
        saving = true;
        setActionsEnabled(false);
        writes.deleteRental(location.getId(), saved -> finishWrite(view, saved, true));
    }

    private void finishWrite(View view, boolean saved, boolean close) {
        if (getView() != view || !session.isSessionActive(generation)) return;
        saving = false;
        setActionsEnabled(location != null);
        Toast.makeText(requireContext(), saved ? R.string.sync_saved_locally : R.string.sync_could_not_save,
                Toast.LENGTH_SHORT).show();
        if (saved && close) getParentFragmentManager().popBackStack();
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
        location = null;
        writes = null;
        toolbar = null;
        super.onDestroyView();
    }
}

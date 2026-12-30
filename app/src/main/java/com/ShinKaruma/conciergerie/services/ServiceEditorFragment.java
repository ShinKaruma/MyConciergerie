package com.ShinKaruma.conciergerie.services;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.CatalogService;
import com.ShinKaruma.conciergerie.repository.BusinessSyncRepository;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.math.BigDecimal;


public final class ServiceEditorFragment extends Fragment {
    private static final String ARG_ID = "service_id";
    private static final String[] RATE_TYPES = {"GRATUIT", "UNITE", "HORAIRE", "PERSONNALISE"};

    private int serviceId;
    private boolean editing;
    private boolean saving;
    private boolean canManage;
    private boolean ready;
    private long generation;
    private SessionManager session;
    private APIInterface api;
    private MaterialToolbar toolbar;
    private EditText name, description, price, duration;
    private Spinner rate;
    private TextView status;
    private MenuItem saveAction, editAction, deleteAction;

    public static ServiceEditorFragment newInstance(int id) {
        ServiceEditorFragment fragment = new ServiceEditorFragment();
        Bundle args = new Bundle();
        args.putInt(ARG_ID, id);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle state) {
        return inflater.inflate(R.layout.fragment_service_editor, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle state) {
        super.onViewCreated(view, state);
        ViewCompat.setOnApplyWindowInsetsListener(view, (editor, insets) -> {
            int keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            int navigation = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
            editor.setPadding(0, 0, 0, Math.max(0, keyboard - navigation));
            return insets;
        });
        ViewCompat.requestApplyInsets(view);
        serviceId = requireArguments().getInt(ARG_ID);
        session = SessionManager.getInstance(requireContext());
        generation = session.getSessionGeneration();
        api = APIClient.createApi(requireContext());
        toolbar = view.findViewById(R.id.serviceEditorToolbar);
        toolbar.setNavigationOnClickListener(v -> getParentFragmentManager().popBackStack());
        toolbar.inflateMenu(R.menu.service_editor_actions);
        saveAction = toolbar.getMenu().findItem(R.id.catalogServiceSave);
        editAction = toolbar.getMenu().findItem(R.id.action_edit_detail);
        deleteAction = toolbar.getMenu().findItem(R.id.action_delete_detail);
        saveAction.setOnMenuItemClickListener(item -> {
            save();
            return true;
        });
        editAction.setOnMenuItemClickListener(item -> {
            setEditing(true);
            return true;
        });
        deleteAction.setOnMenuItemClickListener(item -> {
            confirmDelete();
            return true;
        });
        name = view.findViewById(R.id.catalogServiceName);
        description = view.findViewById(R.id.catalogServiceDescription);
        price = view.findViewById(R.id.catalogServicePrice);
        duration = view.findViewById(R.id.catalogServiceDuration);
        rate = view.findViewById(R.id.catalogServiceRate);
        status = view.findViewById(R.id.catalogServiceStatus);

        ArrayAdapter<CharSequence> rates = ArrayAdapter.createFromResource(
                requireContext(), R.array.catalog_rate_types, android.R.layout.simple_spinner_item);
        rates.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        rate.setAdapter(rates);
        rate.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View row, int position, long id) {
                updatePriceVisibility();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                updatePriceVisibility();
            }
        });
        canManage = CatalogLoader.canManage(session);
        if (session.isSessionActive(generation)) {
            new BusinessSyncRepository(session, generation, api).observeConcierge().observe(getViewLifecycleOwner(), role -> {
                canManage = session.getCurrentUser() == null ? Boolean.TRUE.equals(role) : CatalogLoader.canManage(session);
                setEditing(serviceId == 0 || editing);
            });
        }
        if (serviceId == 0) {
            ready = true;
            setEditing(true);
            return;
        }

        setEditing(false);
        if (session.isSessionActive(generation)) {
            new BusinessSyncRepository(session, generation, api).observeCatalog()
                    .observe(getViewLifecycleOwner(), services -> {
                        if (editing || saving || services == null || !session.isSessionActive(generation)) return;
                        for (CatalogService service : services) {
                            if (service.getId() == serviceId) {
                                renderService(service);
                                return;
                            }
                        }
                    });
        }
        com.ShinKaruma.conciergerie.sync.BusinessSync.request(requireContext());
    }

    private void renderService(CatalogService service) {
        toolbar.setTitle(service.toString());
        name.setText(service.toString());
        description.setText(service.getDescription());
        price.setText(service.getTarif() == null ? "" : BigDecimal.valueOf(service.getTarif(), 2).toPlainString());
        duration.setText(service.getDureeEstimee() == null ? "" : service.getDureeEstimee().toString());
        for (int i = 0; i < RATE_TYPES.length; i++) {
            if (RATE_TYPES[i].equals(service.getTypeTarification())) {
                rate.setSelection(i);
                break;
            }
        }
        ready = true;
        status.setVisibility(View.GONE);
        setEditing(false);
    }

    private void setEditing(boolean editing) {
        boolean allowed = canManage;
        this.editing = editing && allowed;
        if (serviceId == 0) {
            toolbar.setTitle(R.string.catalog_add);
        }
        name.setEnabled(this.editing);
        description.setEnabled(this.editing);
        duration.setEnabled(this.editing);
        rate.setEnabled(this.editing);
        updatePriceVisibility();
        editAction.setVisible(allowed && serviceId != 0 && !this.editing);
        editAction.setEnabled(ready && allowed && !saving);
        saveAction.setVisible(this.editing);
        saveAction.setEnabled(ready && allowed && !saving);
        deleteAction.setVisible(allowed && serviceId != 0 && !this.editing);
        deleteAction.setEnabled(ready && allowed && !saving);
    }

    private void updatePriceVisibility() {
        int position = rate.getSelectedItemPosition();
        boolean priced = position == 1 || position == 2;
        price.setVisibility(priced ? View.VISIBLE : View.GONE);
        price.setEnabled(priced && editing);
    }

    private void save() {
        if (saving || !ready || !editing) return;
        String label = value(name);
        if (label.isEmpty() || label.length() > 255) {
            name.setError(getString(R.string.catalog_invalid_name));
            return;
        }

        int type = rate.getSelectedItemPosition();
        if (type < 0) return;
        Integer cents = null;
        if (type == 1 || type == 2) {
            try {
                BigDecimal amount = new BigDecimal(value(price).replace(',', '.'));
                if (amount.signum() < 0) throw new NumberFormatException();
                cents = amount.movePointRight(2).intValueExact();
            } catch (NumberFormatException | ArithmeticException error) {
                price.setError(getString(R.string.catalog_invalid_price));
                return;
            }
        }
        Integer minutes = null;
        if (!value(duration).isEmpty()) {
            try {
                minutes = Integer.parseInt(value(duration));
                if (minutes < 1) throw new NumberFormatException();
            } catch (NumberFormatException error) {
                duration.setError(getString(R.string.catalog_invalid_duration));
                return;
            }
        }

        JsonObject data = new JsonObject();
        data.addProperty("nom", label);
        if (value(description).isEmpty()) data.add("description", JsonNull.INSTANCE);
        else data.addProperty("description", value(description));
        data.addProperty("typeTarification", RATE_TYPES[type]);
        data.addProperty("tarif", cents);
        data.addProperty("dureeEstimee", minutes);
        send(data);
    }

    private void confirmDelete() {
        if (saving || !ready) return;
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.catalog_delete_title)
                .setMessage(R.string.catalog_delete_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.detail_delete, (dialog, button) -> {
                    JsonObject data = new JsonObject();
                    data.addProperty("actif", false);
                    send(data);
                })
                .show();
    }

    private void send(JsonObject data) {
        if (saving || !session.isGenerationCurrent(generation) || !canManage) return;
        View view = requireView();
        editAction.setEnabled(false);
        saveAction.setEnabled(false);
        deleteAction.setEnabled(false);
        status.setVisibility(View.GONE);
        saving = true;
        new com.ShinKaruma.conciergerie.repository.OfflineWrites(requireContext(), session, generation)
                .saveCatalogService(serviceId, data, saved -> {
                    if (getView() != view || !session.isSessionActive(generation)) return;
                    saving = false;
                    if (saved) {
                        android.widget.Toast.makeText(requireContext(), R.string.sync_saved_locally,
                                android.widget.Toast.LENGTH_SHORT).show();
                        getParentFragmentManager().popBackStack();
                    } else {
                        setEditing(editing);
                        showError(R.string.sync_could_not_save);
                    }
                });
    }
    private void showError(int message) {
        status.setText(message);
        status.setVisibility(View.VISIBLE);
    }

    private static String value(EditText field) {
        return field.getText().toString().trim();
    }

}

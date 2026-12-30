package com.ShinKaruma.conciergerie.details;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.repository.OfflineWrites;
import com.ShinKaruma.conciergerie.repository.BusinessSyncRepository;
import com.ShinKaruma.conciergerie.sync.BusinessSync;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.CatalogService;
import com.ShinKaruma.conciergerie.ui.FormToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;


public final class AddLocationServiceDialog extends DialogFragment {
    static final String RESULT = "location_service_added";
    private static final String LOCATION_ID = "location_id";

    private Spinner selector;
    private EditText quantity;
    private TextView status;
    private boolean saving;
    private MenuItem saveAction;
    private APIInterface api;
    private SessionManager session;
    private long generation;

    static AddLocationServiceDialog newInstance(int locationId) {
        AddLocationServiceDialog dialog = new AddLocationServiceDialog();
        Bundle args = new Bundle();
        args.putInt(LOCATION_ID, locationId);
        dialog.setArguments(args);
        return dialog;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        session = SessionManager.getInstance(requireContext());
        generation = session.getSessionGeneration();
        api = APIClient.createApi(requireContext());
        View form = getLayoutInflater().inflate(R.layout.dialog_add_location_service, null);
        selector = form.findViewById(R.id.locationServiceSelector);
        quantity = form.findViewById(R.id.locationServiceQuantity);
        status = form.findViewById(R.id.locationServiceStatus);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext());
        saveAction = FormToolbar.attach(builder, R.string.location_add_service);
        saveAction.setEnabled(false);
        saveAction.setOnMenuItemClickListener(item -> {
            submit();
            return true;
        });
        return FormToolbar.create(builder.setView(form)
                .setNegativeButton(android.R.string.cancel, null));
    }

    @Override
    public void onStart() {
        super.onStart();
        saveAction.setEnabled(false);
        if (!session.isSessionActive(generation)) return;
        new BusinessSyncRepository(session, generation, api).observeCatalog().observe(this, services -> {
            if (isAdded() && getDialog() != null && !saving) {
                showServices(services == null ? null : services.stream().filter(CatalogService::isActif).collect(java.util.stream.Collectors.toList()));
            }
        });
        BusinessSync.request(requireContext());
    }

    private void showServices(List<CatalogService> activeServices) {
        if (activeServices == null || activeServices.isEmpty()) {
            selector.setAdapter(null);
            selector.setEnabled(false);
            saveAction.setEnabled(false);
            status.setText(activeServices == null ? R.string.location_catalog_error : R.string.location_catalog_empty);
            status.setVisibility(View.VISIBLE);
            return;
        }
        ArrayAdapter<CatalogService> adapter = new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_spinner_item, activeServices);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        selector.setAdapter(adapter);
        selector.setEnabled(true);
        status.setVisibility(View.GONE);
        saveAction.setEnabled(true);
    }

    private void submit() {
        CatalogService service = (CatalogService) selector.getSelectedItem();
        if (service == null || saving || !session.isSessionActive(generation)) {
            return;
        }
        int count;
        try {
            count = Integer.parseInt(quantity.getText().toString().trim());
            if (count < 1) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException error) {
            quantity.setError(getString(R.string.location_invalid_service_quantity));
            return;
        }

        AlertDialog dialog = (AlertDialog) requireDialog();
        saveAction.setEnabled(false);
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setEnabled(false);
        setCancelable(false);
        status.setText(R.string.location_service_adding);
        status.setVisibility(View.VISIBLE);
        saving = true;
        new OfflineWrites(requireContext(), session, generation).assignService(
                requireArguments().getInt(LOCATION_ID), service, count, saved -> {
                    if (!isAdded() || getDialog() != dialog || !session.isSessionActive(generation)) return;
                    if (saved) {
                        android.widget.Toast.makeText(requireContext(), R.string.sync_saved_locally,
                                android.widget.Toast.LENGTH_SHORT).show();
                        dismiss();
                    } else {
                        showAddError();
                    }
                });
    }
    private void showAddError() {
        saving = false;
        AlertDialog dialog = (AlertDialog) requireDialog();
        saveAction.setEnabled(true);
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setEnabled(true);
        setCancelable(true);
        status.setText(R.string.sync_could_not_save);
    }

}

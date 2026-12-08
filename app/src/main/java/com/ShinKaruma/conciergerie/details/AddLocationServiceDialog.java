package com.ShinKaruma.conciergerie.details;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.adders.LocationServiceRequest;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.CatalogService;
import com.ShinKaruma.conciergerie.pojo.LocationServiceSummary;
import com.ShinKaruma.conciergerie.services.CatalogLoader;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class AddLocationServiceDialog extends DialogFragment {
    static final String RESULT = "location_service_added";
    private static final String SERVICE = "service";
    private static final String LOCATION_ID = "location_id";

    private Spinner selector;
    private EditText quantity;
    private TextView status;
    private CatalogLoader catalog;
    private Call<LocationServiceSummary> addCall;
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

    @SuppressWarnings("deprecation")
    static LocationServiceSummary readService(Bundle result) {
        return (LocationServiceSummary) result.getSerializable(SERVICE);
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
        return new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.location_add_service)
                .setView(form)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.add, null)
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();
        AlertDialog dialog = (AlertDialog) requireDialog();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> submit());
        if (catalog == null) {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(false);
            catalog = new CatalogLoader(api, session);
            catalog.load(services -> {
                if (isAdded() && getDialog() != null) {
                    showServices(services);
                }
            });
        }
    }

    private void showServices(List<CatalogService> activeServices) {
        if (activeServices == null) {
            status.setText(R.string.location_catalog_error);
            return;
        }
        if (activeServices.isEmpty()) {
            status.setText(R.string.location_catalog_empty);
            return;
        }
        ArrayAdapter<CatalogService> adapter = new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_spinner_item, activeServices);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        selector.setAdapter(adapter);
        selector.setEnabled(true);
        status.setVisibility(View.GONE);
        ((AlertDialog) requireDialog()).getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(true);
    }

    private void submit() {
        CatalogService service = (CatalogService) selector.getSelectedItem();
        if (service == null || addCall != null || !session.isGenerationCurrent(generation)) {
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
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(false);
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setEnabled(false);
        setCancelable(false);
        status.setText(R.string.location_service_adding);
        status.setVisibility(View.VISIBLE);
        addCall = api.addLocationService(new LocationServiceRequest(
                requireArguments().getInt(LOCATION_ID), service.getId(), count));
        addCall.enqueue(new Callback<LocationServiceSummary>() {
            @Override
            public void onResponse(Call<LocationServiceSummary> call, Response<LocationServiceSummary> response) {
                if (!isCurrent(call)) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    Bundle result = new Bundle();
                    result.putSerializable(SERVICE, response.body());
                    getParentFragmentManager().setFragmentResult(RESULT, result);
                    dismiss();
                } else {
                    showAddError();
                }
            }

            @Override
            public void onFailure(Call<LocationServiceSummary> call, Throwable error) {
                if (isCurrent(call)) {
                    showAddError();
                }
            }
        });
    }

    private void showAddError() {
        addCall = null;
        AlertDialog dialog = (AlertDialog) requireDialog();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(true);
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setEnabled(true);
        setCancelable(true);
        status.setText(R.string.error_api_access);
    }

    private boolean isCurrent(Call<?> call) {
        Dialog dialog = getDialog();
        return isAdded() && dialog != null && dialog.isShowing() && !call.isCanceled()
                && session.isGenerationCurrent(generation);
    }

    @Override
    public void onDestroyView() {
        if (catalog != null) {
            catalog.cancel();
            catalog = null;
        }
        // Let an already submitted write finish if the host view is recreated.
        super.onDestroyView();
    }
}

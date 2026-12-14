package com.ShinKaruma.conciergerie.sync;

import android.app.Dialog;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.database.OfflineOperation;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.repository.BusinessSyncRepository;
import com.ShinKaruma.conciergerie.repository.OfflineWrites;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonObject;

import java.util.List;

public final class OfflineActivityDialog extends DialogFragment {
    private List<OfflineOperation> operations = List.of();
    private List<JsonObject> conflicts = List.of();
    private List<OfflineOperation> confirmed = List.of();
    private LinearLayout rows;
    private OfflineWrites writes;

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle state) {
        rows = new LinearLayout(requireContext());
        rows.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        rows.setPadding(padding, padding, padding, padding);
        ScrollView scroll = new ScrollView(requireContext());
        scroll.addView(rows);

        SessionManager session = SessionManager.getInstance(requireContext());
        long generation = session.getSessionGeneration();
        if (session.isSessionActive(generation)) {
            writes = new OfflineWrites(requireContext(), session, generation);
            writes.observeUnfinished().observe(this, list -> {
                operations = list;
                render();
            });
            writes.observeRecentConfirmations().observe(this, list -> {
                confirmed = list;
                render();
            });
            var cache = new BusinessSyncRepository(session, generation, APIClient.createApi(requireContext()));
            cache.observeServerConflicts().observe(this, list -> {
                conflicts = list == null ? List.of() : list;
                render();
            });
        }
        render();
        return new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.sync_activity)
                .setView(scroll)
                .setNeutralButton(R.string.sync_now, (dialog, button) -> BusinessSync.request(requireContext()))
                .setPositiveButton(android.R.string.ok, null).create();
    }

    private void render() {
        if (rows == null || !isAdded()) return;
        rows.removeAllViews();
        if (operations.isEmpty() && conflicts.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText(R.string.sync_no_pending);
            rows.addView(empty);
        }
        java.util.Set<Integer> displayed = new java.util.HashSet<>();
        for (JsonObject item : conflicts) displayed.add(item.get("id").getAsInt());
        for (OfflineOperation op : operations) {
            if (op.conflictId != null && displayed.contains(op.conflictId)) continue;
            MaterialButton button = new MaterialButton(requireContext(), null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle);
            button.setText(getString(R.string.sync_operation_line, label(op.entity), op.localId, getString(state(op))));
            button.setOnClickListener(v -> showLocal(op));
            rows.addView(button, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        for (JsonObject conflict : conflicts) {
            MaterialButton button = new MaterialButton(requireContext(), null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle);
            button.setText(getString(R.string.sync_operation_line, label(conflict.get("resource").getAsString()),
                    conflict.get("entityId").getAsInt(), getString(R.string.sync_state_conflict)));
            button.setOnClickListener(v -> showConflict(conflict));
            rows.addView(button, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        for (OfflineOperation op : confirmed) {
            var line = new TextView(requireContext());
            line.setText(getString(R.string.sync_operation_line, label(op.entity),
                    op.remoteId > 0 ? op.remoteId : op.localId, getString(R.string.sync_state_confirmed)));
            rows.addView(line);
        }
    }

    private String label(String entity) {
        return getString(switch (entity) {
            case "proprietaires" -> R.string.lbl_owner;
            case "appartements" -> R.string.sync_apartment;
            case "location_services" -> R.string.sync_service;
            case "services" -> R.string.sync_catalog;
            default -> R.string.sync_rental;
        });
    }

    private static int state(OfflineOperation op) {
        return switch (op.state) {
            case OfflineOperation.CONFLICT -> R.string.sync_state_conflict;
            case OfflineOperation.REJECTED -> R.string.sync_state_rejected;
            case OfflineOperation.SENDING -> R.string.sync_state_sending;
            case OfflineOperation.RETRY -> R.string.sync_state_retry;
            default -> R.string.sync_state_waiting;
        };
    }

    private void showLocal(OfflineOperation op) {
        String message = getString(state(op));
        if (op.failure != null) {
            String reason = switch (op.failure) {
                case "owner_email_unavailable" -> getString(R.string.owner_email_conflict);
                case "rental_overlap" -> getString(R.string.sync_overlap_outcome);
                case "target_unavailable" -> getString(R.string.sync_target_unavailable);
                case "server_kept" -> getString(R.string.sync_server_kept_outcome);
                default -> op.failure;
            };
            message += "\n" + reason;
        }
        if ("locations".equals(op.entity)) {
            message += "\n\n" + values(R.string.sync_base_value, asJson(op.original));
            message += "\n" + values(R.string.sync_proposed_value, asJson(op.proposed));
        }
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(label(op.entity)).setMessage(message).setPositiveButton(android.R.string.ok, null);
        if (OfflineOperation.CONFLICT.equals(op.state) || OfflineOperation.REJECTED.equals(op.state)) {
            dialog.setNeutralButton(R.string.sync_abandon, (ignored, button) ->
                    new MaterialAlertDialogBuilder(requireContext()).setMessage(R.string.sync_abandon_confirm)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.sync_abandon, (confirm, action) ->
                                    writes.abandon(op.sequence, saved -> {
                                        if (isAdded() && !saved) Toast.makeText(requireContext(),
                                                R.string.sync_could_not_save, Toast.LENGTH_SHORT).show();
                                    })).show());
        }
        if ("rental_overlap".equals(op.failure) && "locations".equals(op.entity) && "POST".equals(op.action)) {
            dialog.setNegativeButton(R.string.sync_edit_proposal, (window, button) -> {
                JsonObject details = asJson(op.payload);
                chooseDates(java.time.OffsetDateTime.parse(details.get("dateDebut").getAsString()).toInstant(),
                        java.time.OffsetDateTime.parse(details.get("dateFin").getAsString()).toInstant(),
                        dates -> writes.correctOverlappingCreation(op.sequence, dates, this::announceResolution));
            });
        }
        dialog.show();
    }

    private void showConflict(JsonObject row) {
        JsonObject comparison = row.getAsJsonObject("comparison");
        OfflineOperation local = operations.stream().filter(operation -> operation.conflictId != null
                && operation.conflictId == row.get("id").getAsInt()).findFirst().orElse(null);
        String initial = local == null ? "" : values(R.string.sync_base_value, asJson(local.original)) + "\n";
        String text = initial + values(R.string.sync_detection_value, comparison.getAsJsonObject("server"))
                + "\n" + values(R.string.sync_proposed_value, comparison.getAsJsonObject("proposed"))
                + "\n" + row.get("createdAt").getAsString()
                + "\n\n" + getString(R.string.sync_revision_details,
                        row.get("baseRevision").getAsInt(), row.get("serverRevision").getAsInt(),
                        row.get("actorId").getAsInt());
        var dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.sync_state_conflict).setMessage(text)
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.sync_keep_server, (window, button) -> dismissServer(row.get("id").getAsInt()));
        String entity = row.get("resource").getAsString();
        if ("locations".equals(entity) && !comparison.getAsJsonObject("proposed").entrySet().isEmpty()) {
            dialog.setNegativeButton(R.string.sync_edit_proposal, (window, button) -> editProposal(row));
        } else if (List.of("appartements", "services").contains(entity)
                && row.has("action") && "PATCH".equals(row.get("action").getAsString())
                && !comparison.getAsJsonObject("proposed").entrySet().isEmpty()) {
            dialog.setNegativeButton(R.string.sync_edit_fields, (window, button) -> editFields(row, entity));
        }
        dialog.show();
    }

    private void dismissServer(int id) {
        SessionManager session = SessionManager.getInstance(requireContext());
        long generation = session.getSessionGeneration();
        APIClient.createApi(requireContext()).dismissConflict(id).enqueue(new retrofit2.Callback<>() {
            @Override
            public void onResponse(retrofit2.Call<Void> call, retrofit2.Response<Void> response) {
                if (response.errorBody() != null) response.errorBody().close();
                if (!isAdded() || !session.isSessionActive(generation)) return;
                if (response.isSuccessful()) {
                    writes.abandonConflict(id, saved -> { });
                    BusinessSync.requestAfterWrite(requireContext());
                } else {
                    showActionError();
                }
            }

            @Override
            public void onFailure(retrofit2.Call<Void> call, Throwable error) {
                if (isAdded() && session.isSessionActive(generation)) showActionError();
            }
        });
    }

    private void editFields(JsonObject row, String entity) {
        SessionManager session = SessionManager.getInstance(requireContext());
        long generation = session.getSessionGeneration();
        APIClient.createApi(requireContext()).getOfflineTarget(entity + "/" + row.get("entityId").getAsInt())
                .enqueue(new retrofit2.Callback<>() {
                    @Override
                    public void onResponse(retrofit2.Call<JsonObject> call, retrofit2.Response<JsonObject> response) {
                        if (response.errorBody() != null) response.errorBody().close();
                        if (!isAdded() || !session.isSessionActive(generation)) return;
                        if (!response.isSuccessful() || response.body() == null) showActionError();
                        else showFieldEditor(row, entity, response.body());
                    }

                    @Override
                    public void onFailure(retrofit2.Call<JsonObject> call, Throwable error) {
                        if (isAdded() && session.isSessionActive(generation)) showActionError();
                    }
                });
    }

    private void showFieldEditor(JsonObject row, String entity, JsonObject current) {
        var requested = row.getAsJsonObject("comparison").getAsJsonObject("proposed");
        LinearLayout form = new LinearLayout(requireContext());
        form.setOrientation(LinearLayout.VERTICAL);
        var fields = new java.util.LinkedHashMap<String, android.widget.EditText>();
        for (var item : requested.entrySet()) {
            String name = item.getKey();
            var label = new TextView(requireContext());
            label.setText(getString(fieldLabel(name)) + " · " + getString(R.string.sync_current_value, field(current, name)));
            var input = new android.widget.EditText(requireContext());
            input.setSingleLine(true);
            input.setContentDescription(getString(fieldLabel(name)));
            if (!item.getValue().isJsonNull()) input.setText(item.getValue().getAsString());
            form.addView(label);
            form.addView(input);
            fields.put(name, input);
        }
        ScrollView scroll = new ScrollView(requireContext());
        scroll.addView(form);
        var editor = new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.sync_edit_fields)
                .setView(scroll).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.detail_save, null).show();
        editor.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            JsonObject proposal = new JsonObject();
            for (var item : fields.entrySet()) {
                String name = item.getKey();
                String value = item.getValue().getText().toString().trim();
                try {
                    switch (name) {
                        case "actif" -> {
                            if (!"true".equals(value) && !"false".equals(value)) throw new IllegalArgumentException();
                            proposal.addProperty(name, Boolean.parseBoolean(value));
                        }
                        case "tarif", "dureeEstimee", "nbKitDispo" -> {
                            Integer number = value.isEmpty() ? null : Integer.valueOf(value);
                            if (number != null && number < 0) throw new IllegalArgumentException();
                            proposal.addProperty(name, number);
                        }
                        default -> {
                            if (value.isEmpty() || value.length() > 255) throw new IllegalArgumentException();
                            proposal.addProperty(name, value);
                        }
                    }
                } catch (IllegalArgumentException error) {
                    item.getValue().setError(getString(R.string.sync_invalid_value));
                    return;
                }
            }
            editor.dismiss();
            writes.resolveFields(row.get("id").getAsInt(), entity, current, proposal, this::announceResolution);
        });
    }

    private static int fieldLabel(String key) {
        return switch (key) {
            case "nbKitDispo" -> R.string.sync_field_kits;
            case "actif" -> R.string.sync_field_active;
            case "tarif" -> R.string.sync_field_rate;
            case "typeTarification" -> R.string.sync_field_rate_type;
            case "dureeEstimee" -> R.string.sync_field_duration;
            default -> R.string.sync_field_name;
        };
    }

    private void editProposal(JsonObject row) {
        SessionManager session = SessionManager.getInstance(requireContext());
        long generation = session.getSessionGeneration();
        APIClient.createApi(requireContext()).getLocation(row.get("entityId").getAsInt())
                .enqueue(new retrofit2.Callback<>() {
                    @Override
                    public void onResponse(retrofit2.Call<com.ShinKaruma.conciergerie.pojo.LocationDetail> call,
                                           retrofit2.Response<com.ShinKaruma.conciergerie.pojo.LocationDetail> result) {
                        if (result.errorBody() != null) result.errorBody().close();
                        if (!isAdded() || !session.isSessionActive(generation)) return;
                        var server = result.body();
                        if (!result.isSuccessful() || server == null) {
                            showActionError();
                            return;
                        }
                        showDateEditor(row, server);
                    }

                    @Override
                    public void onFailure(retrofit2.Call<com.ShinKaruma.conciergerie.pojo.LocationDetail> call,
                                          Throwable error) {
                        if (isAdded() && session.isSessionActive(generation)) showActionError();
                    }
                });
    }

    private void showDateEditor(JsonObject row, com.ShinKaruma.conciergerie.pojo.LocationDetail server) {
        var proposed = row.getAsJsonObject("comparison").getAsJsonObject("proposed");
        chooseDates(date(proposed, "dateDebut", server.getDateDebut().toInstant()),
                date(proposed, "dateFin", server.getDateFin().toInstant()),
                dates -> writes.resolveRentalDates(row.get("id").getAsInt(), server, dates, this::announceResolution));
    }

    private void chooseDates(java.time.Instant start, java.time.Instant end,
                             java.util.function.Consumer<com.ShinKaruma.conciergerie.adders.LocationDates> save) {
        var zone = com.ShinKaruma.conciergerie.adders.RentalDatePicker.ZONE;
        java.time.ZonedDateTime[] dates = {start.atZone(zone), end.atZone(zone)};
        LinearLayout form = new LinearLayout(requireContext());
        form.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < dates.length; i++) {
            int index = i;
            int label = i == 0 ? R.string.location_arrival_date : R.string.location_departure_date;
            MaterialButton button = new MaterialButton(requireContext());
            button.setText(getString(label, dates[i].toLocalDateTime().toString()));
            button.setOnClickListener(v -> com.ShinKaruma.conciergerie.adders.RentalDatePicker.pick(
                    requireContext(), dates[index], updated -> {
                        dates[index] = updated;
                        button.setText(getString(label, updated.toLocalDateTime().toString()));
                    }));
            form.addView(button);
        }
        var editor = new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.sync_edit_proposal)
                .setView(form).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.detail_save, null).show();
        editor.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!dates[1].isAfter(dates[0])) {
                showActionError();
                return;
            }
            editor.dismiss();
            save.accept(new com.ShinKaruma.conciergerie.adders.LocationDates(dates[0].toInstant(), dates[1].toInstant()));
        });
    }

    private void announceResolution(boolean saved) {
        if (!isAdded()) return;
        if (!saved) showActionError();
        else Toast.makeText(requireContext(), R.string.sync_saved_locally, Toast.LENGTH_SHORT).show();
    }

    private static java.time.Instant date(JsonObject source, String field, java.time.Instant fallback) {
        return source.has(field) ? java.time.OffsetDateTime.parse(source.get(field).getAsString()).toInstant() : fallback;
    }

    private void showActionError() {
        Toast.makeText(requireContext(), R.string.sync_resolution_failed, Toast.LENGTH_SHORT).show();
    }

    private String values(int label, JsonObject data) {
        if (data == null) return getString(label, "—");
        String value = data.has("dateDebut") || data.has("dateFin")
                ? field(data, "dateDebut") + " → " + field(data, "dateFin")
                : data.has("statut") ? field(data, "statut") : compareFields(data);
        return getString(label, value);
    }

    private String compareFields(JsonObject data) {
        var labels = new java.util.ArrayList<String>();
        for (String key : List.of("nom", "nbKitDispo", "actif", "tarif", "typeTarification", "dureeEstimee")) {
            if (data.has(key)) labels.add(getString(fieldLabel(key)) + " " + field(data, key));
        }
        return labels.isEmpty() ? "—" : String.join(" · ", labels);
    }

    private static String field(JsonObject source, String key) {
        return source.has(key) && !source.get(key).isJsonNull() ? source.get(key).getAsString() : "—";
    }

    private static JsonObject asJson(String payload) {
        return payload == null ? null : com.google.gson.JsonParser.parseString(payload).getAsJsonObject();
    }
}

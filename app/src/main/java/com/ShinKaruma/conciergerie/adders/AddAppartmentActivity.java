package com.ShinKaruma.conciergerie.adders;

import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.ShinKaruma.conciergerie.AccountProtectedActivity;
import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.Proprietaire;
import com.ShinKaruma.conciergerie.pojo.User;
import com.ShinKaruma.conciergerie.repository.BusinessSyncRepository;
import com.google.android.material.appbar.MaterialToolbar;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class AddAppartmentActivity extends AccountProtectedActivity {
    public static final String EXTRA_APPARTEMENT_ID = "appartement_id";
    private static final String STATE_OWNER = "owner_id";
    private APIInterface api;
    private SessionManager session;
    private long generation;
    private int apartmentId;
    private int kits;
    private Spinner owners;
    private MenuItem saveAction;
    private boolean saving;
    private Call<?> load;
    private boolean cachedDetails;
    private boolean cachedOwners;
    private List<Proprietaire> lastOwners = List.of();
    private int ownerAfterSync;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_add_appartment);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        toolbar.inflateMenu(R.menu.form_actions);
        saveAction = toolbar.getMenu().findItem(R.id.action_save_form);
        saveAction.setEnabled(false);
        saveAction.setOnMenuItemClickListener(item -> {
            submit();
            return true;
        });

        session = SessionManager.getInstance(this);
        generation = session.getSessionGeneration();
        api = APIClient.createApi(this);
        owners = findViewById(R.id.proprietaireSpinner);
        owners.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Proprietaire selected = (Proprietaire) parent.getItemAtPosition(position);
                saveAction.setEnabled(!saving && selected != null && selected.getProprietaireId() != 0);
                if (selected != null && selected.getProprietaireId() != 0) ownerAfterSync = 0;
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                saveAction.setEnabled(false);
            }
        });

        apartmentId = getIntent().getIntExtra(EXTRA_APPARTEMENT_ID, 0);
        int selectedOwner = savedInstanceState == null ? 0 : savedInstanceState.getInt(STATE_OWNER);
        setupOwnerCreation(selectedOwner);
        if (apartmentId == 0) {
            loadOwners(null, selectedOwner);
            return;
        }
        setTitle(R.string.edit_apartment_title);
        toolbar.setTitle(R.string.edit_apartment_title);
        if (!session.isSessionActive(generation)) return;
        new BusinessSyncRepository(session, generation, api).observeApartment(apartmentId).observe(this, apartment -> {
            if (apartment == null || cachedDetails || !session.isSessionActive(generation)) return;
            cachedDetails = true;
            kits = apartment.getNbKitsDispo();
            if (savedInstanceState == null) {
                field(R.id.txtAppartmentName).setText(apartment.getNom());
                field(R.id.txtAddress).setText(apartment.getLieu());
                field(R.id.txtAppartmentNumber).setText(apartment.getNumero());
                field(R.id.txtKeyCode).setText(apartment.getCodeCle());
                field(R.id.txtDoorCode).setText(apartment.getCodePorte());
            }
            loadOwners(apartment.getProprietaire(), selectedOwner);
        });
        com.ShinKaruma.conciergerie.sync.BusinessSync.request(this);
    }
    private void loadOwners(Proprietaire originalOwner, int selectedOwner) {
        if (session.isSessionActive(generation)) {
            new BusinessSyncRepository(session, generation, api).observeOwners().observe(this, owners -> {
                if (owners == null || !session.isSessionActive(generation)) return;
                lastOwners = owners;
                Proprietaire selected = (Proprietaire) this.owners.getSelectedItem();
                int preferred = (!cachedOwners || selected == null) ? selectedOwner : selected.getProprietaireId();
                cachedOwners = true;
                showOwners(owners, originalOwner, preferred);
            });
        }
        Call<List<Proprietaire>> request = api.getProprietaires();
        load = request;
        request.enqueue(result(response -> {
            if (cachedOwners) return;
            if (!response.isSuccessful() || response.body() == null) {
                showError();
                return;
            }
            lastOwners = response.body();
            showOwners(lastOwners, originalOwner, selectedOwner);
        }));
    }

    private void setupOwnerCreation(int selectedOwner) {
        if (!session.isSessionActive(generation)) return;
        View addOwner = findViewById(R.id.addOwnerFromApartment);
        User current = session.getCurrentUser();
        addOwner.setVisibility(current != null && "CONCIERGE".equals(current.getType()) ? View.VISIBLE : View.GONE);
        var repository = new BusinessSyncRepository(session, generation, api);
        repository.observeConcierge().observe(this, role -> {
            User account = session.getCurrentUser();
            boolean staff = account == null ? Boolean.TRUE.equals(role) : "CONCIERGE".equals(account.getType());
            addOwner.setVisibility(staff ? View.VISIBLE : View.GONE);
            owners.setEnabled(staff);
        });
        watchOwnerId(selectedOwner);
        addOwner.setOnClickListener(v -> {
            if (session.getDirectoryScope(generation) == null) return;
            com.ShinKaruma.conciergerie.account.OwnerForm.show(this, null, draft ->
                    new com.ShinKaruma.conciergerie.repository.OfflineWrites(this, session, generation)
                            .saveOwner(draft, id -> {
                                if (isFinishing() || isDestroyed() || !session.isSessionActive(generation)) return;
                                if (id == null) {
                                    Toast.makeText(this, R.string.sync_could_not_save, Toast.LENGTH_SHORT).show();
                                } else {
                                    ownerAfterSync = 0;
                                    showOwners(lastOwners, draft.toOwner(id), id);
                                    watchOwnerId(id);
                                }
                            }));
        });
    }

    private void watchOwnerId(int localId) {
        if (localId >= 0) return;
        var source = session.getDatabase(generation).offlineOperationDao().observeReconciled(
                session.getCurrentUserId(), com.ShinKaruma.conciergerie.repository.OfflineWrites.OWNER, localId);
        source.observe(this, id -> {
            if (id == null || !session.isSessionActive(generation)) return;
            source.removeObservers(this);
            Proprietaire selected = (Proprietaire) owners.getSelectedItem();
            if (selected == null || selected.getProprietaireId() == 0
                    || selected.getProprietaireId() == localId || ownerAfterSync == localId) {
                ownerAfterSync = id;
                showOwners(lastOwners, null, id);
            }
        });
    }

    private void showOwners(List<Proprietaire> data, Proprietaire originalOwner, int selectedOwner) {
        List<Proprietaire> choices = new ArrayList<>(data);
        int preferred = ownerAfterSync != 0 ? ownerAfterSync : selectedOwner;
        Proprietaire prior = (Proprietaire) owners.getSelectedItem();
        if (preferred < 0 && prior != null && prior.getProprietaireId() == preferred
                && findOwner(choices, preferred) < 0) choices.add(prior);
        if (originalOwner != null) {
            if (preferred == 0) {
                preferred = originalOwner.getProprietaireId();
            }
            if (findOwner(choices, originalOwner.getProprietaireId()) < 0) {
                choices.add(originalOwner);
            }
        }
        int position = findOwner(choices, preferred);
        if (preferred != 0 && position < 0 && !choices.isEmpty()) {
            choices.add(0, new Proprietaire(0, new User(null, null, null, getString(R.string.owner_select),
                    "", null, null, null), null));
            ownerAfterSync = preferred;
        }
        ArrayAdapter<Proprietaire> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, choices);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        owners.setAdapter(adapter);
        if (position >= 0) {
            owners.setSelection(position);
            ownerAfterSync = 0;
        } else if (preferred != 0) {
            ownerAfterSync = preferred;
        }
        User current = session.getCurrentUser();
        if (current != null) owners.setEnabled("CONCIERGE".equals(current.getType()));
        saveAction.setEnabled(!saving && !choices.isEmpty() && (preferred == 0 || position >= 0));
    }

    private static int findOwner(List<Proprietaire> choices, int id) {
        for (int i = 0; i < choices.size(); i++) {
            if (choices.get(i).getProprietaireId() == id) {
                return i;
            }
        }
        return -1;
    }

    private void submit() {
        if (saving || !session.isSessionActive(generation)) return;
        EditText name = field(R.id.txtAppartmentName);
        EditText address = field(R.id.txtAddress);
        EditText number = field(R.id.txtAppartmentNumber);
        boolean validName = required(name);
        boolean validAddress = required(address);
        boolean validNumber = required(number);
        if (!validName || !validAddress || !validNumber) {
            (!validName ? name : !validAddress ? address : number).requestFocus();
            return;
        }
        Proprietaire owner = (Proprietaire) owners.getSelectedItem();
        if (owner == null || owner.getProprietaireId() == 0) {
            return;
        }

        AppartementCreateDTO dto = new AppartementCreateDTO(owner, value(name), value(address),
                value(number), value(field(R.id.txtKeyCode)), value(field(R.id.txtDoorCode)), kits);
        saving = true;
        saveAction.setEnabled(false);
        new com.ShinKaruma.conciergerie.repository.OfflineWrites(this, session, generation)
                .saveApartment(apartmentId, dto, owner, saved -> {
                    if (isFinishing() || isDestroyed() || !session.isSessionActive(generation)) return;
                    if (saved) {
                        Toast.makeText(this, R.string.sync_saved_locally, Toast.LENGTH_SHORT).show();
                        setResult(RESULT_OK);
                        finish();
                    } else {
                        saving = false;
                        Proprietaire selected = (Proprietaire) owners.getSelectedItem();
                        saveAction.setEnabled(selected != null && selected.getProprietaireId() != 0);
                        Toast.makeText(this, R.string.sync_could_not_save, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private <T> Callback<T> result(Consumer<Response<T>> success) {
        return new Callback<T>() {
            @Override
            public void onResponse(Call<T> call, Response<T> response) {
                if (isCurrent(call)) {
                    success.accept(response);
                }
            }

            @Override
            public void onFailure(Call<T> call, Throwable error) {
                if (isCurrent(call)) {
                    showError();
                }
            }
        };
    }

    private boolean isCurrent(Call<?> call) {
        return !call.isCanceled() && !isFinishing() && !isDestroyed() && session.isGenerationCurrent(generation);
    }

    private void showError() {
        Toast.makeText(this, R.string.error_api_access, Toast.LENGTH_LONG).show();
    }

    private EditText field(int id) {
        return findViewById(id);
    }

    private boolean required(EditText field) {
        if (value(field).isEmpty()) {
            field.setError(getString(R.string.error_empty_fields));
            return false;
        }
        return true;
    }

    private static String value(EditText field) {
        return field.getText().toString().trim();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        Proprietaire owner = (Proprietaire) owners.getSelectedItem();
        if (owner != null && owner.getProprietaireId() != 0) {
            state.putInt(STATE_OWNER, owner.getProprietaireId());
        } else if (ownerAfterSync != 0) {
            state.putInt(STATE_OWNER, ownerAfterSync);
        }
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        if (load != null) {
            load.cancel();
        }
        super.onDestroy();
    }
}

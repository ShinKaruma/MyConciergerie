package com.ShinKaruma.conciergerie.adders;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.widget.Toolbar;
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
    private Button submit;
    private Call<?> load;
    private boolean cachedDetails;
    private boolean cachedOwners;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_add_appartment);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        session = SessionManager.getInstance(this);
        generation = session.getSessionGeneration();
        api = APIClient.createApi(this);
        owners = findViewById(R.id.proprietaireSpinner);
        submit = findViewById(R.id.btnAppartmentAdd);
        submit.setEnabled(false);
        submit.setOnClickListener(view -> submit());

        apartmentId = getIntent().getIntExtra(EXTRA_APPARTEMENT_ID, 0);
        int selectedOwner = savedInstanceState == null ? 0 : savedInstanceState.getInt(STATE_OWNER);
        if (apartmentId == 0) {
            loadOwners(null, selectedOwner);
            return;
        }
        setTitle(R.string.edit_apartment_title);
        toolbar.setTitle(R.string.edit_apartment_title);
        submit.setText(R.string.detail_save);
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
                if (cachedOwners || owners == null || !session.isSessionActive(generation)) return;
                cachedOwners = true;
                Proprietaire selected = (Proprietaire) this.owners.getSelectedItem();
                showOwners(owners, originalOwner, selected == null ? selectedOwner : selected.getProprietaireId());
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
            showOwners(response.body(), originalOwner, selectedOwner);
        }));
    }

    private void showOwners(List<Proprietaire> data, Proprietaire originalOwner, int selectedOwner) {
        List<Proprietaire> choices = new ArrayList<>(data);
        int preferred = selectedOwner;
        if (originalOwner != null) {
            if (preferred == 0) {
                preferred = originalOwner.getProprietaireId();
            }
            if (findOwner(choices, originalOwner.getProprietaireId()) < 0) {
                choices.add(originalOwner);
            }
        }
        ArrayAdapter<Proprietaire> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, choices);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        owners.setAdapter(adapter);
        int position = findOwner(choices, preferred);
        if (position >= 0) {
            owners.setSelection(position);
        }
        User current = session.getCurrentUser();
        owners.setEnabled(current == null || !"PROPRIETAIRE".equals(current.getType()));
        submit.setEnabled(!choices.isEmpty());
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
        EditText name = field(R.id.txtAppartmentName);
        EditText address = field(R.id.txtAddress);
        EditText number = field(R.id.txtAppartmentNumber);
        boolean valid = required(name) & required(address) & required(number);
        Proprietaire owner = (Proprietaire) owners.getSelectedItem();
        if (!valid || owner == null) {
            return;
        }

        AppartementCreateDTO dto = new AppartementCreateDTO(owner, value(name), value(address),
                value(number), value(field(R.id.txtKeyCode)), value(field(R.id.txtDoorCode)), kits);
        submit.setEnabled(false);
        if (!session.isSessionActive(generation)) return;
        new com.ShinKaruma.conciergerie.repository.OfflineWrites(this, session, generation)
                .saveApartment(apartmentId, dto, owner, saved -> {
                    if (isFinishing() || isDestroyed() || !session.isSessionActive(generation)) return;
                    if (saved) {
                        Toast.makeText(this, R.string.sync_saved_locally, Toast.LENGTH_SHORT).show();
                        setResult(RESULT_OK);
                        finish();
                    } else {
                        submit.setEnabled(true);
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
        if (owner != null) {
            state.putInt(STATE_OWNER, owner.getProprietaireId());
        }
        super.onSaveInstanceState(state);
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }

    @Override
    protected void onDestroy() {
        if (load != null) {
            load.cancel();
        }
        super.onDestroy();
    }
}

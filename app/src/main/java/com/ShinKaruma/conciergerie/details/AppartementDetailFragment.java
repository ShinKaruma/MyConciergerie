package com.ShinKaruma.conciergerie.details;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.adders.AddAppartmentActivity;
import com.ShinKaruma.conciergerie.cardAdapters.LocationAdapter;
import com.ShinKaruma.conciergerie.database.AppartementWithLocations;
import com.ShinKaruma.conciergerie.database.LocationEntity;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.repository.AppartementRepository;
import com.facebook.shimmer.ShimmerFrameLayout;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

import retrofit2.Call;

public class AppartementDetailFragment extends Fragment {
    private static final String ARG_ID = "idAppartement";

    private LiveData<AppartementWithLocations> cachedDetails;
    private Call<?> refresh;
    private AppartementRepository repository;
    private int currentId;

    private final ActivityResultLauncher<Intent> editAppartement = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == Activity.RESULT_OK && repository != null) {
                    if (refresh != null) {
                        refresh.cancel();
                    }
                    refresh = repository.refreshDetails(currentId, success -> {});
                }
            });

    public static AppartementDetailFragment newInstance(int id) {
        AppartementDetailFragment fragment = new AppartementDetailFragment();
        Bundle args = new Bundle();
        args.putInt(ARG_ID, id);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_appartement_detail, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        MaterialToolbar toolbar = view.findViewById(R.id.detailToolbar);
        toolbar.inflateMenu(R.menu.detail_actions);
        setActionsEnabled(toolbar, false);
        toolbar.setNavigationOnClickListener(v -> getParentFragmentManager().popBackStack());

        ShimmerFrameLayout shimmer = view.findViewById(R.id.shimmerLayout);
        View content = view.findViewById(R.id.scrollDetailAppartement);
        RecyclerView recycler = view.findViewById(R.id.recyclerLocations);
        LocationAdapter adapter = new LocationAdapter(id -> LocationDetailFragment.open(this, id));
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        recycler.setAdapter(adapter);

        Bundle args = getArguments();
        int id = args == null ? -1 : args.getInt(ARG_ID, args.getInt("appartement_id", -1));
        if (id == 0) {
            stopLoading(shimmer);
            return;
        }
        currentId = id;
        toolbar.setTitle(getString(R.string.apartment_detail_title, id));
        toolbar.setOnMenuItemClickListener(item -> {
            if (repository == null) {
                return false;
            }
            if (item.getItemId() == R.id.action_edit_detail) {
                Intent intent = new Intent(requireContext(), AddAppartmentActivity.class)
                        .putExtra(AddAppartmentActivity.EXTRA_APPARTEMENT_ID, id);
                editAppartement.launch(intent);
                return true;
            }
            if (item.getItemId() == R.id.action_delete_detail) {
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.delete_apartment_title)
                        .setMessage(R.string.delete_apartment_confirm)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.detail_delete, (dialog, button) -> deleteAppartement(toolbar))
                        .show();
                return true;
            }
            return false;
        });
        shimmer.startShimmer();

        SessionManager session = SessionManager.getInstance(requireContext());
        session.observeActiveSession().observe(getViewLifecycleOwner(), generation -> {
            stopObserving();
            content.setVisibility(View.GONE);
            setActionsEnabled(toolbar, false);
            if (generation == null || !session.isSessionActive(generation)) {
                stopLoading(shimmer);
                return;
            }

            shimmer.setVisibility(View.VISIBLE);
            shimmer.startShimmer();
            repository = new AppartementRepository(
                    session, generation, APIClient.createApi(requireContext()));
            cachedDetails = repository.observeDetails(id);
            cachedDetails.observe(getViewLifecycleOwner(), details -> {
                if (details != null && session.isSessionActive(generation)) {
                    currentId = details.appartement.serverId;
                    render(view, adapter, details);
                    setActionsEnabled(toolbar, true);
                    stopLoading(shimmer);
                    content.setVisibility(View.VISIBLE);
                }
            });
            refresh = repository.refreshDetails(id, success -> {
                if (!success && getView() == view && content.getVisibility() != View.VISIBLE) {
                    stopLoading(shimmer);
                    Toast.makeText(requireContext(), R.string.error_api_access, Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void deleteAppartement(MaterialToolbar toolbar) {
        if (repository == null || !toolbar.getMenu().findItem(R.id.action_delete_detail).isEnabled()) {
            return;
        }
        setActionsEnabled(toolbar, false);
        if (refresh != null) {
            refresh.cancel();
            refresh = null;
        }
        SessionManager session = SessionManager.getInstance(requireContext());
        long generation = session.getSessionGeneration();
        new com.ShinKaruma.conciergerie.repository.OfflineWrites(requireContext(), session, generation)
                .deleteApartment(currentId, saved -> {
            if (getView() == null) {
                return;
            }
            if (saved) {
                getParentFragmentManager().popBackStack();
            } else {
                setActionsEnabled(toolbar, true);
                Toast.makeText(requireContext(), R.string.sync_could_not_save, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void setActionsEnabled(MaterialToolbar toolbar, boolean enabled) {
        toolbar.getMenu().findItem(R.id.action_edit_detail).setEnabled(enabled);
        toolbar.getMenu().findItem(R.id.action_delete_detail).setEnabled(enabled);
    }

    private void render(View view, LocationAdapter adapter, AppartementWithLocations details) {
        ((TextView) view.findViewById(R.id.tvNomAppartement)).setText(details.appartement.name);
        ((TextView) view.findViewById(R.id.tvAdresseAppartement)).setText(details.appartement.address);
        ((TextView) view.findViewById(R.id.tvProprietaire)).setText(details.appartement.ownerName);
        view.findViewById(R.id.stayCacheStatus).setVisibility(
                details.appartement.detailsSynced ? View.GONE : View.VISIBLE);

        List<LocationEntity> stays = new ArrayList<>(details.locations);
        stays.sort(Comparator.comparingInt(location -> location.displayOrder));
        Date now = new Date();
        LocationEntity active = null;
        for (LocationEntity stay : stays) {
            if (stay.isActiveAt(now)) {
                active = stay;
                break;
            }
        }

        View activeCard = view.findViewById(R.id.cardLocationActive);
        activeCard.setVisibility(active == null ? View.GONE : View.VISIBLE);
        if (active != null) {
            int locationId = active.serverId;
            activeCard.setOnClickListener(v -> LocationDetailFragment.open(this, locationId));
            LocationAdapter.showTenant(view.findViewById(R.id.tvLocataire), active);
            ((TextView) view.findViewById(R.id.tvDatesLocation)).setText(LocationAdapter.formatDates(active));
        }
        adapter.setLocations(stays);
    }

    private static void stopLoading(ShimmerFrameLayout shimmer) {
        shimmer.stopShimmer();
        shimmer.setVisibility(View.GONE);
    }

    private void stopObserving() {
        repository = null;
        if (cachedDetails != null) {
            cachedDetails.removeObservers(getViewLifecycleOwner());
            cachedDetails = null;
        }
        if (refresh != null) {
            refresh.cancel();
            refresh = null;
        }
    }

    @Override
    public void onDestroyView() {
        stopObserving();
        super.onDestroyView();
    }
}

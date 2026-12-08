package com.ShinKaruma.conciergerie;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.ShinKaruma.conciergerie.cardAdapters.AppartementAdapter;
import com.ShinKaruma.conciergerie.database.AppartementEntity;
import com.ShinKaruma.conciergerie.details.AppartementDetailFragment;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.Appartement;
import com.ShinKaruma.conciergerie.repository.AppartementRepository;
import com.facebook.shimmer.ShimmerFrameLayout;

import java.util.Collections;
import java.util.List;

import retrofit2.Call;

public class AppartementsFragment extends Fragment {

    private LiveData<List<AppartementEntity>> cachedAppartements;
    private Call<List<Appartement>> refreshCall;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_appartements, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        ShimmerFrameLayout shimmer = view.findViewById(R.id.shimmerLayout);
        RecyclerView recycler = view.findViewById(R.id.recyclerAppartements);
        recycler.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        AppartementAdapter adapter = new AppartementAdapter(
                Collections.emptyList(), (appartement, sharedView) -> openDetail(appartement.serverId));
        recycler.setAdapter(adapter);

        SessionManager session = SessionManager.getInstance(requireContext());
        session.observeActiveSession().observe(getViewLifecycleOwner(), generation -> {
            stopObserving();
            adapter.setAppartements(Collections.emptyList());
            shimmer.stopShimmer();
            shimmer.setVisibility(View.GONE);
            recycler.setVisibility(View.VISIBLE);
            if (generation == null || !session.isSessionActive(generation)) {
                return;
            }

            AppartementRepository repository = new AppartementRepository(
                    session, generation, APIClient.createApi(requireContext()));
            shimmer.setVisibility(View.VISIBLE);
            shimmer.startShimmer();

            cachedAppartements = repository.observeAppartements();
            cachedAppartements.observe(getViewLifecycleOwner(), appartements -> {
                if (!session.isSessionActive(generation)) {
                    return;
                }
                adapter.setAppartements(appartements);
                if (!appartements.isEmpty()) {
                    shimmer.stopShimmer();
                    shimmer.setVisibility(View.GONE);
                }
            });
            refreshCall = repository.refresh(success -> {
                if (getView() != view || !session.isSessionActive(generation)) {
                    return;
                }
                shimmer.stopShimmer();
                shimmer.setVisibility(View.GONE);
                if (!success && adapter.getItemCount() == 0) {
                    Toast.makeText(requireContext(), R.string.error_api_access, Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void openDetail(int serverId) {
        AppartementDetailFragment fragment = new AppartementDetailFragment();
        Bundle arguments = new Bundle();
        arguments.putInt("idAppartement", serverId);
        fragment.setArguments(arguments);
        requireActivity().getSupportFragmentManager()
                .beginTransaction()
                .setReorderingAllowed(true)
                .setCustomAnimations(
                        R.anim.slide_in_right, R.anim.slide_out_left,
                        R.anim.slide_in_left, R.anim.slide_out_right)
                .replace(R.id.mainContainer, fragment)
                .addToBackStack(null)
                .commit();
    }

    private void stopObserving() {
        if (refreshCall != null) {
            refreshCall.cancel();
            refreshCall = null;
        }
        if (cachedAppartements != null) {
            cachedAppartements.removeObservers(getViewLifecycleOwner());
            cachedAppartements = null;
        }
    }

    @Override
    public void onDestroyView() {
        stopObserving();
        super.onDestroyView();
    }
}

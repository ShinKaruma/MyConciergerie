package com.ShinKaruma.conciergerie;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.ShinKaruma.conciergerie.cardAdapters.PlanningAdapter;
import com.ShinKaruma.conciergerie.details.LocationDetailFragment;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.PlanningDaySummary;
import com.ShinKaruma.conciergerie.repository.ScheduleRepository;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import retrofit2.Call;

public class LocationFragment extends Fragment {
    private LiveData<List<PlanningDaySummary>> cachedPlanning;
    private Call<?> refresh;

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_location, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        RecyclerView recycler = view.findViewById(R.id.recyclerPlanning);
        TextView status = view.findViewById(R.id.planningStatus);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        PlanningAdapter adapter = new PlanningAdapter(id -> LocationDetailFragment.open(this, id));
        recycler.setAdapter(adapter);

        SessionManager session = SessionManager.getInstance(requireContext());
        session.observeActiveSession().observe(getViewLifecycleOwner(), generation -> {
            stopObserving();
            adapter.setDays(Collections.emptyList());
            status.setVisibility(View.GONE);
            if (generation == null || !session.isSessionActive(generation)) {
                return;
            }

            ScheduleRepository repository = new ScheduleRepository(
                    session, generation, APIClient.createApi(requireContext()));
            cachedPlanning = repository.observePlanning();
            cachedPlanning.observe(getViewLifecycleOwner(), days -> {
                if (!session.isSessionActive(generation)) {
                    return;
                }
                List<PlanningDaySummary> upcoming = new ArrayList<>();
                if (days != null) {
                    String today = LocalDate.now().toString();
                    for (PlanningDaySummary day : days) {
                        if (day.date.compareTo(today) >= 0) {
                            upcoming.add(day);
                        }
                    }
                }
                adapter.setDays(upcoming);
                status.setText(days == null ? R.string.schedule_not_synced : R.string.planning_empty);
                status.setVisibility(upcoming.isEmpty() ? View.VISIBLE : View.GONE);
            });
            refresh = repository.refreshPlanning();
        });
    }

    private void stopObserving() {
        if (cachedPlanning != null) {
            cachedPlanning.removeObservers(getViewLifecycleOwner());
            cachedPlanning = null;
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

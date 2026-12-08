package com.ShinKaruma.conciergerie;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.activity.OnBackPressedCallback;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.viewpager2.widget.ViewPager2;

import com.ShinKaruma.conciergerie.account.AccountFragment;
import com.ShinKaruma.conciergerie.adders.AddAppartmentActivity;
import com.ShinKaruma.conciergerie.services.ServiceCatalogFragment;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.notifications.RentalReminders;
import com.ShinKaruma.conciergerie.pojo.User;
import com.ShinKaruma.conciergerie.repository.BusinessSyncRepository;
import com.ShinKaruma.conciergerie.sync.BusinessSync;
import java.util.Date;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class HomeFragment extends Fragment {

    private MaterialToolbar toolbar;
    private LiveData<Long> lastSyncSource;
    private Long lastSync;

    public HomeFragment() {}

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             ViewGroup container,
                             Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view,
                              @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        toolbar = view.findViewById(R.id.homeToolbar);
        toolbar.inflateMenu(R.menu.toolbar_menu);
        toolbar.getMenu().findItem(R.id.action_account).setOnMenuItemClickListener(item -> {
            AccountFragment.open(this);
            return true;
        });

        ViewPager2 viewPager = view.findViewById(R.id.homeViewPager);
        TabLayout tabLayout = view.findViewById(R.id.homeTabLayout);

        MainPagerAdapter adapter = new MainPagerAdapter(this);
        viewPager.setAdapter(adapter);
        viewPager.setUserInputEnabled(false);

        new TabLayoutMediator(tabLayout, viewPager,
                (tab, position) -> {
                    switch (position) {
                        case 0:
                            tab.setText(getString(R.string.home_calendar));
                            break;
                        case 1:
                            tab.setText(getString(R.string.planning));
                            break;
                        case 2:
                            tab.setText(getString(R.string.home_apartments));
                            break;
                    }
                }).attach();

        observeSyncStatus(view);
        setupHomeActions(view);
        loadUserInfo();
    }

    private void observeSyncStatus(View view) {
        TextView status = view.findViewById(R.id.homeSyncStatus);
        SessionManager session = SessionManager.getInstance(requireContext());
        lastSync = null;
        session.observeActiveSession().observe(getViewLifecycleOwner(), generation -> {
            if (lastSyncSource != null) lastSyncSource.removeObservers(getViewLifecycleOwner());
            lastSyncSource = null;
            lastSync = null;
            showSyncStatus(status);
            if (generation == null || !session.isSessionActive(generation)) return;
            lastSyncSource = new BusinessSyncRepository(session, generation, APIClient.createApi(requireContext()))
                    .observeLastSync();
            lastSyncSource.observe(getViewLifecycleOwner(), timestamp -> {
                if (!session.isSessionActive(generation)) return;
                lastSync = timestamp;
                showSyncStatus(status);
            });
        });
        BusinessSync.connectivity().observe(getViewLifecycleOwner(), online -> showSyncStatus(status));
    }

    private void showSyncStatus(TextView status) {
        boolean online = BusinessSync.isOnline(requireContext());
        if (lastSync == null) {
            status.setText(online ? R.string.schedule_not_synced : R.string.sync_offline);
            return;
        }
        Date time = new Date(lastSync);
        String date = android.text.format.DateFormat.getDateFormat(requireContext()).format(time);
        String clock = android.text.format.DateFormat.getTimeFormat(requireContext()).format(time);
        status.setText(getString(online ? R.string.sync_last_at : R.string.sync_offline_last_at, date, clock));
    }

    private void loadUserInfo() {
        SessionManager session = SessionManager.getInstance(requireContext());
        long generation = session.getSessionGeneration();
        APIInterface api = APIClient.createApi(requireContext());

        api.getMe().enqueue(new Callback<User>() {
            @Override
            public void onResponse(Call<User> call, Response<User> response) {
                if (!isAdded() || getView() == null
                        || !response.isSuccessful() || response.body() == null) return;
                User user = response.body();
                if (!session.setCurrentUser(generation, user)) return;
                RentalReminders.ensureScheduled(requireContext());
                if (user.getConciergerie() != null && user.getType() != null) {
                    toolbar.setTitle(user.getConciergerie().getNom()
                            + " | " + user.getType().toLowerCase(java.util.Locale.ROOT));
                }
            }

            @Override
            public void onFailure(Call<User> call, Throwable t) {
                if (!isAdded() || getView() == null
                        || !session.isGenerationCurrent(generation)) return;
                if (!session.hasLocalSession()) {
                    Toast.makeText(requireContext(), R.string.error_api_access, Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void setupHomeActions(View root) {
        View page = root.findViewById(R.id.homeViewPager);
        View appBar = root.findViewById(R.id.appBarLayout);
        View scrim = root.findViewById(R.id.homeActionsScrim);
        View actions = root.findViewById(R.id.homeActions);
        View firstAction = root.findViewById(R.id.homeActionAddApartment);
        FloatingActionButton toggle = root.findViewById(R.id.homeActionsToggle);
        OnBackPressedCallback back = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                toggle.performClick();
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), back);

        toggle.setOnClickListener(v -> {
            boolean open = actions.getVisibility() != View.VISIBLE;
            actions.setVisibility(open ? View.VISIBLE : View.GONE);
            scrim.setVisibility(open ? View.VISIBLE : View.GONE);
            toggle.setImageResource(open ? R.drawable.ic_home_actions_close : R.drawable.ic_home_actions_open);
            toggle.setContentDescription(getString(open ? R.string.home_actions_close : R.string.home_actions_open));
            back.setEnabled(open);
            int access = open ? ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    : ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_AUTO;
            ViewCompat.setImportantForAccessibility(page, access);
            ViewCompat.setImportantForAccessibility(appBar, access);
            if (open) {
                firstAction.requestFocus();
            } else {
                toggle.requestFocus();
            }
        });
        scrim.setOnClickListener(v -> toggle.performClick());
        bindHomeAction(firstAction, toggle, this::openAddAppartement);
        bindHomeAction(root.findViewById(R.id.homeActionAddRental), toggle, this::openAddRental);
        bindHomeAction(root.findViewById(R.id.homeActionManageServices), toggle,
                () -> ServiceCatalogFragment.open(this));
    }

    private void bindHomeAction(View button, FloatingActionButton toggle, Runnable open) {
        button.setOnClickListener(v -> {
            toggle.performClick();
            open.run();
        });
    }

    private void openAddAppartement() {
        Intent intent = new Intent(requireContext(), AddAppartmentActivity.class);
        startActivity(intent);
    }

    private void openAddRental() {
        Toast.makeText(requireContext(),
                "Ajouter une location",
                Toast.LENGTH_SHORT).show();
    }
}
package com.ShinKaruma.conciergerie.services;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.CatalogService;
import com.ShinKaruma.conciergerie.repository.BusinessSyncRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import com.google.android.material.appbar.MaterialToolbar;

public final class ServiceCatalogFragment extends Fragment {
    private CatalogLoader catalog;
    private boolean cachedCatalog;

    public static void open(Fragment source) {
        navigate(source, new ServiceCatalogFragment());
    }

    static void navigate(Fragment source, Fragment target) {
        source.getParentFragmentManager().beginTransaction()
                .setReorderingAllowed(true)
                .setCustomAnimations(R.anim.slide_in_right, R.anim.slide_out_left,
                        R.anim.slide_in_left, R.anim.slide_out_right)
                .replace(R.id.mainContainer, target)
                .addToBackStack(null)
                .commit();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle state) {
        return inflater.inflate(R.layout.fragment_service_catalog, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle state) {
        super.onViewCreated(view, state);
        MaterialToolbar toolbar = view.findViewById(R.id.catalogToolbar);
        toolbar.setNavigationOnClickListener(v -> getParentFragmentManager().popBackStack());
        ListView list = view.findViewById(R.id.catalogList);
        TextView status = view.findViewById(R.id.catalogStatus);
        View add = view.findViewById(R.id.catalogAdd);
        SessionManager session = SessionManager.getInstance(requireContext());
        long generation = session.getSessionGeneration();
        add.setVisibility(CatalogLoader.canManage(session) ? View.VISIBLE : View.GONE);
        add.setOnClickListener(v -> {
            if (session.isGenerationCurrent(generation) && CatalogLoader.canManage(session)) {
                navigate(this, ServiceEditorFragment.newInstance(0));
            }
        });
        list.setOnItemClickListener((parent, row, position, id) -> {
            if (session.isGenerationCurrent(generation)) {
                CatalogService service = (CatalogService) parent.getItemAtPosition(position);
                navigate(this, ServiceEditorFragment.newInstance(service.getId()));
            }
        });
        cachedCatalog = false;
        if (session.isSessionActive(generation)) {
            new BusinessSyncRepository(session, generation, APIClient.createApi(requireContext()))
                    .observeCatalog().observe(getViewLifecycleOwner(), services -> {
                        if (services == null || !session.isSessionActive(generation)) return;
                        cachedCatalog = true;
                        showCatalog(list, status, services);
                    });
        }
        catalog = new CatalogLoader(APIClient.createApi(requireContext()), session);
        catalog.load(services -> {
            if (getView() != view || (services == null && cachedCatalog)) return;
            showCatalog(list, status, services);
        });
    }

    private void showCatalog(ListView list, TextView status, List<CatalogService> services) {
        List<CatalogService> active = new ArrayList<>();
        if (services != null) {
            for (CatalogService service : services) {
                if (service.isActif() && !service.toString().trim().isEmpty()) active.add(service);
            }
            active.sort(Comparator.comparing(CatalogService::toString, String.CASE_INSENSITIVE_ORDER));
        }
        status.setVisibility(active.isEmpty() ? View.VISIBLE : View.GONE);
        if (active.isEmpty()) {
            status.setText(services == null ? R.string.location_catalog_error : R.string.location_catalog_empty);
        }
        list.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_list_item_1, active));
    }

    @Override
    public void onDestroyView() {
        if (catalog != null) {
            catalog.cancel();
            catalog = null;
        }
        super.onDestroyView();
    }
}

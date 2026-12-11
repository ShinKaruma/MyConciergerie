package com.ShinKaruma.conciergerie.cardAdapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.database.LocationEntity;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

public class LocationAdapter extends RecyclerView.Adapter<LocationAdapter.LocationViewHolder> {
    private List<LocationEntity> locations = Collections.emptyList();
    private final IntConsumer openLocation;

    public LocationAdapter(IntConsumer openLocation) {
        this.openLocation = openLocation;
    }

    public void setLocations(List<LocationEntity> locations) {
        this.locations = locations;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public LocationViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_location, parent, false);
        return new LocationViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull LocationViewHolder holder, int position) {
        LocationEntity location = locations.get(position);
        showTenant(holder.tvLocataire, location);
        holder.tvDates.setText(formatDates(location));
        holder.itemView.setOnClickListener(location.serverId != 0 ? v -> openLocation.accept(location.serverId) : null);
        holder.itemView.setClickable(location.serverId != 0);

        Date now = new Date();
        if (location.isActiveAt(now)) {
            holder.tvStatut.setText(R.string.location_status_active);
        } else if (location.startDate != null && location.startDate.after(now)) {
            holder.tvStatut.setText(R.string.location_status_future);
        } else {
            holder.tvStatut.setText(R.string.location_status_past);
        }
    }

    public static void showTenant(TextView view, LocationEntity location) {
        if (location.tenantName == null) {
            view.setText(R.string.no_locataire_name);
        } else {
            view.setText(location.tenantName);
        }
    }

    public static String formatDates(LocationEntity location) {
        if (location.startDate == null || location.endDate == null) {
            return "";
        }
        SimpleDateFormat formatter = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault());
        return formatter.format(location.startDate) + " - " + formatter.format(location.endDate);
    }

    @Override
    public int getItemCount() {
        return locations.size();
    }

    static class LocationViewHolder extends RecyclerView.ViewHolder {
        final TextView tvLocataire;
        final TextView tvDates;
        final TextView tvStatut;

        LocationViewHolder(@NonNull View itemView) {
            super(itemView);
            tvLocataire = itemView.findViewById(R.id.tvLocataire);
            tvDates = itemView.findViewById(R.id.tvDates);
            tvStatut = itemView.findViewById(R.id.tvStatut);
        }
    }
}

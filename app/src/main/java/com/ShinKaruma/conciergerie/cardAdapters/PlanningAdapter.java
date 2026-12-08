package com.ShinKaruma.conciergerie.cardAdapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.pojo.PlanningDaySummary;

import java.util.Collections;

import java.util.List;
import java.util.function.IntConsumer;

public class PlanningAdapter extends RecyclerView.Adapter<PlanningAdapter.DayViewHolder> {

    private List<PlanningDaySummary> days = Collections.emptyList();
    private final IntConsumer openLocation;

    public PlanningAdapter(IntConsumer openLocation) {
        this.openLocation = openLocation;
    }

    public void setDays(List<PlanningDaySummary> days) {
        this.days = days;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public DayViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_planning_day, parent, false);
        return new DayViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull DayViewHolder holder, int position) {

        PlanningDaySummary day = days.get(position);
        holder.tvDayTitle.setText(day.date);

        holder.containerEvents.removeAllViews();

        for (PlanningDaySummary.Event event : day.events) {

            View eventView = LayoutInflater.from(holder.itemView.getContext())
                    .inflate(R.layout.item_planning_event, holder.containerEvents, false);

            TextView tvType = eventView.findViewById(R.id.tvType);
            TextView tvAppartement = eventView.findViewById(R.id.tvAppartement);
            TextView tvLocataire = eventView.findViewById(R.id.tvLocataire);

            tvType.setText(
                    "ARRIVEE".equals(event.type)
                            ? "Arrivée"
                            : "Départ"
            );

            tvAppartement.setText(event.appartementName);
            if (event.tenantName == null) {
                tvLocataire.setText(R.string.no_locataire_name);
            } else {
                tvLocataire.setText(event.tenantName);
            }

            if (event.locationId > 0) {
                eventView.setOnClickListener(v -> openLocation.accept(event.locationId));
            }
            holder.containerEvents.addView(eventView);
        }
    }

    @Override
    public int getItemCount() {
        return days.size();
    }

    static class DayViewHolder extends RecyclerView.ViewHolder {

        TextView tvDayTitle;
        LinearLayout containerEvents;

        public DayViewHolder(@NonNull View itemView) {
            super(itemView);
            tvDayTitle = itemView.findViewById(R.id.tvDayTitle);
            containerEvents = itemView.findViewById(R.id.containerEvents);
        }
    }
}

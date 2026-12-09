package com.ShinKaruma.conciergerie.cardAdapters;

import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.pojo.PlanningDaySummary;
import com.google.android.material.color.MaterialColors;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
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
        DateTimeFormatter dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
                .withLocale(holder.itemView.getResources().getConfiguration().getLocales().get(0));
        holder.tvDayTitle.setText(LocalDate.parse(day.date).format(dateFormat));

        holder.containerEvents.removeAllViews();

        for (PlanningDaySummary.Event event : day.events) {

            View eventView = LayoutInflater.from(holder.itemView.getContext())
                    .inflate(R.layout.item_planning_event, holder.containerEvents, false);

            TextView tvType = eventView.findViewById(R.id.tvType);
            TextView tvAppartement = eventView.findViewById(R.id.tvAppartement);
            TextView tvLocataire = eventView.findViewById(R.id.tvLocataire);

            boolean arrival = "ARRIVEE".equals(event.type);
            int badgeColor = MaterialColors.getColor(tvType,
                    arrival ? com.google.android.material.R.attr.colorSecondary
                            : androidx.appcompat.R.attr.colorPrimary);
            int badgeText = MaterialColors.getColor(tvType,
                    arrival ? com.google.android.material.R.attr.colorOnSecondary
                            : com.google.android.material.R.attr.colorOnPrimary);
            GradientDrawable badge = new GradientDrawable();
            badge.setColor(badgeColor);
            badge.setCornerRadius(tvType.getResources().getDisplayMetrics().density * 12);
            tvType.setBackground(badge);
            tvType.setTextColor(badgeText);
            tvType.setText(arrival ? R.string.planning_arrival : R.string.planning_departure);

            tvAppartement.setText(event.appartementName);
            tvLocataire.setText(event.tenantName == null || event.tenantName.trim().isEmpty()
                    ? eventView.getContext().getString(R.string.no_locataire_name)
                    : event.tenantName);

            boolean canOpen = event.locationId != 0;
            eventView.setOnClickListener(canOpen ? v -> openLocation.accept(event.locationId) : null);
            eventView.setClickable(canOpen);
            eventView.setFocusable(canOpen);
            eventView.findViewById(R.id.scheduleChevron).setVisibility(canOpen ? View.VISIBLE : View.GONE);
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

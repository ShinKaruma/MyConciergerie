package com.ShinKaruma.conciergerie.cardAdapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.pojo.CalendarEvent;
import com.google.android.material.card.MaterialCardView;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.function.IntConsumer;

public class DayEventAdapter
        extends RecyclerView.Adapter<DayEventAdapter.ViewHolder> {

    private final List<CalendarEvent> events;
    private final IntConsumer openLocation;

    public DayEventAdapter(List<CalendarEvent> events, IntConsumer openLocation) {
        this.events = events;
        this.openLocation = openLocation;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(
            @NonNull ViewGroup parent,
            int viewType
    ) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_day_event, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(
            @NonNull ViewHolder holder,
            int position
    ) {
        CalendarEvent event = events.get(position);

        DateTimeFormatter dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                .withLocale(holder.itemView.getResources().getConfiguration().getLocales().get(0));
        LocalDate start = LocalDate.parse(event.start);
        LocalDate end = LocalDate.parse(event.end);
        String startLabel = start.format(dateFormat);

        holder.tvAppartement.setText(event.appartementNom);
        holder.tvProprietaire.setText(event.proprietaireString);
        holder.tvProprietaire.setVisibility(event.proprietaireString == null
                || event.proprietaireString.trim().isEmpty() ? View.GONE : View.VISIBLE);
        holder.tvDates.setText(start.equals(end) ? startLabel : holder.itemView.getContext()
                .getString(R.string.calendar_stay_dates, startLabel, end.format(dateFormat)));
        holder.ownerAccent.setBackgroundColor(event.getDisplayColor());

        boolean canOpen = event.id != 0;
        holder.card.setOnClickListener(canOpen ? v -> openLocation.accept(event.id) : null);
        holder.card.setClickable(canOpen);
        holder.card.setFocusable(canOpen);
        holder.chevron.setVisibility(canOpen ? View.VISIBLE : View.GONE);
    }

    @Override
    public int getItemCount() {
        return events.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {

        TextView tvAppartement;
        TextView tvProprietaire;
        TextView tvDates;
        MaterialCardView card;
        View ownerAccent;
        View chevron;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);

            card = (MaterialCardView) itemView;
            ownerAccent = itemView.findViewById(R.id.ownerAccent);
            chevron = itemView.findViewById(R.id.scheduleChevron);
            tvAppartement =
                    itemView.findViewById(R.id.tvAppartement);
            tvProprietaire =
                    itemView.findViewById(R.id.tvProprietaire);
            tvDates =
                    itemView.findViewById(R.id.tvDates);
        }
    }
}
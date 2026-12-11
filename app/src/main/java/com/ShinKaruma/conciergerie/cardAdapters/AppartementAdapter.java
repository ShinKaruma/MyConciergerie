package com.ShinKaruma.conciergerie.cardAdapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.database.AppartementEntity;
import com.google.android.material.card.MaterialCardView;

import java.util.List;

public class AppartementAdapter extends RecyclerView.Adapter<AppartementAdapter.ViewHolder> {
    private List<AppartementEntity> appartements;
    private final OnItemClickListener listener;

    public interface OnItemClickListener {
        void onItemClick(AppartementEntity appartement, View sharedView);
    }

    public AppartementAdapter(List<AppartementEntity> appartements, OnItemClickListener listener) {
        this.appartements = appartements;
        this.listener = listener;
    }

    public void setAppartements(List<AppartementEntity> appartements) {
        this.appartements = appartements;
        notifyDataSetChanged();
    }

    @Override
    public ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_appartement, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, int position) {
        AppartementEntity appart = appartements.get(position);


        holder.nom.setText(appart.name);
        holder.lieu.setText(appart.address);
        holder.nomProprio.setText(appart.ownerName);
        String kits = holder.itemView.getContext().getString(R.string.kit_count) + appart.kitsAvailable ;

        holder.kits.setText(kits);




        if (appart.occupied) {
            holder.status.setText(R.string.appartement_status_rented);
            holder.status.setTextColor(holder.itemView.getContext().getColor(R.color.appartBusy));
        } else {
            holder.status.setText(R.string.appartement_status_free);
            holder.status.setTextColor(holder.itemView.getContext().getColor(R.color.appartFree));
        }

        holder.itemView.setOnClickListener(v -> listener.onItemClick(appart, holder.card));
    }

    @Override
    public int getItemCount() {
        return appartements.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        TextView nom, lieu, status, nomProprio, kits;
        MaterialCardView card;


        ViewHolder(View itemView) {
            super(itemView);
            card = itemView.findViewById(R.id.cardAppartement);
            nom = itemView.findViewById(R.id.tvNom);
            nomProprio = itemView.findViewById(R.id.tvNomProprio);
            lieu = itemView.findViewById(R.id.tvAdresse);
            kits = itemView.findViewById(R.id.tvKits);
            status = itemView.findViewById(R.id.tvStatut);
        }
    }
}

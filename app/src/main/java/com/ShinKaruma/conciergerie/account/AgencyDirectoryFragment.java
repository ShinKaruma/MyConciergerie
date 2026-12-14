package com.ShinKaruma.conciergerie.account;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.database.OfflineOperation;
import com.ShinKaruma.conciergerie.databinding.FragmentAgencyDirectoryBinding;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Contact;
import com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Snapshot;
import com.ShinKaruma.conciergerie.pojo.OwnerDraft;
import com.ShinKaruma.conciergerie.repository.BusinessSyncRepository;
import com.ShinKaruma.conciergerie.repository.DirectoryRepository;
import com.ShinKaruma.conciergerie.repository.OfflineWrites;
import com.ShinKaruma.conciergerie.sync.BusinessSync;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.Gson;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class AgencyDirectoryFragment extends Fragment {
    private FragmentAgencyDirectoryBinding binding;
    private Snapshot directory;
    private Snapshot displayedDirectory;
    private boolean displayedOwnerControls;
    private AlertDialog contactDialog;
    private List<OfflineOperation> operations = List.of();
    private APIInterface api;
    private OfflineWrites writes;
    private SessionManager session;
    private long generation;
    private boolean cachedConcierge;
    private int cachedAgency;
    private boolean sendingInvitation;
    private String query = "";

    public static void open(Fragment source) {
        var manager = source.getParentFragmentManager();
        if (manager.isStateSaved() || manager.findFragmentByTag("my-agency") != null) return;
        manager.beginTransaction().setReorderingAllowed(true)
                .replace(R.id.mainContainer, new AgencyDirectoryFragment(), "my-agency")
                .addToBackStack(null).commit();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle state) {
        binding = FragmentAgencyDirectoryBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        session = SessionManager.getInstance(requireContext());
        generation = session.getSessionGeneration();
        directory = null;
        displayedDirectory = null;
        displayedOwnerControls = false;
        operations = List.of();
        cachedConcierge = false;
        cachedAgency = 0;
        query = "";
        sendingInvitation = false;
        binding.directoryToolbar.setNavigationOnClickListener(v -> getParentFragmentManager().popBackStack());
        binding.directoryList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.directoryList.setAdapter(new ContactAdapter());
        // Removed rows can contain contact details and must not fade out as disappearing items.
        binding.directoryList.setItemAnimator(null);
        binding.directorySearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                query = normalize(value.toString().trim());
                render();
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        binding.directoryAddOwner.setOnClickListener(v -> {
            if (canManageOwners()) OwnerForm.show(requireContext(), null, draft -> writes.saveOwner(draft, id -> saved(id != null)));
        });
        binding.directoryAgency.setOnClickListener(v -> {
            if (active() && directory != null) {
                var agency = directory.agency();
                contactActions(agency.nom(), agency.telephone(), agency.email(), 0, directory);
            }
        });

        if (!active()) {
            render();
            return;
        }
        api = APIClient.createApi(requireContext());
        writes = new OfflineWrites(requireContext(), session, generation);
        var business = new BusinessSyncRepository(session, generation, api);
        business.observeAgencyScope().observe(getViewLifecycleOwner(), agency -> {
            cachedAgency = agency == null ? 0 : agency;
            render();
        });
        business.observeConcierge().observe(getViewLifecycleOwner(), role -> {
            cachedConcierge = Boolean.TRUE.equals(role);
            render();
        });
        new DirectoryRepository(session, generation, api).observe().observe(getViewLifecycleOwner(), snapshot -> {
            directory = snapshot;
            render();
        });
        writes.observeUnfinished().observe(getViewLifecycleOwner(), pending -> {
            operations = pending == null ? List.of() : pending;
            render();
        });
        BusinessSync.connectivity().observe(getViewLifecycleOwner(), ignored -> render());
        session.observeActiveSession().observe(getViewLifecycleOwner(), ignored -> render());
        session.observeOnlineVerification().observe(getViewLifecycleOwner(), ignored -> render());
        BusinessSync.request(requireContext());
    }

    private boolean active() {
        return binding != null && session != null && session.getDirectoryScope(generation) != null;
    }

    private boolean canDisplayDirectory() {
        if (!active() || directory == null || !directory.scope().equals(session.getDirectoryScope(generation))) return false;
        var user = session.getCurrentUser();
        return user == null || (user.getConciergerie() != null
                && user.getConciergerie().getId() == directory.agency().id()
                && directory.agency().compte().type().equals(user.getType()));
    }

    private boolean canManageOwners() {
        if (!active()) return false;
        var current = session.getCurrentUser();
        if (current != null) return "CONCIERGE".equals(current.getType());
        return directory == null ? cachedConcierge : directory.agency().compte().isConcierge();
    }

    private void render() {
        if (binding == null) return;
        boolean staff = canManageOwners();
        var rows = new ArrayList<Row>();
        boolean hasDirectory = canDisplayDirectory();
        binding.directoryAddOwner.setVisibility(staff ? View.VISIBLE : View.GONE);
        binding.directoryAgency.setVisibility(hasDirectory ? View.VISIBLE : View.GONE);
        binding.directoryAccount.setVisibility(hasDirectory ? View.VISIBLE : View.GONE);
        if (hasDirectory) {
            var agency = directory.agency();
            var account = agency.compte();
            boolean hasContact = available(agency.telephone()) || available(agency.email());
            binding.directoryAgency.setText(withContacts(agency.nom(), agency.telephone(), agency.email()));
            binding.directoryAgency.setEnabled(hasContact);
            binding.directoryAccount.setText(getString(R.string.directory_account,
                    name(account.nom(), account.prenom()), getString(staff ? R.string.directory_concierge_role : R.string.lbl_owner)));
            Date fetched = new Date(directory.fetchedAt());
            binding.directoryStatus.setText(getString(BusinessSync.isOnline(requireContext())
                            ? R.string.sync_last_at : R.string.sync_offline_last_at,
                    android.text.format.DateFormat.getDateFormat(requireContext()).format(fetched),
                    android.text.format.DateFormat.getTimeFormat(requireContext()).format(fetched)));

            addSection(rows, R.string.directory_staff, directory.concierges(), null, false);
        } else {
            binding.directoryAgency.setText(null);
            binding.directoryAccount.setText(null);
            binding.directoryStatus.setText(R.string.directory_unavailable);
        }
        if (staff) {
            var pending = new ArrayList<Row>();
            for (OfflineOperation op : operations) {
                var current = session.getCurrentUser();
                int agency = current == null ? cachedAgency
                        : current.getConciergerie() == null ? 0 : current.getConciergerie().getId();
                if (op.agencyId != agency || !OfflineWrites.OWNER.equals(op.entity)) continue;
                try {
                    OwnerDraft draft = new Gson().fromJson(op.payload, OwnerDraft.class);
                    String label = name(draft.nom(), draft.prenom());
                    if (matches(label, draft.nom(), draft.prenom())) {
                        int status = "owner_email_unavailable".equals(op.failure) ? R.string.owner_email_conflict
                                : OfflineOperation.REJECTED.equals(op.state) ? R.string.sync_state_rejected
                                : R.string.sync_state_waiting;
                        pending.add(new Row(R.string.directory_owners, op.localId, label, getString(status),
                                () -> viewPending(op, draft)));
                    }
                } catch (RuntimeException ignored) {
                    // A malformed local draft is still retained in the existing synchronization journal.
                }
            }
            addSection(rows, R.string.directory_owners, hasDirectory ? directory.proprietaires() : List.of(), pending, true);
        }
        binding.directoryEmpty.setVisibility(rows.isEmpty() && hasDirectory ? View.VISIBLE : View.GONE);
        ContactAdapter adapter = (ContactAdapter) binding.directoryList.getAdapter();
        Snapshot nextDirectory = hasDirectory ? directory : null;
        if (!sameContacts(displayedDirectory, nextDirectory) || displayedOwnerControls != staff || !active()) {
            closeContactDialog();
            // Passing null clears the old list immediately, without waiting for a background diff.
            adapter.submitList(null);
        }
        displayedDirectory = nextDirectory;
        displayedOwnerControls = staff;
        adapter.submitList(rows);
    }

    private static boolean sameContacts(Snapshot previous, Snapshot next) {
        if (previous == next) return true;
        return previous != null && next != null
                && previous.scope().equals(next.scope())
                && previous.agency().equals(next.agency())
                && previous.concierges().equals(next.concierges())
                && previous.proprietaires().equals(next.proprietaires());
    }

    private void addSection(ArrayList<Row> rows, int section, List<Contact> contacts, List<Row> local, boolean owners) {
        List<Row> group = new ArrayList<>();
        if (local != null) group.addAll(local);
        Snapshot source = directory;
        for (Contact contact : contacts) {
            String label = name(contact.nom(), contact.prenom());
            if (!matches(label, contact.nom(), contact.prenom())) continue;
            String detail = "";
            if (owners) {
                detail = getString("ACTIVE".equals(contact.statut()) ? R.string.owner_active : R.string.owner_pending);
                if (contact.nombreAppartements() != null) {
                    int count = contact.nombreAppartements();
                    detail += " · " + getResources().getQuantityString(R.plurals.directory_apartments, count, count);
                }
            } else if (!"ACTIVE".equals(contact.statut())) {
                detail = getString(R.string.owner_pending);
            }
            detail = withContacts(detail, contact.telephone(), contact.email());
            int invitation = owners && contact.activable() && directory.agency().compte().peutInviter() ? contact.id() : 0;
            Runnable action = invitation != 0 || available(contact.telephone()) || available(contact.email())
                    ? () -> contactActions(label, contact.telephone(), contact.email(), invitation, source) : null;
            group.add(new Row(section, contact.id(), label, detail, action));
        }
        if (!group.isEmpty() || query.isEmpty()) {
            rows.add(new Row(section, 0, getString(section), "", null));
            if (group.isEmpty()) rows.add(new Row(section, Integer.MIN_VALUE, getString(R.string.directory_empty), "", null));
            rows.addAll(group);
        }
    }

    private void viewPending(OfflineOperation op, OwnerDraft draft) {
        if (!canManageOwners()) return;
        boolean correctable = OfflineOperation.CONFLICT.equals(op.state) || OfflineOperation.REJECTED.equals(op.state);
        if (correctable) {
            OwnerForm.show(requireContext(), draft, updated -> {
                if (canManageOwners()) writes.correctOwnerCreation(op.sequence, updated, this::saved);
            });
        } else {
            contactActions(name(draft.nom(), draft.prenom()), draft.telephone(), draft.email(), 0, null);
        }
    }

    private void contactActions(String title, String phone, String email, int invitation, Snapshot source) {
        if (!active() || (source != null && (!sameContacts(source, directory) || !canDisplayDirectory()))) return;
        var labels = new ArrayList<CharSequence>();
        var actions = new ArrayList<Runnable>();
        if (available(phone)) {
            labels.add(getString(R.string.directory_dial));
            actions.add(() -> openContact(Intent.ACTION_DIAL, "tel", phone));
            labels.add(getString(R.string.directory_copy_phone));
            actions.add(() -> copy(phone));
        }
        if (available(email)) {
            labels.add(getString(R.string.directory_email));
            actions.add(() -> openContact(Intent.ACTION_SENDTO, "mailto", email));
            labels.add(getString(R.string.directory_copy_email));
            actions.add(() -> copy(email));
        }
        if (invitation > 0 && BusinessSync.isOnline(requireContext())) {
            labels.add(getString(R.string.owner_invite));
            actions.add(() -> invite(invitation));
        }
        if (actions.isEmpty()) return;
        closeContactDialog();
        contactDialog = new MaterialAlertDialogBuilder(requireContext()).setTitle(title)
                .setItems(labels.toArray(new CharSequence[0]), (dialog, index) -> {
                    if (active() && (source == null ? canManageOwners() : sameContacts(source, directory) && canDisplayDirectory())) {
                        actions.get(index).run();
                    }
                }).show();
    }

    private void closeContactDialog() {
        if (contactDialog != null) {
            contactDialog.dismiss();
            contactDialog = null;
        }
    }

    private void invite(int id) {
        if (sendingInvitation || !canManageOwners() || directory == null || !directory.agency().compte().peutInviter()) return;
        sendingInvitation = true;
        var app = requireContext().getApplicationContext();
        long requestGeneration = generation;
        api.inviteOwner(id).enqueue(new Callback<>() {
            @Override public void onResponse(@NonNull Call<Void> call, @NonNull Response<Void> response) {
                if (response.errorBody() != null) response.errorBody().close();
                if (response.code() == 403 && session.isSessionActive(requestGeneration)) {
                    BusinessSync.requestAfterWrite(app);
                }
                finishInvitation(response.isSuccessful());
            }

            @Override public void onFailure(@NonNull Call<Void> call, @NonNull Throwable error) {
                finishInvitation(false);
            }
        });
    }

    private void finishInvitation(boolean success) {
        sendingInvitation = false;
        if (active()) Toast.makeText(requireContext(), success ? R.string.owner_invite_sent : R.string.error_api_access,
                Toast.LENGTH_SHORT).show();
    }

    private void saved(boolean success) {
        if (active()) Toast.makeText(requireContext(), success ? R.string.sync_saved_locally : R.string.sync_could_not_save,
                Toast.LENGTH_SHORT).show();
    }

    private void openContact(String action, String scheme, String value) {
        try {
            startActivity(new Intent(action, Uri.fromParts(scheme, value, null)));
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(requireContext(), R.string.directory_no_app, Toast.LENGTH_SHORT).show();
        }
    }

    private void copy(String value) {
        ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
        ClipData clip = ClipData.newPlainText(getString(R.string.directory_contact), value);
        var extras = new android.os.PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(extras);
        clipboard.setPrimaryClip(clip);
    }

    private boolean matches(String label, String last, String first) {
        return normalize(label).contains(query) || normalize(name(first, last)).contains(query);
    }

    static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    private static String name(String last, String first) {
        return ((first == null ? "" : first) + " " + (last == null ? "" : last)).trim();
    }

    private static boolean available(String text) {
        return text != null && !text.trim().isEmpty();
    }

    private static String withContacts(String text, String phone, String email) {
        if (available(phone)) text += (text.isEmpty() ? "" : "\n") + phone;
        if (available(email)) text += (text.isEmpty() ? "" : "\n") + email;
        return text;
    }

    @Override public void onDestroyView() {
        closeContactDialog();
        binding = null;
        super.onDestroyView();
    }

    private record Row(int section, int id, String primary, String secondary, Runnable action) {}

    private static final class ContactAdapter extends ListAdapter<Row, ContactHolder> {
        ContactAdapter() {
            super(new DiffUtil.ItemCallback<>() {
                @Override public boolean areItemsTheSame(@NonNull Row old, @NonNull Row row) {
                    return old.section() == row.section() && old.id() == row.id();
                }
                @Override public boolean areContentsTheSame(@NonNull Row old, @NonNull Row row) {
                    return old.equals(row);
                }
            });
        }

        @NonNull @Override public ContactHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            int layout = type == 1 ? R.layout.item_directory_section : android.R.layout.simple_list_item_2;
            View row = LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
            if (type == 1) androidx.core.view.ViewCompat.setAccessibilityHeading(row, true);
            return new ContactHolder(row);
        }

        @Override public int getItemViewType(int position) {
            return getItem(position).id() == 0 ? 1 : 0;
        }

        @Override public void onBindViewHolder(@NonNull ContactHolder holder, int position) {
            Row row = getItem(position);
            holder.primary.setText(row.primary());
            if (holder.secondary != null) {
                holder.secondary.setText(row.secondary());
                holder.secondary.setVisibility(row.secondary().isEmpty() ? View.GONE : View.VISIBLE);
            }
            holder.itemView.setOnClickListener(row.action() == null ? null : ignored -> row.action().run());
            holder.itemView.setClickable(row.action() != null);
            holder.itemView.setFocusable(row.action() != null);
        }
    }

    private static final class ContactHolder extends RecyclerView.ViewHolder {
        final TextView primary;
        final TextView secondary;

        ContactHolder(View view) {
            super(view);
            primary = view.findViewById(android.R.id.text1);
            secondary = view.findViewById(android.R.id.text2);
        }
    }
}

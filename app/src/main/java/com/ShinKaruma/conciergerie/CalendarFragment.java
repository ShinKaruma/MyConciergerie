package com.ShinKaruma.conciergerie;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.ShinKaruma.conciergerie.cardAdapters.DayEventAdapter;
import com.ShinKaruma.conciergerie.details.LocationDetailFragment;
import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.CalendarEvent;
import com.ShinKaruma.conciergerie.repository.ScheduleRepository;
import com.kizitonwose.calendar.core.CalendarDay;
import com.kizitonwose.calendar.view.CalendarView;
import com.kizitonwose.calendar.view.MonthDayBinder;
import com.kizitonwose.calendar.view.ViewContainer;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import retrofit2.Call;

public class CalendarFragment extends Fragment {
    private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private CalendarView calendarView;
    private TextView tvDayEventsTitle;
    private DayEventAdapter dayEventAdapter;
    private LocalDate selectedDate;
    private LocalDate firstVisibleDate;
    private LocalDate lastVisibleDate;

    private final Map<LocalDate, List<CalendarEvent>> eventsByDate = new HashMap<>();
    private final List<CalendarEvent> selectedDayEvents = new ArrayList<>();
    private LiveData<List<CalendarEvent>> cachedCalendar;
    private Call<?> refresh;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_calendar, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        calendarView = view.findViewById(R.id.calendarView);
        tvDayEventsTitle = view.findViewById(R.id.tvDayEventsTitle);
        TextView status = view.findViewById(R.id.calendarStatus);
        RecyclerView recycler = view.findViewById(R.id.recyclerDayEvents);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        dayEventAdapter = new DayEventAdapter(selectedDayEvents, id -> LocationDetailFragment.open(this, id));
        recycler.setAdapter(dayEventAdapter);

        view.setOnTouchListener((v, event) -> {
            v.getParent().requestDisallowInterceptTouchEvent(true);
            return false;
        });
        LocalDate today = LocalDate.now();
        setupCalendar(today);

        SessionManager session = SessionManager.getInstance(requireContext());
        session.observeActiveSession().observe(getViewLifecycleOwner(), generation -> {
            stopObserving();
            renderEvents(Collections.emptyList());
            status.setVisibility(View.GONE);
            if (generation == null || !session.isSessionActive(generation)) {
                return;
            }

            ScheduleRepository repository = new ScheduleRepository(
                    session, generation, APIClient.createApi(requireContext()));
            cachedCalendar = repository.observeCalendar();
            cachedCalendar.observe(getViewLifecycleOwner(), events -> {
                if (session.isSessionActive(generation)) {
                    status.setVisibility(events == null ? View.VISIBLE : View.GONE);
                    renderEvents(events == null ? Collections.emptyList() : events);
                }
            });
            refresh = repository.refreshCalendar(today);
        });
    }

    private void setupCalendar(LocalDate today) {
        YearMonth currentMonth = YearMonth.from(today);
        YearMonth firstMonth = currentMonth.minusMonths(3);
        YearMonth lastMonth = currentMonth.plusMonths(3);
        firstVisibleDate = firstMonth.atDay(1).minusDays(6);
        lastVisibleDate = lastMonth.atEndOfMonth().plusDays(6);
        eventsByDate.clear();
        calendarView.setup(firstMonth, lastMonth, DayOfWeek.MONDAY);
        calendarView.setDayBinder(new MonthDayBinder<DayViewContainer>() {
            @Override
            public void bind(@NonNull DayViewContainer container, CalendarDay day) {
                container.bind(day);
            }

            @NonNull
            @Override
            public DayViewContainer create(@NonNull View view) {
                return new DayViewContainer(view);
            }
        });
        calendarView.scrollToMonth(currentMonth);
        selectDate(today);
    }

    private void renderEvents(List<CalendarEvent> events) {
        eventsByDate.clear();
        for (CalendarEvent event : events) {
            LocalDate start = LocalDate.parse(event.start);
            LocalDate end = LocalDate.parse(event.end);
            LocalDate date = start.isBefore(firstVisibleDate) ? firstVisibleDate : start;
            LocalDate lastDate = end.isAfter(lastVisibleDate) ? lastVisibleDate : end;
            while (!date.isAfter(lastDate)) {
                eventsByDate.computeIfAbsent(date, ignored -> new ArrayList<>()).add(event);
                date = date.plusDays(1);
            }
        }
        calendarView.notifyCalendarChanged();
        selectDate(selectedDate);
    }

    private void selectDate(LocalDate date) {
        selectedDate = date;
        selectedDayEvents.clear();
        List<CalendarEvent> events = eventsByDate.get(date);
        if (events != null) {
            selectedDayEvents.addAll(events);
        }
        dayEventAdapter.notifyDataSetChanged();
        tvDayEventsTitle.setText("Événements du " + date.format(DISPLAY_DATE));
    }

    private void stopObserving() {
        if (cachedCalendar != null) {
            cachedCalendar.removeObservers(getViewLifecycleOwner());
            cachedCalendar = null;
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

    class DayViewContainer extends ViewContainer {
        final TextView textView;
        final LinearLayout layoutEvents;
        CalendarDay day;

        DayViewContainer(View view) {
            super(view);
            textView = view.findViewById(R.id.tvDay);
            layoutEvents = view.findViewById(R.id.layoutEvents);
            view.setOnClickListener(v -> {
                if (day != null) {
                    selectDate(day.getDate());
                }
            });
        }

        void bind(CalendarDay day) {
            this.day = day;
            textView.setText(String.valueOf(day.getDate().getDayOfMonth()));
            layoutEvents.removeAllViews();
            List<CalendarEvent> events = eventsByDate.get(day.getDate());
            if (events == null) {
                return;
            }
            for (CalendarEvent event : events) {
                View bar = new View(layoutEvents.getContext());
                LinearLayout.LayoutParams params =
                        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 6);
                params.setMargins(0, 2, 0, 0);
                bar.setLayoutParams(params);
                bar.setBackgroundColor(event.getDisplayColor());
                layoutEvents.addView(bar);
            }
        }
    }
}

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
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import kotlin.Unit;
import retrofit2.Call;

public class CalendarFragment extends Fragment {
    private CalendarView calendarView;
    private TextView tvDayEventsTitle;
    private TextView status;
    private boolean calendarSynced;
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
        status = view.findViewById(R.id.calendarStatus);
        TextView monthTitle = view.findViewById(R.id.tvCalendarMonth);
        RecyclerView recycler = view.findViewById(R.id.recyclerDayEvents);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        dayEventAdapter = new DayEventAdapter(selectedDayEvents, id -> LocationDetailFragment.open(this, id));
        recycler.setAdapter(dayEventAdapter);

        view.setOnTouchListener((v, event) -> {
            v.getParent().requestDisallowInterceptTouchEvent(true);
            return false;
        });
        LocalDate today = LocalDate.now();
        setupCalendar(today, monthTitle);

        SessionManager session = SessionManager.getInstance(requireContext());
        session.observeActiveSession().observe(getViewLifecycleOwner(), generation -> {
            stopObserving();
            renderEvents(null);
            if (generation == null || !session.isSessionActive(generation)) {
                return;
            }

            ScheduleRepository repository = new ScheduleRepository(
                    session, generation, APIClient.createApi(requireContext()));
            cachedCalendar = repository.observeCalendar();
            cachedCalendar.observe(getViewLifecycleOwner(), events -> {
                if (session.isSessionActive(generation)) {
                    renderEvents(events);
                }
            });
            refresh = repository.refreshCalendar(today);
        });
    }

    private void setupCalendar(LocalDate today, TextView monthTitle) {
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
        DateTimeFormatter monthFormat = DateTimeFormatter.ofPattern("LLLL yyyy",
                getResources().getConfiguration().getLocales().get(0));
        monthTitle.setText(currentMonth.format(monthFormat));
        calendarView.setMonthScrollListener(month -> {
            monthTitle.setText(month.getYearMonth().format(monthFormat));
            return Unit.INSTANCE;
        });
        calendarView.scrollToMonth(currentMonth);
        selectDate(today);
    }

    private void renderEvents(@Nullable List<CalendarEvent> events) {
        calendarSynced = events != null;
        eventsByDate.clear();
        if (events != null) {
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
        }
        calendarView.notifyCalendarChanged();
        selectDate(selectedDate);
    }

    private void selectDate(LocalDate date) {
        LocalDate previousDate = selectedDate;
        selectedDate = date;
        if (!date.equals(previousDate)) {
            if (previousDate != null) {
                calendarView.notifyDateChanged(previousDate);
            }
            calendarView.notifyDateChanged(date);
        }
        selectedDayEvents.clear();
        List<CalendarEvent> events = eventsByDate.get(date);
        if (events != null) {
            selectedDayEvents.addAll(events);
        }
        dayEventAdapter.notifyDataSetChanged();
        tvDayEventsTitle.setText(formatDate(date));
        status.setText(calendarSynced ? R.string.calendar_day_empty : R.string.schedule_not_synced);
        status.setVisibility(selectedDayEvents.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private String formatDate(LocalDate date) {
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
                .withLocale(getResources().getConfiguration().getLocales().get(0))
                .format(date);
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
            boolean selected = day.getDate().equals(selectedDate);
            getView().setSelected(selected);
            getView().setContentDescription(formatDate(day.getDate()));
            textView.setSelected(selected);
            textView.setText(String.valueOf(day.getDate().getDayOfMonth()));
            layoutEvents.removeAllViews();
            List<CalendarEvent> events = eventsByDate.get(day.getDate());
            if (events == null) {
                return;
            }
            for (CalendarEvent event : events) {
                View bar = new View(layoutEvents.getContext());
                float density = layoutEvents.getResources().getDisplayMetrics().density;
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.round(2 * density));
                params.topMargin = Math.round(2 * density);
                bar.setLayoutParams(params);
                bar.setBackgroundColor(event.getDisplayColor());
                layoutEvents.addView(bar);
            }
        }
    }
}

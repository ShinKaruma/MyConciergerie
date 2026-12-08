package com.ShinKaruma.conciergerie.adders;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.text.format.DateFormat;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.function.Consumer;

public final class RentalDatePicker {
    public static final ZoneId ZONE = ZoneId.of("Europe/Paris");

    private RentalDatePicker() {}

    public static void pick(Context context, ZonedDateTime current, Consumer<ZonedDateTime> result) {
        new DatePickerDialog(context, (picker, year, month, day) -> {
            LocalDate date = LocalDate.of(year, month + 1, day);
            new TimePickerDialog(context, (time, hours, minutes) ->
                    result.accept(date.atTime(hours, minutes).atZone(current.getZone())),
                    current.getHour(), current.getMinute(), DateFormat.is24HourFormat(context)).show();
        }, current.getYear(), current.getMonthValue() - 1, current.getDayOfMonth()).show();
    }
}

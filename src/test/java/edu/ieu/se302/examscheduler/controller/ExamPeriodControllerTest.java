package edu.ieu.se302.examscheduler.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import edu.ieu.se302.examscheduler.model.ExamPeriod;
import org.junit.jupiter.api.Test;

class ExamPeriodControllerTest {

    @Test
    void timeIsReadWithOrWithoutLeadingZero() {
        assertEquals(LocalTime.of(9, 0), ExamPeriodController.parseTime("09:00"));
        assertEquals(LocalTime.of(9, 0), ExamPeriodController.parseTime("9:00"));
        assertEquals(LocalTime.of(14, 30), ExamPeriodController.parseTime(" 14:30 "));
        assertNull(ExamPeriodController.parseTime("abc"));
        assertNull(ExamPeriodController.parseTime(""));
    }

    @Test
    void validSlotsHaveNoError() {
        assertNull(ExamPeriodController.checkSlots(List.of("09:00", "11:30"), List.of("11:00", "13:30")));
    }

    @Test
    void slotsWithProblemsGiveAnError() {
        assertEquals("Add at least one time slot", ExamPeriodController.checkSlots(List.of(), List.of()));
        assertEquals("Slot 1: write the times like 09:00",
                ExamPeriodController.checkSlots(List.of("9"), List.of("11:00")));
        assertEquals("Slot 1 must end after it starts",
                ExamPeriodController.checkSlots(List.of("11:00"), List.of("09:00")));
        assertEquals("Slot 2 starts before slot 1 ends",
                ExamPeriodController.checkSlots(List.of("09:00", "10:30"), List.of("11:00", "12:30")));
    }

    @Test
    void weekendsAndHolidaysAreNotCounted() {
        LocalDate monday = LocalDate.of(2027, 1, 11);
        LocalDate sunday = LocalDate.of(2027, 1, 24);
        LocalDate holiday = LocalDate.of(2027, 1, 19);
        assertEquals(10, ExamPeriodController.countExamDays(monday, sunday, true, List.of()));
        assertEquals(9, ExamPeriodController.countExamDays(monday, sunday, true, List.of(holiday)));
        assertEquals(14, ExamPeriodController.countExamDays(monday, sunday, false, List.of()));
    }

    @Test
    void summaryShowsTheNumberOfTimeSlots() {
        assertEquals("10 exam days × 4 slots = 40 time slots", ExamPeriodController.summaryText(10, 4));
    }

    @Test
    void dailySlotsAreReadFromThePeriod() {
        ExamPeriod period = new ExamPeriod(LocalDate.of(2027, 1, 11), LocalDate.of(2027, 1, 15));
        period.addDailySlot(LocalTime.of(9, 0), LocalTime.of(11, 0));
        period.addDailySlot(LocalTime.of(14, 0), LocalTime.of(16, 0));
        List<LocalTime[]> slots = ExamPeriodController.getDailySlots(period);
        assertEquals(2, slots.size());
        assertEquals(LocalTime.of(14, 0), slots.get(1)[0]);
        assertEquals(LocalTime.of(16, 0), slots.get(1)[1]);
    }
}

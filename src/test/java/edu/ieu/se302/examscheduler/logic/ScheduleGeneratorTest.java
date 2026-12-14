package edu.ieu.se302.examscheduler.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.ieu.se302.examscheduler.model.Classroom;
import edu.ieu.se302.examscheduler.model.Course;
import edu.ieu.se302.examscheduler.model.ExamPeriod;
import edu.ieu.se302.examscheduler.model.ExamSchedule;
import edu.ieu.se302.examscheduler.model.ScheduledExam;
import edu.ieu.se302.examscheduler.model.Student;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ScheduleGeneratorTest {

    // 11.01.2027 is a Monday
    private ExamPeriod period(int days, int slotsPerDay) {
        ExamPeriod p = new ExamPeriod(LocalDate.of(2027, 1, 11), LocalDate.of(2027, 1, 10 + days));
        for (int i = 0; i < slotsPerDay; i++) {
            LocalTime start = LocalTime.of(9, 0).plusHours(3L * i);
            p.addDailySlot(start, start.plusHours(2));
        }
        return p;
    }

    private Course course(String code, int students) {
        Course c = new Course(code, 90);
        for (int i = 0; i < students; i++) {
            c.addStudent(new Student(code + "_" + i));
        }
        return c;
    }

    @Test
    void validDataHasNoErrors() {
        List<Course> courses = List.of(course("CourseCode_01", 30));
        List<Classroom> rooms = List.of(new Classroom("Classroom_01", 40));
        assertTrue(new ScheduleGenerator(courses, rooms, period(5, 3)).checkFeasibility().isEmpty());
    }

    @Test
    void onlyClassroomsWithRequiredFeaturesAreCounted() {
        Course lab = course("CourseCode_01", 30);
        lab.addRequiredFeature("computers");
        Classroom normal = new Classroom("Classroom_01", 50);
        Classroom computerLab = new Classroom("Classroom_02", 20);
        computerLab.addFeature("computers");

        List<String> errors = new ScheduleGenerator(List.of(lab), List.of(normal, computerLab), period(5, 3))
                .checkFeasibility();
        assertEquals(1, errors.size());
    }

    @Test
    void examLongerThanEverySlotIsReported() {
        Course longExam = new Course("CourseCode_01", 180);
        List<String> errors = new ScheduleGenerator(List.of(longExam),
                List.of(new Classroom("Classroom_01", 40)), period(5, 3)).checkFeasibility();
        assertEquals(1, errors.size());
    }

    @Test
    void twoSlotsPerDayAllowOnlyOneExamPerStudent() {
        // 3 exams, 2 days with 2 slots: no back-to-back exams, so only 2 exams fit
        Student student = new Student("Std_ID_001");
        List<Course> courses = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            Course c = new Course("CourseCode_0" + i, 90);
            c.addStudent(student);
            courses.add(c);
        }
        List<String> errors = new ScheduleGenerator(courses,
                List.of(new Classroom("Classroom_01", 40)), period(2, 2)).checkFeasibility();
        assertEquals(1, errors.size());
    }

    @Test
    void emptyPeriodGivesOneClearError() {
        ExamPeriod weekend = new ExamPeriod(LocalDate.of(2027, 1, 16), LocalDate.of(2027, 1, 17));
        weekend.addDailySlot(LocalTime.of(9, 0), LocalTime.of(11, 0));
        List<String> errors = new ScheduleGenerator(List.of(course("CourseCode_01", 5)),
                List.of(new Classroom("Classroom_01", 40)), weekend).checkFeasibility();
        assertEquals(List.of("The exam period has no time slots."), errors);
    }

    @Test
    void coursesAreOrderedFromHardestToEasiest() {
        Student shared = new Student("Std_ID_001");
        Course a = course("CourseCode_01", 10);
        Course b = course("CourseCode_02", 50);
        Course c = course("CourseCode_03", 10);
        Course fixed = course("CourseCode_04", 1);
        a.addStudent(shared);
        c.addStudent(shared);
        fixed.setFixedTimeSlot(period(1, 1).getTimeSlots().get(0));

        List<Course> ordered = new ScheduleGenerator(List.of(a, b, c, fixed), List.of(),
                period(5, 3)).orderCourses();
        // fixed first; a and c have one conflict each (a before c by code); b has none
        assertEquals(List.of(fixed, a, c, b), ordered);
    }

    // ---- generate() ----

    private final List<Classroom> rooms = List.of(new Classroom("Classroom_01", 100));

    private List<Course> sharing(Student student, int count, int difficulty) {
        List<Course> courses = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            Course c = new Course("CourseCode_0" + i, 90);
            c.setDifficultyLevel(difficulty);
            c.addStudent(student);
            courses.add(c);
        }
        return courses;
    }

    @Test
    void everyCourseGetsATimeSlot() {
        List<Course> courses = List.of(course("CourseCode_01", 5), course("CourseCode_02", 5), course("CourseCode_03", 5));
        ScheduleGenerator generator = new ScheduleGenerator(courses, rooms, period(2, 3));
        assertEquals(3, generator.generate().getExams().size());
        assertTrue(generator.getProblems().isEmpty());
    }

    @Test
    void sharedStudentHasNoClashAndNoBackToBackExams() {
        List<Course> courses = sharing(new Student("Std_ID_001"), 2, 1);
        ExamSchedule s = new ScheduleGenerator(courses, rooms, period(1, 3)).generate();
        // one day with three slots: the only valid choice is slot 1 and slot 3
        assertEquals(2, Math.abs(s.getExams().get(0).getTimeSlot().getSlotNumber()
                - s.getExams().get(1).getTimeSlot().getSlotNumber()));
    }

    @Test
    void studentHasAtMostTwoExamsPerDay() {
        List<Course> courses = sharing(new Student("Std_ID_001"), 4, 1);
        ExamSchedule s = new ScheduleGenerator(courses, rooms, period(2, 5)).generate();
        assertEquals(4, s.getExams().size());
        Map<LocalDate, Integer> perDay = new HashMap<>();
        for (ScheduledExam e : s.getExams()) {
            perDay.merge(e.getTimeSlot().getDate(), 1, Integer::sum);
        }
        assertTrue(perDay.values().stream().allMatch(n -> n <= 2));
    }

    @Test
    void courseWithoutAValidSlotIsReported() {
        // one day with three slots holds only two exams of the same student
        ScheduleGenerator generator = new ScheduleGenerator(sharing(new Student("Std_ID_001"), 3, 1), rooms, period(1, 3));
        assertEquals(2, generator.generate().getExams().size());
        assertEquals(1, generator.getProblems().size());
    }

    @Test
    void fixedExamStaysInItsSlot() {
        ExamPeriod p = period(3, 3);
        Course fixed = course("CourseCode_01", 5);
        fixed.setFixedTimeSlot(p.getTimeSlots().get(4));
        ExamSchedule s = new ScheduleGenerator(List.of(fixed), rooms, p).generate();
        assertEquals(p.getTimeSlots().get(4), s.getExams().get(0).getTimeSlot());
    }

    @Test
    void fixedSlotThatBreaksARuleIsReported() {
        ExamPeriod p = period(3, 3);
        List<Course> courses = sharing(new Student("Std_ID_001"), 2, 1);
        courses.get(0).setFixedTimeSlot(p.getTimeSlots().get(0));
        courses.get(1).setFixedTimeSlot(p.getTimeSlots().get(0)); // same slot, same student
        ScheduleGenerator generator = new ScheduleGenerator(courses, rooms, p);
        assertEquals(1, generator.generate().getExams().size());
        assertEquals(1, generator.getProblems().size());
    }

    @Test
    void difficultExamsAreNotOnNeighbouringDays() {
        ExamSchedule s = new ScheduleGenerator(sharing(new Student("Std_ID_001"), 2, 3), rooms, period(3, 3)).generate();
        LocalDate first = s.getExams().get(0).getTimeSlot().getDate();
        LocalDate second = s.getExams().get(1).getTimeSlot().getDate();
        assertTrue(Math.abs(first.toEpochDay() - second.toEpochDay()) >= 2);
    }
}

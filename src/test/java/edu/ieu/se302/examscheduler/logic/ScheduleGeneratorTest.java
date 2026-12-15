package edu.ieu.se302.examscheduler.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.ieu.se302.examscheduler.model.Classroom;
import edu.ieu.se302.examscheduler.model.ClassroomAllocation;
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

    // ---- classrooms (step 4) ----

    private Classroom room(String name, int capacity) {
        return new Classroom(name, capacity);
    }

    private ScheduledExam onlyExam(List<Course> courses, List<Classroom> rooms) {
        return new ScheduleGenerator(courses, rooms, period(1, 3)).generate().getExams().get(0);
    }

    @Test
    void smallestLargeEnoughRoomIsChosen() {
        ScheduledExam e = onlyExam(List.of(course("CourseCode_01", 40)),
                List.of(room("Classroom_01", 30), room("Classroom_02", 50), room("Classroom_03", 100)));
        assertEquals(1, e.getAllocations().size());
        assertEquals("Classroom_02", e.getAllocations().get(0).getClassroom().getName());
    }

    @Test
    void largeExamIsSplitAndStudentsAreSeatedById() {
        ScheduledExam e = onlyExam(List.of(course("CourseCode_01", 55)),
                List.of(room("Classroom_01", 30), room("Classroom_02", 20), room("Classroom_03", 30)));
        int seated = 0;
        for (ClassroomAllocation a : e.getAllocations()) {
            seated += a.getStudentCount();
        }
        assertEquals(2, e.getAllocations().size());
        assertEquals(55, seated);
        assertEquals("CourseCode_01_0", e.getAllocations().get(0).getStudents().get(0).getId());
    }

    @Test
    void computerLabIsNotUsedWhenAPlainRoomFits() {
        Classroom lab = room("Classroom_01", 40);
        lab.addFeature("computers");
        ScheduledExam e = onlyExam(List.of(course("CourseCode_01", 30)), List.of(lab, room("Classroom_02", 60)));
        assertEquals("Classroom_02", e.getAllocations().get(0).getClassroom().getName());
    }

    @Test
    void changeoverTimeIsKeptInTheSameRoom() {
        // slot 1 ends at 11:00 and slot 2 starts at 11:10, so two 120-minute exams cannot use one room in both
        ExamPeriod p = new ExamPeriod(LocalDate.of(2027, 1, 11), LocalDate.of(2027, 1, 11));
        p.addDailySlot(LocalTime.of(9, 0), LocalTime.of(11, 0));
        p.addDailySlot(LocalTime.of(11, 10), LocalTime.of(13, 10));
        p.addDailySlot(LocalTime.of(14, 0), LocalTime.of(16, 0));
        List<Course> courses = List.of(new Course("CourseCode_01", 120), new Course("CourseCode_02", 120));
        courses.get(0).addStudent(new Student("Std_ID_001"));
        courses.get(1).addStudent(new Student("Std_ID_002"));

        ExamSchedule s = new ScheduleGenerator(courses, List.of(room("Classroom_01", 40)), p).generate();
        assertEquals(2, s.getExams().size());
        assertTrue(new ScheduleValidator(p).validate(s).isEmpty());
    }

    @Test
    void generatedScheduleKeepsAllHardRules() {
        ExamPeriod p = period(3, 3);
        Student shared = new Student("Std_ID_000");
        List<Course> courses = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            Course c = course("CourseCode_0" + i, 25);
            c.addStudent(shared);
            courses.add(c);
        }
        List<Classroom> rooms = List.of(room("Classroom_01", 20), room("Classroom_02", 30));
        ScheduleGenerator generator = new ScheduleGenerator(courses, rooms, p);
        ExamSchedule s = generator.generate();
        assertEquals(6, s.getExams().size());
        assertTrue(new ScheduleValidator(p).validate(s).isEmpty());
    }

    // ---- moving a blocking exam (step 5) and cancelling ----

    private List<Classroom> manyRooms() {
        List<Classroom> list = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            list.add(room("Classroom_0" + i, 100));
        }
        return list;
    }

    @Test
    void blockingExamIsMovedSoThatEveryCourseFits() {
        // two days with two slots: each student can have only one exam per day
        Student[] s = new Student[6];
        for (int i = 0; i < 6; i++) {
            s[i] = new Student("Std_ID_00" + i);
        }
        int[][] enrolled = {{2, 3}, {0, 5}, {2}, {1, 5}, {0}, {1, 3}};
        List<Course> courses = new ArrayList<>();
        for (int c = 0; c < 6; c++) {
            Course course = new Course("CourseCode_0" + c, 90);
            for (int i : enrolled[c]) {
                course.addStudent(s[i]);
            }
            courses.add(course);
        }
        ExamPeriod p = period(2, 2);
        ScheduleGenerator generator = new ScheduleGenerator(courses, manyRooms(), p);
        ExamSchedule schedule = generator.generate();
        assertTrue(generator.getProblems().isEmpty());
        assertEquals(6, schedule.getExams().size());
        assertTrue(new ScheduleValidator(p).validate(schedule).isEmpty());
    }

    @Test
    void fixedExamIsNeverMoved() {
        // the fixed exam is in the middle slot, so the other exam of the student has no valid slot
        ExamPeriod p = period(1, 3);
        List<Course> courses = sharing(new Student("Std_ID_001"), 2, 1);
        courses.get(0).setFixedTimeSlot(p.getTimeSlots().get(1));
        ScheduleGenerator generator = new ScheduleGenerator(courses, manyRooms(), p);
        ExamSchedule schedule = generator.generate();
        assertEquals(1, schedule.getExams().size());
        assertEquals(p.getTimeSlots().get(1), schedule.getExams().get(0).getTimeSlot());
        assertEquals(1, generator.getProblems().size());
    }

    @Test
    void cancelledGenerateStopsEarly() {
        List<Course> courses = List.of(course("CourseCode_01", 5), course("CourseCode_02", 5));
        ScheduleGenerator generator = new ScheduleGenerator(courses, manyRooms(), period(2, 3));
        Thread.currentThread().interrupt(); // what Cancel does to the background task
        try {
            assertEquals(0, generator.generate().getExams().size());
            assertEquals(List.of("Generate was cancelled."), generator.getProblems());
        } finally {
            Thread.interrupted(); // clear the flag for the other tests
        }
    }

    @Test
    void coursesThatAllShareStudentsNeedEnoughExamDays() {
        // every two of the four courses share one student, but no student has more than two exams
        List<Course> courses = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            courses.add(new Course("CourseCode_0" + i, 90));
        }
        for (int i = 0; i < 4; i++) {
            for (int j = i + 1; j < 4; j++) {
                Student student = new Student("Std_ID_" + i + j);
                courses.get(i).addStudent(student);
                courses.get(j).addStudent(student);
            }
        }
        // one day with four slots holds only two of them (slots 1 and 3, or 2 and 4)
        List<String> errors = new ScheduleGenerator(courses, manyRooms(), period(1, 4)).checkFeasibility();
        assertEquals(1, errors.size());
        // two days are enough
        assertTrue(new ScheduleGenerator(courses, manyRooms(), period(2, 4)).checkFeasibility().isEmpty());
    }
}

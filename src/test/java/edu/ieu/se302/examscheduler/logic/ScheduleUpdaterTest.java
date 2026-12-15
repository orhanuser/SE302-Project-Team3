package edu.ieu.se302.examscheduler.logic;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.ieu.se302.examscheduler.model.Classroom;
import edu.ieu.se302.examscheduler.model.ClassroomAllocation;
import edu.ieu.se302.examscheduler.model.Course;
import edu.ieu.se302.examscheduler.model.ExamPeriod;
import edu.ieu.se302.examscheduler.model.ExamSchedule;
import edu.ieu.se302.examscheduler.model.FileType;
import edu.ieu.se302.examscheduler.model.ScheduleStatus;
import edu.ieu.se302.examscheduler.model.ScheduledExam;
import edu.ieu.se302.examscheduler.model.Student;
import edu.ieu.se302.examscheduler.model.TimeSlot;
import edu.ieu.se302.examscheduler.storage.DataRepository;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScheduleUpdaterTest {

    @TempDir
    Path folder;

    private DataRepository repository;
    private ScheduleUpdater updater;
    private List<TimeSlot> slots;

    // the data that is saved by saveData(): course code -> student IDs, classroom name -> capacity
    private final Map<String, List<String>> attendance = new LinkedHashMap<>();
    private final Map<String, Integer> capacities = new LinkedHashMap<>();

    @BeforeEach
    void openDatabase() {
        repository = new DataRepository(folder.resolve("test.db"));
        updater = new ScheduleUpdater(repository);

        // Monday 11.01.2027 to Friday 15.01.2027, three slots per day: 15 slots, index 0-2 is Monday
        ExamPeriod period = new ExamPeriod(LocalDate.of(2027, 1, 11), LocalDate.of(2027, 1, 15));
        period.addDailySlot(LocalTime.of(9, 0), LocalTime.of(11, 0));
        period.addDailySlot(LocalTime.of(11, 30), LocalTime.of(13, 30));
        period.addDailySlot(LocalTime.of(14, 0), LocalTime.of(16, 0));
        repository.saveExamPeriod(period);
        slots = period.getTimeSlots();

        attendance.put("CourseCode_01", new ArrayList<>(List.of("Std_ID_001", "Std_ID_002")));
        attendance.put("CourseCode_02", new ArrayList<>(List.of("Std_ID_003", "Std_ID_004")));
        capacities.put("Classroom_01", 10);
        capacities.put("Classroom_02", 10);
        saveData();

        // CourseCode_01 on Monday 09:00 in Classroom_01, CourseCode_02 on Monday 09:00 in Classroom_02
        ExamSchedule schedule = new ExamSchedule();
        schedule.addExam(exam("CourseCode_01", 0, "Classroom_01"));
        schedule.addExam(exam("CourseCode_02", 0, "Classroom_02"));
        repository.saveSchedule(schedule);
    }

    @AfterEach
    void closeDatabase() {
        repository.close();
    }

    /** Saves the students, courses, attendance lists and classrooms of the maps above. */
    private void saveData() {
        Map<String, Student> students = new LinkedHashMap<>();
        List<Object> courses = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : attendance.entrySet()) {
            Course course = new Course(entry.getKey(), 90);
            for (String id : entry.getValue()) {
                course.addStudent(students.computeIfAbsent(id, Student::new));
            }
            courses.add(course);
        }
        List<Object> classrooms = new ArrayList<>();
        capacities.forEach((name, capacity) -> classrooms.add(new Classroom(name, capacity)));

        repository.saveData(FileType.STUDENTS, new ArrayList<>(students.values()));
        repository.saveData(FileType.COURSES, courses);
        repository.saveData(FileType.ATTENDANCE, courses);
        repository.saveData(FileType.CLASSROOMS, classrooms);
    }

    /** An exam of a saved course in one classroom, using the saved objects. */
    private ScheduledExam exam(String code, int slot, String room) {
        Course course = null;
        for (Object o : repository.loadCurrentData(FileType.ATTENDANCE)) {
            if (((Course) o).getCode().equals(code)) {
                course = (Course) o;
            }
        }
        ScheduledExam exam = new ScheduledExam(course, slots.get(slot));
        ClassroomAllocation allocation = new ClassroomAllocation(new Classroom(room, capacities.get(room)));
        course.getStudents().forEach(allocation::addStudent);
        exam.addAllocation(allocation);
        return exam;
    }

    /** What the screens do after new data is saved: mark outdated, load, update and save the schedule. */
    private ExamSchedule changeDataAndUpdate(List<String> problems) {
        saveData();
        updater.onDataChanged();
        ExamSchedule schedule = repository.loadExamSchedule();
        problems.addAll(updater.update(schedule));
        if (problems.isEmpty()) {
            repository.saveSchedule(schedule);
        }
        return schedule;
    }

    private static ScheduledExam examOf(ExamSchedule s, String code) {
        for (ScheduledExam exam : s.getExams()) {
            if (exam.getCourse().getCode().equals(code)) {
                return exam;
            }
        }
        return null;
    }

    private static List<String> seated(ScheduledExam exam) {
        List<String> ids = new ArrayList<>();
        for (ClassroomAllocation allocation : exam.getAllocations()) {
            allocation.getStudents().forEach(s -> ids.add(s.getId()));
        }
        ids.sort(null);
        return ids;
    }

    private List<String> validate(ExamSchedule s) {
        return new ScheduleValidator(repository.loadExamPeriod()).validate(s);
    }

    // ------------------------------------------------------------------ onDataChanged

    @Test
    void onDataChangedMarksTheSavedScheduleOutdated() {
        updater.onDataChanged();
        assertEquals(ScheduleStatus.OUTDATED, repository.loadExamSchedule().getStatus());
    }

    @Test
    void onDataChangedWithoutScheduleDoesNothing() {
        repository.close();
        repository = new DataRepository(folder.resolve("empty.db"));
        ScheduleUpdater empty = new ScheduleUpdater(repository);
        assertDoesNotThrow(empty::onDataChanged);
        assertTrue(empty.findAffectedExams().isEmpty());
    }

    // ------------------------------------------------------------------ findAffectedExams

    @Test
    void noExamIsAffectedIfTheDataDidNotChange() {
        updater.onDataChanged();
        assertTrue(updater.findAffectedExams().isEmpty());
    }

    @Test
    void examWithANewStudentIsAffected() {
        attendance.get("CourseCode_01").add("Std_ID_005");
        saveData();
        updater.onDataChanged();

        List<ScheduledExam> affected = updater.findAffectedExams();
        assertEquals(1, affected.size());
        assertEquals("CourseCode_01", affected.get(0).getCourse().getCode());
    }

    @Test
    void newCourseIsAffectedAndHasNoTimeSlot() {
        attendance.put("CourseCode_03", new ArrayList<>(List.of("Std_ID_009")));
        saveData();
        updater.onDataChanged();

        List<ScheduledExam> affected = updater.findAffectedExams();
        assertEquals(1, affected.size());
        assertEquals("CourseCode_03", affected.get(0).getCourse().getCode());
        assertEquals(null, affected.get(0).getTimeSlot());
    }

    // ------------------------------------------------------------------ update

    @Test
    void unchangedScheduleBecomesValidAgain() {
        List<String> problems = new ArrayList<>();
        ExamSchedule schedule = changeDataAndUpdate(problems);

        assertTrue(problems.isEmpty(), problems.toString());
        assertEquals(ScheduleStatus.VALID, repository.loadExamSchedule().getStatus());
        assertEquals(slots.get(0), examOf(schedule, "CourseCode_01").getTimeSlot());
        assertEquals(slots.get(0), examOf(schedule, "CourseCode_02").getTimeSlot());
    }

    @Test
    void newStudentIsSeatedAndTheExamKeepsItsSlotAndClassroom() {
        attendance.get("CourseCode_01").add("Std_ID_005");
        List<String> problems = new ArrayList<>();
        changeDataAndUpdate(problems);

        assertTrue(problems.isEmpty(), problems.toString());
        ExamSchedule saved = repository.loadExamSchedule();
        assertEquals(ScheduleStatus.VALID, saved.getStatus());
        ScheduledExam exam = examOf(saved, "CourseCode_01");
        assertEquals(slots.get(0), exam.getTimeSlot());
        assertEquals("Classroom_01", exam.getAllocations().get(0).getClassroom().getName());
        assertEquals(List.of("Std_ID_001", "Std_ID_002", "Std_ID_005"), seated(exam));
        assertTrue(validate(saved).isEmpty());
    }

    @Test
    void onlyTheExamWithTheClashIsMoved() {
        // Std_ID_001 now takes both courses, which are at the same time on Monday 09:00
        attendance.get("CourseCode_02").add("Std_ID_001");
        List<String> problems = new ArrayList<>();
        ExamSchedule schedule = changeDataAndUpdate(problems);

        assertTrue(problems.isEmpty(), problems.toString());
        ScheduledExam bigger = examOf(schedule, "CourseCode_02"); // 3 students: placed first, keeps its slot
        ScheduledExam moved = examOf(schedule, "CourseCode_01");
        assertEquals(slots.get(0), bigger.getTimeSlot());
        assertNotEquals(slots.get(0), moved.getTimeSlot());
        // not back-to-back with 09:00 on Monday, so not Monday 11:30
        assertNotEquals(slots.get(1), moved.getTimeSlot());
        assertEquals(ScheduleStatus.VALID, schedule.getStatus());
        assertTrue(validate(schedule).isEmpty());
    }

    @Test
    void examIsSplitWhenItsClassroomBecomesTooSmall() {
        capacities.put("Classroom_01", 1);
        capacities.put("Classroom_03", 1);
        List<String> problems = new ArrayList<>();
        ExamSchedule schedule = changeDataAndUpdate(problems);

        assertTrue(problems.isEmpty(), problems.toString());
        ScheduledExam exam = examOf(schedule, "CourseCode_01");
        assertEquals(List.of("Std_ID_001", "Std_ID_002"), seated(exam));
        assertTrue(validate(schedule).isEmpty());
        // CourseCode_02 was not affected and keeps Classroom_02
        assertEquals("Classroom_02", examOf(schedule, "CourseCode_02").getAllocations().get(0).getClassroom().getName());
    }

    @Test
    void newCourseIsAddedToTheSchedule() {
        attendance.put("CourseCode_03", new ArrayList<>(List.of("Std_ID_001", "Std_ID_009")));
        List<String> problems = new ArrayList<>();
        changeDataAndUpdate(problems);

        assertTrue(problems.isEmpty(), problems.toString());
        ExamSchedule saved = repository.loadExamSchedule();
        assertEquals(3, saved.getExams().size());
        ScheduledExam exam = examOf(saved, "CourseCode_03");
        assertNotNull(exam.getTimeSlot());
        assertEquals(List.of("Std_ID_001", "Std_ID_009"), seated(exam));
        assertTrue(validate(saved).isEmpty());
    }

    @Test
    void scheduleIsNotChangedIfAnExamCannotBePlaced() {
        // 25 students, but the classrooms have only 20 seats
        List<String> many = new ArrayList<>();
        for (int i = 10; i < 35; i++) {
            many.add("Std_ID_0" + i);
        }
        attendance.put("CourseCode_01", many);
        List<String> problems = new ArrayList<>();
        ExamSchedule schedule = changeDataAndUpdate(problems);

        assertEquals(1, problems.size());
        assertTrue(problems.get(0).startsWith("CourseCode_01"));
        assertEquals(ScheduleStatus.OUTDATED, schedule.getStatus());
        assertEquals(ScheduleStatus.OUTDATED, repository.loadExamSchedule().getStatus());
        assertFalse(examOf(schedule, "CourseCode_02").getAllocations().isEmpty());
    }
}

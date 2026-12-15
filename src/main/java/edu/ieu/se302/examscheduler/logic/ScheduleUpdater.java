package edu.ieu.se302.examscheduler.logic;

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

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Updates the exam schedule when the data or the exam period changes (FR 26, 42).
 *
 * <ol>
 *   <li>{@link #onDataChanged()} is called after new data is saved. It marks the saved schedule as OUTDATED.</li>
 *   <li>{@link #findAffectedExams()} finds the exams that do not fit the new data any more, for example an exam
 *       with a new student, or an exam in a classroom that became smaller or unavailable.</li>
 *   <li>{@link #update(ExamSchedule)} places only these exams again. All other exams keep their time slots and
 *       classrooms, and an affected exam stays in its old time slot if it can (soft rule 4).</li>
 * </ol>
 *
 * The schedule must be loaded with {@link DataRepository#loadExamSchedule()} after the data change, because
 * then its courses already have the new students and its classrooms the new capacities.
 */
public class ScheduleUpdater {

    private final DataRepository repository;
    private ExamSchedule schedule; // the schedule that onDataChanged loaded, or the last one given to update

    public ScheduleUpdater(DataRepository repository) {
        this.repository = repository;
    }

    /**
     * Marks the saved schedule as OUTDATED and saves it (FR 26). Does nothing if there is no saved schedule.
     * The controller calls this after DataImporter.confirmSave() or after the exam period is saved.
     */
    public void onDataChanged() {
        schedule = repository.loadExamSchedule();
        if (schedule != null && schedule.getStatus() == ScheduleStatus.VALID) {
            schedule.markOutdated();
            repository.saveSchedule(schedule);
        }
    }

    /**
     * Returns the exams of the schedule that break a rule with the current data, and a new exam without
     * a time slot for each course that has students but is not in the schedule yet.
     * Returns an empty list if there is no schedule.
     */
    public List<ScheduledExam> findAffectedExams() {
        if (schedule == null) {
            schedule = repository.loadExamSchedule();
        }
        if (schedule == null) {
            return new ArrayList<>();
        }
        ExamPeriod period = repository.loadExamPeriod();
        if (period == null) {
            return new ArrayList<>(schedule.getExams());
        }
        return findAffectedExams(schedule, period);
    }

    /**
     * Places the affected exams again and marks the schedule VALID if it has no broken rules (FR 42, NFR 8).
     * The controller saves the schedule after this with {@link DataRepository#saveSchedule(ExamSchedule)}.
     *
     * <p>If an exam cannot be placed, nothing in the schedule is changed, it stays OUTDATED, and the problems
     * are returned. The user can then generate a new schedule. An exam that is placed again has no invigilators,
     * so InvigilatorAssigner.assign(s) should be called after this if there is an invigilator list.
     *
     * @return the problems; an empty list means the schedule was updated and is VALID
     */
    public List<String> update(ExamSchedule s) {
        schedule = s;
        List<String> problems = new ArrayList<>();
        ExamPeriod period = repository.loadExamPeriod();
        if (period == null) {
            problems.add("The exam period is not saved.");
            return problems;
        }

        List<ScheduledExam> affected = findAffectedExams(s, period);
        if (!affected.isEmpty()) {
            problems.addAll(placeAgain(s, affected, period, classroomsOf(s)));
            if (!problems.isEmpty()) {
                return problems;
            }
        }

        List<String> errors = new ScheduleValidator(period).validate(s);
        if (errors.isEmpty()) {
            s.markValid();
        } else {
            s.markOutdated();
        }
        return errors;
    }

    // ------------------------------------------------------------------ finding the affected exams

    List<ScheduledExam> findAffectedExams(ExamSchedule s, ExamPeriod period) {
        List<ScheduledExam> affected = new ArrayList<>();
        Set<TimeSlot> periodSlots = new HashSet<>(period.getTimeSlots());
        ScheduleValidator validator = new ScheduleValidator(period);
        validator.validate(s);

        Set<String> scheduled = new HashSet<>();
        for (ScheduledExam exam : s.getExams()) {
            scheduled.add(exam.getCourse().getCode());
            boolean slotGone = exam.getTimeSlot() == null || !periodSlots.contains(exam.getTimeSlot());
            if (slotGone || !seatsMatchStudents(exam) || !validator.checkMove(exam, exam.getTimeSlot()).isEmpty()) {
                affected.add(exam);
            }
        }

        // courses that have students but no exam yet, for example courses of a new attendance list
        for (Course course : coursesOf(s)) {
            if (!scheduled.contains(course.getCode()) && course.getStudentCount() > 0) {
                affected.add(new ScheduledExam(course, null));
            }
        }
        return affected;
    }

    /** True if every student of the course has exactly one seat in the exam and nobody else has one. */
    private static boolean seatsMatchStudents(ScheduledExam exam) {
        Set<String> seated = new HashSet<>();
        int seats = 0;
        for (ClassroomAllocation allocation : exam.getAllocations()) {
            for (Student student : allocation.getStudents()) {
                seated.add(student.getId());
                seats++;
            }
        }
        Set<String> expected = new HashSet<>();
        for (Student student : exam.getStudents()) {
            expected.add(student.getId());
        }
        return seats == seated.size() && seated.equals(expected);
    }

    /**
     * All courses that are connected to the schedule through their students, and the other saved courses.
     * The courses of the schedule are used where they exist, so a student is the same object in every course
     * and the validator can find the students that two exams share.
     */
    private List<Course> coursesOf(ExamSchedule s) {
        Map<String, Course> courses = new LinkedHashMap<>();
        Deque<Course> todo = new ArrayDeque<>();
        for (ScheduledExam exam : s.getExams()) {
            todo.add(exam.getCourse());
        }
        while (!todo.isEmpty()) {
            Course course = todo.poll();
            if (courses.putIfAbsent(course.getCode(), course) != null) {
                continue;
            }
            for (Student student : course.getStudents()) {
                todo.addAll(student.getCourses());
            }
        }
        // a saved course that shares no student with the courses above
        for (Object o : repository.loadCurrentData(FileType.COURSES)) {
            Course course = (Course) o;
            courses.putIfAbsent(course.getCode(), course);
        }
        return new ArrayList<>(courses.values());
    }

    /** The saved classrooms; the classroom objects of the schedule are used where they exist. */
    private List<Classroom> classroomsOf(ExamSchedule s) {
        Map<String, Classroom> inSchedule = new HashMap<>();
        for (ScheduledExam exam : s.getExams()) {
            for (ClassroomAllocation allocation : exam.getAllocations()) {
                inSchedule.put(allocation.getClassroom().getName(), allocation.getClassroom());
            }
        }
        List<Classroom> classrooms = new ArrayList<>();
        for (Object o : repository.loadCurrentData(FileType.CLASSROOMS)) {
            Classroom room = (Classroom) o;
            classrooms.add(inSchedule.getOrDefault(room.getName(), room));
        }
        return classrooms;
    }

    // ------------------------------------------------------------------ placing the affected exams again

    /**
     * Places the affected exams on a working copy of the schedule. Only if all of them can be placed are the
     * new time slots and classrooms copied into the real schedule.
     */
    List<String> placeAgain(ExamSchedule s, List<ScheduledExam> affected, ExamPeriod period, List<Classroom> classrooms) {
        Set<ScheduledExam> affectedSet = new HashSet<>(affected);
        ExamSchedule work = new ExamSchedule();
        for (ScheduledExam exam : s.getExams()) {
            if (!affectedSet.contains(exam)) {
                work.addExam(exam); // not changed, only used for the checks
            }
        }

        // the copies in the working schedule, in the order they are placed: bigger exams first
        Map<ScheduledExam, ScheduledExam> copies = new LinkedHashMap<>();
        List<ScheduledExam> order = new ArrayList<>(affected);
        order.sort(Comparator.comparingInt((ScheduledExam e) -> e.getStudents().size()).reversed()
                .thenComparing(e -> e.getCourse().getCode()));
        for (ScheduledExam exam : order) {
            ScheduledExam copy = new ScheduledExam(exam.getCourse(), null);
            copies.put(exam, copy);
            work.addExam(copy);
        }

        ScheduleValidator validator = new ScheduleValidator(period);
        validator.validate(work);
        List<TimeSlot> slots = period.getTimeSlots();
        List<String> problems = new ArrayList<>();
        for (Map.Entry<ScheduledExam, ScheduledExam> entry : copies.entrySet()) {
            if (!place(entry.getValue(), entry.getKey().getTimeSlot(), work, slots, classrooms, period, validator)) {
                problems.add(entry.getKey().getCourse().getCode()
                        + " could not be placed in any time slot. Please generate a new schedule.");
            }
        }
        if (!problems.isEmpty()) {
            return problems;
        }

        // all exams were placed: copy the result into the real schedule
        for (Map.Entry<ScheduledExam, ScheduledExam> entry : copies.entrySet()) {
            ScheduledExam exam = entry.getKey();
            ScheduledExam copy = entry.getValue();
            exam.setTimeSlot(copy.getTimeSlot());
            exam.getAllocations().clear();
            exam.getAllocations().addAll(copy.getAllocations());
            if (!s.getExams().contains(exam)) {
                s.addExam(exam);
            }
        }
        return problems;
    }

    /** Tries the time slots from the best to the worst and keeps the first one that breaks no rule. */
    private boolean place(ScheduledExam exam, TimeSlot oldSlot, ExamSchedule work, List<TimeSlot> slots,
                          List<Classroom> classrooms, ExamPeriod period, ScheduleValidator validator) {
        List<TimeSlot> candidates = new ArrayList<>(slots);
        candidates.sort(Comparator.comparingInt((TimeSlot t) -> cost(exam, t, oldSlot, work))
                .thenComparing(TimeSlot::getDate)
                .thenComparingInt(TimeSlot::getSlotNumber));

        for (TimeSlot slot : candidates) {
            if (slot.getLength() < exam.getCourse().getExamDuration()) {
                continue;
            }
            List<ClassroomAllocation> rooms = chooseClassrooms(exam, slot, work, classrooms, period);
            if (rooms == null) {
                continue;
            }
            exam.setTimeSlot(slot);
            exam.getAllocations().addAll(rooms);
            if (validator.checkMove(exam, slot).isEmpty()) {
                return true;
            }
            exam.getAllocations().clear();
            exam.setTimeSlot(null);
        }
        return false;
    }

    /**
     * Cost of a slot from the soft rules: staying in the old slot costs nothing and moving far costs more
     * (soft rule 4, FR 42); each student who already has an exam on that day adds to the cost (soft rule 1).
     */
    private static int cost(ScheduledExam exam, TimeSlot slot, TimeSlot oldSlot, ExamSchedule work) {
        int cost = 0;
        if (oldSlot != null && !slot.equals(oldSlot)) {
            long days = Math.abs(ChronoUnit.DAYS.between(oldSlot.getDate(), slot.getDate()));
            cost += 1000 + (int) days * 10 + Math.abs(slot.getSlotNumber() - oldSlot.getSlotNumber());
        }
        Set<Student> students = new HashSet<>(exam.getStudents());
        for (ScheduledExam other : work.getExams()) {
            if (other == exam || other.getTimeSlot() == null || !other.getTimeSlot().getDate().equals(slot.getDate())) {
                continue;
            }
            for (Student student : other.getStudents()) {
                if (students.contains(student)) {
                    cost++;
                }
            }
        }
        return cost;
    }

    /**
     * Chooses free classrooms for the exam in the slot and seats the students by student ID (algorithm step 4).
     * One classroom is used if one is big enough (the smallest of them); otherwise the biggest ones are taken
     * until all students have a seat. Classrooms with features are used for other exams only if needed (FR 39).
     *
     * @return the allocations, or null if the free classrooms do not have enough seats
     */
    private static List<ClassroomAllocation> chooseClassrooms(ScheduledExam exam, TimeSlot slot, ExamSchedule work,
                                                               List<Classroom> classrooms, ExamPeriod period) {
        Course course = exam.getCourse();
        int changeover = period.getChangeoverTime();
        LocalTime start = slot.getStartTime();
        LocalTime end = start.plusMinutes(course.getExamDuration());

        List<Classroom> free = new ArrayList<>();
        for (Classroom room : classrooms) {
            if (!room.isAvailable(slot) || !room.getFeatures().containsAll(course.getRequiredFeatures())) {
                continue;
            }
            if (!isBusy(room, slot.getDate(), start, end, changeover, work, exam)) {
                free.add(room);
            }
        }

        int needed = exam.getStudents().size();
        List<Classroom> chosen = new ArrayList<>();
        if (needed > 0) {
            // ordinary classrooms first if the course needs no feature (FR 39)
            Comparator<Classroom> extra = Comparator.comparingInt(r -> course.getRequiredFeatures().isEmpty()
                    ? r.getFeatures().size() : 0);
            Classroom single = free.stream()
                    .filter(r -> r.getCapacity() >= needed)
                    .min(extra.thenComparingInt(Classroom::getCapacity).thenComparing(Classroom::getName))
                    .orElse(null);
            if (single != null) {
                chosen.add(single);
            } else {
                free.sort(extra.thenComparing(Comparator.comparingInt(Classroom::getCapacity).reversed())
                        .thenComparing(Classroom::getName));
                int seats = 0;
                for (Classroom room : free) {
                    if (seats >= needed) {
                        break;
                    }
                    chosen.add(room);
                    seats += room.getCapacity();
                }
                if (seats < needed) {
                    return null;
                }
            }
        }

        List<Student> students = new ArrayList<>(exam.getStudents());
        students.sort(Comparator.comparing(Student::getId));
        List<ClassroomAllocation> allocations = new ArrayList<>();
        int next = 0;
        for (Classroom room : chosen) {
            ClassroomAllocation allocation = new ClassroomAllocation(room);
            while (next < students.size() && !allocation.isFull()) {
                allocation.addStudent(students.get(next++));
            }
            allocations.add(allocation);
        }
        return allocations;
    }

    /** True if the classroom has another exam that day that is closer than the changeover time (rule 6). */
    private static boolean isBusy(Classroom room, LocalDate date, LocalTime start,
                                  LocalTime end, int changeover, ExamSchedule work, ScheduledExam exam) {
        for (ScheduledExam other : work.getExams()) {
            if (other == exam || other.getTimeSlot() == null || !other.getTimeSlot().getDate().equals(date)) {
                continue;
            }
            boolean tooClose = start.isBefore(other.getEndTime().plusMinutes(changeover))
                    && other.getStartTime().isBefore(end.plusMinutes(changeover));
            if (!tooClose) {
                continue;
            }
            for (ClassroomAllocation allocation : other.getAllocations()) {
                if (allocation.getClassroom() == room) {
                    return true;
                }
            }
        }
        return false;
    }
}

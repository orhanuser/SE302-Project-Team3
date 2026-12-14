package edu.ieu.se302.examscheduler.logic;

import edu.ieu.se302.examscheduler.model.Classroom;
import edu.ieu.se302.examscheduler.model.Course;
import edu.ieu.se302.examscheduler.model.ExamPeriod;
import edu.ieu.se302.examscheduler.model.ExamSchedule;
import edu.ieu.se302.examscheduler.model.ScheduledExam;
import edu.ieu.se302.examscheduler.model.Student;
import edu.ieu.se302.examscheduler.model.TimeSlot;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Creates the exam schedule (FR 7, 8, 28-39, 50-52).
 * Step 1 checks if a schedule is possible, step 2 orders the courses,
 * step 3 places each exam in a time slot.
 */
public class ScheduleGenerator {

    private final List<Course> courses;
    private final List<Classroom> classrooms;
    private final ExamPeriod period;
    private final List<String> problems = new ArrayList<>(); // courses that could not be scheduled
    private final Map<Student, List<ScheduledExam>> examsOf = new HashMap<>(); // placed exams of each student

    public ScheduleGenerator(List<Course> courses, List<Classroom> classrooms, ExamPeriod period) {
        this.courses = courses;
        this.classrooms = classrooms;
        this.period = period;
    }

    /** Step 1: returns the problems that make a schedule impossible; empty if there are none. */
    public List<String> checkFeasibility() {
        List<String> errors = new ArrayList<>();

        List<TimeSlot> slots = period.getTimeSlots();
        if (slots.isEmpty()) {
            errors.add("The exam period has no time slots.");
            return errors;
        }

        // FR 50: enough seats in the classrooms that have the features the course needs
        for (Course course : courses) {
            int capacity = suitableCapacity(course);
            if (course.getStudentCount() > capacity) {
                errors.add(course.getCode() + " has " + course.getStudentCount()
                        + " students but the suitable classrooms have only " + capacity + " seats.");
            }
        }

        // FR 51: every exam fits in at least one time slot
        int longestSlot = 0;
        for (TimeSlot slot : slots) {
            longestSlot = Math.max(longestSlot, slot.getLength());
        }
        for (Course course : courses) {
            if (course.getExamDuration() > longestSlot) {
                errors.add(course.getCode() + " lasts " + course.getExamDuration()
                        + " minutes, which is longer than every time slot.");
            }
        }

        // FR 52: a student has at most 2 exams per day and none back-to-back,
        // so a day with 1 or 2 slots can hold only 1 of their exams
        Map<LocalDate, Integer> slotsPerDay = new TreeMap<>();
        for (TimeSlot slot : slots) {
            slotsPerDay.merge(slot.getDate(), 1, Integer::sum);
        }
        int examsPossible = 0;
        for (int count : slotsPerDay.values()) {
            examsPossible += count >= 3 ? 2 : 1;
        }
        Student busiest = null;
        for (Course course : courses) {
            for (Student student : course.getStudents()) {
                if (busiest == null || student.getCourses().size() > busiest.getCourses().size()) {
                    busiest = student;
                }
            }
        }
        if (busiest != null && busiest.getCourses().size() > examsPossible) {
            errors.add("The exam period is too short: " + busiest.getId() + " has "
                    + busiest.getCourses().size() + " exams, but the exam days allow at most "
                    + examsPossible + " exams per student.");
        }

        return errors;
    }

    /** Step 2: fixed exams first, then most conflicts, then most students, then course code. */
    public List<Course> orderCourses() {
        // count the conflicts once, not again in every comparison
        Map<Course, Integer> conflicts = new HashMap<>();
        for (Course course : courses) {
            conflicts.put(course, countConflicts(course));
        }
        List<Course> ordered = new ArrayList<>(courses);
        ordered.sort((a, b) -> {
            boolean aFixed = a.getFixedTimeSlot() != null;
            boolean bFixed = b.getFixedTimeSlot() != null;
            if (aFixed != bFixed) {
                return aFixed ? -1 : 1;
            }
            int byConflicts = Integer.compare(conflicts.get(b), conflicts.get(a));
            if (byConflicts != 0) {
                return byConflicts;
            }
            int byStudents = Integer.compare(b.getStudentCount(), a.getStudentCount());
            if (byStudents != 0) {
                return byStudents;
            }
            return a.getCode().compareTo(b.getCode());
        });
        return ordered;
    }

    private int suitableCapacity(Course course) {
        int capacity = 0;
        for (Classroom room : classrooms) {
            boolean suitable = true;
            for (String feature : course.getRequiredFeatures()) {
                if (!room.hasFeature(feature)) {
                    suitable = false;
                }
            }
            if (suitable) {
                capacity += room.getCapacity();
            }
        }
        return capacity;
    }

    /**
     * Step 3: places the courses in the order of step 2, each in the valid slot with the lowest cost.
     * Courses without a valid slot are left out and listed in getProblems().
     */
    public ExamSchedule generate() {
        problems.clear();
        examsOf.clear();
        ExamSchedule schedule = new ExamSchedule();
        List<TimeSlot> slots = period.getTimeSlots();

        for (Course course : orderCourses()) {
            TimeSlot best = null;
            if (course.getFixedTimeSlot() != null) {
                // FR 9: a fixed exam stays in its slot, but only if the slot keeps the hard rules
                if (isValidSlot(course, course.getFixedTimeSlot())) {
                    best = course.getFixedTimeSlot();
                } else {
                    problems.add(course.getCode() + " could not be scheduled: its fixed time slot "
                            + course.getFixedTimeSlot() + " breaks a rule.");
                    continue;
                }
            } else {
                int bestCost = Integer.MAX_VALUE;
                for (TimeSlot slot : slots) {
                    if (!isValidSlot(course, slot)) {
                        continue;
                    }
                    int cost = cost(course, slot);
                    if (cost < bestCost) {
                        best = slot;
                        bestCost = cost;
                    }
                }
            }
            if (best == null) {
                problems.add(course.getCode() + " could not be scheduled: there is no valid time slot.");
                continue;
            }
            ScheduledExam exam = new ScheduledExam(course, best);
            schedule.addExam(exam);
            for (Student student : course.getStudents()) {
                examsOf.computeIfAbsent(student, k -> new ArrayList<>()).add(exam);
            }
        }
        return schedule;
    }

    public List<String> getProblems() {
        return problems;
    }

    // Hard rules 1-4 for the students of the course
    private boolean isValidSlot(Course course, TimeSlot slot) {
        if (slot.getLength() < course.getExamDuration()) {
            return false;
        }
        for (Student student : course.getStudents()) {
            int sameDay = 0;
            for (ScheduledExam other : examsOf.getOrDefault(student, List.of())) {
                TimeSlot t = other.getTimeSlot();
                if (t.equals(slot)) {
                    return false;
                }
                if (t.getDate().equals(slot.getDate())) {
                    sameDay++;
                    if (Math.abs(t.getSlotNumber() - slot.getSlotNumber()) == 1) {
                        return false;
                    }
                }
            }
            if (sameDay >= 2) {
                return false;
            }
        }
        return true;
    }

    /*
     * Soft rules: each student who already has an exam on that day adds 1 (FR 41);
     * two difficult exams of a student on the same or the next day add 3 (FR 13).
     */
    private int cost(Course course, TimeSlot slot) {
        boolean difficult = course.getDifficultyLevel() == 3;
        int cost = 0;
        for (Student student : course.getStudents()) {
            for (ScheduledExam other : examsOf.getOrDefault(student, List.of())) {
                LocalDate otherDay = other.getTimeSlot().getDate();
                if (otherDay.equals(slot.getDate())) {
                    cost += 1;
                }
                long daysApart = Math.abs(otherDay.toEpochDay() - slot.getDate().toEpochDay());
                if (difficult && other.getCourse().getDifficultyLevel() == 3 && daysApart <= 1) {
                    cost += 3;
                }
            }
        }
        return cost;
    }

    /** Two courses conflict if they share at least one student. */
    int countConflicts(Course course) {
        Set<Course> conflicting = new HashSet<>();
        for (Student student : course.getStudents()) {
            conflicting.addAll(student.getCourses());
        }
        conflicting.remove(course);
        return conflicting.size();
    }
}

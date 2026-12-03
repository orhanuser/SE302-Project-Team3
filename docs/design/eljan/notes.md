# Eljan - design notes (T10)


## User Interface

Exam Scheduler has one main window. A menu on the left opens the four screens of the application: **Data**, **Exam Period**, **Schedule** and **Settings**. The top bar shows when the data was last saved. Each screen is a JavaFX (FXML) view and has its own controller class. The screens do not call the logic classes directly: a button only calls its controller, and the controller calls the logic and storage classes (see *User Interface Classes*). The screens observe the model (Observer pattern), so when the data or the schedule changes, for example when the schedule becomes outdated, the screen is updated without the user doing anything.

![UI screens](ui-screens.png)
*Figure: Main screens of Exam Scheduler (Data, Exam Period, Schedule, Settings).*

**Data screen.** The user imports the input files here: courses, students, attendance lists, exam durations and classrooms, and optionally the invigilator list (FR 1, 14). Each file has its own row with the file name, the number of rows that were read and its state (OK, number of errors, or Not loaded). When the user clicks *Import…* and chooses a file, `DataController` calls `DataImporter.importFile(file, type)`. If the file has errors, nothing is saved and the error table lists every problem with its file, row and reason, for example "Capacity is not a number" (FR 3, 6, 23, 24). The user fixes the file and imports it again. When all files are valid, *Continue* shows how many records will be added, changed and removed and asks the user to confirm (FR 25). After the user confirms, `DataController` calls `DataImporter.confirmSave()` and then `ScheduleUpdater.onDataChanged()`, so an existing schedule is marked as outdated (FR 26, 27).

**Exam Period screen.** The user enters the start and end dates of the exam period, chooses whether weekends are excluded and adds excluded days such as holidays. The user also defines the time slots of an exam day (for example 09:00–11:00, 11:30–13:30, 14:00–16:00, 16:30–18:30) and can add or remove slots. The screen shows the total number of time slots, for example "10 exam days × 4 slots = 40 time slots". *Save* makes `ExamPeriodController` call `DataRepository.saveExamPeriod(p)` (FR 4). If a schedule already exists, the controller then calls `ScheduleUpdater.onDataChanged()`, because a changed exam period makes the schedule outdated (FR 26).

**Schedule screen.** The *Generate* button creates the schedule. `ScheduleController` first calls `ScheduleGenerator.checkFeasibility()`. If a schedule is not possible, the messages are shown (for example "the exam period is too short") and the user goes back to the Exam Period or Settings screen (FR 8, 50–52). Otherwise the schedule is created in a background thread. The screen shows the progress and a *Cancel* button. If the user cancels, the saved data and the old schedule do not change (FR 53, NFR 7). The schedule is shown as a calendar: the columns are the exam days and the rows are the time slots. Each exam shows its course code and its classrooms, and a split exam shows how many classrooms it uses (FR 7, 28, 29, 33). Clicking an exam opens its classrooms and the students seated in each classroom (FR 34). The user can move an exam to another slot by hand. The controller checks the move with `ScheduleValidator.checkMove(e, t)` and rejects it if a rule is broken, and the broken rules and the affected students are shown (FR 19, 40). A status bar above the calendar shows the number of rule violations, whether invigilators were assigned (with the warnings of `InvigilatorAssigner`, for example understaffed classrooms) and, when the schedule is `OUTDATED`, the warning "Schedule is outdated – data changed" (FR 14–16, 26, 40, 42). *Export CSV* and *Print* call `ScheduleExporter.exportToCsv(s, file)` and `ScheduleExporter.print(s)` (FR 20, 21, 54). A filter box lets the user show only some courses or classrooms.

**Settings screen.** The user can change the values that the scheduling rules use: the changeover time between two exams in the same classroom (default 30 min) and the default exam duration (default 120 min) (FR 5, 36). For invigilators, the user can change the number of students per invigilator (40), the maximum duties of an invigilator per day (3) and the break between two duties (30 min) (FR 43, 47). These values belong to the `ExamPeriod`, so *Save* makes `SettingsController` call `DataRepository.saveExamPeriod(p)`, and *Reset* restores the default values. The rules that cannot be changed are only shown as text: a student has at most two exams per day and no back-to-back exams; an exam is split into several classrooms if no classroom is big enough; and no student has two exams at the same time, with one exam per classroom at a time (FR 30–33).

## User Activity

![User activity](user-activity.png)
*Figure: Activity diagram of the user and the system, from opening the application to exporting the schedule.*

The activity diagram shows the work of the user (Student Affairs staff) and the system in two swimlanes, from opening the application to exporting the schedule.

1. **Import the files.** The user opens the application and imports the input files on the Data screen. `DataImporter.importFile(file, type)` reads and checks each file. If a file is not valid, the user fixes it with the help of the error list (file, row, reason) and imports it again (FR 1, 3, 6, 23, 24).
2. **Save the data.** When all files are valid, the user clicks *Continue* and confirms. `DataImporter.confirmSave()` saves the data with `DataRepository.saveData(type, data)` (FR 25, 27).
3. **Define the exam period.** The user enters the exam days and time slots, and the system saves them with `DataRepository.saveExamPeriod(p)` (FR 4). The user can also check and change the settings, but this step is optional.
4. **Generate the schedule.** The user clicks *Generate*. `ScheduleGenerator.checkFeasibility()` checks if a schedule is possible. If it is not, the user changes the exam period or the settings and tries again (FR 8). Otherwise `ScheduleGenerator.generate()` creates the schedule and `ScheduleValidator.validate(s)` checks it against the rules (FR 7, 28–40, NFR 8).
5. **Assign invigilators (optional).** If an invigilator list was loaded, `InvigilatorAssigner.assign(s)` assigns the invigilators. If not, this step is skipped and the schedule is still created (FR 14–16, 43–49). The schedule is saved with `DataRepository.saveSchedule(s)` and shown in the calendar view.
6. **React to data changes.** If the student list or the classrooms change, the user imports the changed file. It is checked with `DataImporter.importFile(file, type)`, and if it has errors the user fixes it as in step 1. Otherwise `DataImporter.confirmSave()` saves it. Then `ScheduleUpdater.onDataChanged()` marks the schedule as outdated, and `findAffectedExams()` and `update(s)` move only the exams affected by the change. The updated schedule is saved with `DataRepository.saveSchedule(s)` and shown again (FR 26, 27, 42).
7. **Export.** Finally, the user exports the schedule as a CSV file or prints it with `ScheduleExporter.exportToCsv(s, file)` or `ScheduleExporter.print(s)` (FR 20, 21, 54).

## User Interface Classes

The user interface is in the `view` and `controller` packages of the presentation layer. Each screen has one FXML view and one controller class. The controllers are the only classes of the user interface that use the logic and storage classes, so the screens can be changed without changing the scheduling code. The controllers do not do any scheduling work themselves; they only call the logic classes and show the results.

| Class | Responsibility | Calls | Requirements |
|---|---|---|---|
| `MainController` | Controls the main window and the menu, opens the screens, and loads the saved data when the application starts | `DataRepository.loadCurrentData(type)`, `loadExamPeriod()`, `loadExamSchedule()` | FR 27 |
| `DataController` | Imports the input files, shows the import errors and the change summary, and saves the data after the user confirms | `DataImporter.importFile(file, type)`, `confirmSave()`, `ScheduleUpdater.onDataChanged()` | FR 1, 3, 6, 14, 23–26 |
| `ExamPeriodController` | Sets the exam days, excluded days and time slots | `DataRepository.loadExamPeriod()`, `saveExamPeriod(p)`, `ScheduleUpdater.onDataChanged()` | FR 4, 26 |
| `ScheduleController` | Generates, shows, updates, exports and prints the schedule, checks manual moves, and shows the status bar | `ScheduleGenerator.checkFeasibility()`, `generate()`, `ScheduleValidator.validate(s)`, `checkMove(e, t)`, `InvigilatorAssigner.assign(s)`, `ScheduleUpdater.findAffectedExams()`, `update(s)`, `DataRepository.saveSchedule(s)`, `ScheduleExporter.exportToCsv(s, file)`, `print(s)` | FR 7, 8, 16, 19–21, 26, 40, 42, 53, 54 |
| `SettingsController` | Shows and saves the changeable scheduling and invigilator values, and shows the fixed rules | `DataRepository.loadExamPeriod()`, `saveExamPeriod(p)` | FR 5, 36, 43, 47 |

**Main methods of the controllers.** These are the handlers of the buttons on the screens:

- `MainController`: `initialize()`, `showScreen(name: String): void`
- `DataController`: `onImport(type: FileType): void`, `onContinue(): void`, `showErrors(errors: List<String>): void`
- `ExamPeriodController`: `onAddSlot(): void`, `onRemoveSlot(t: TimeSlot): void`, `onSave(): void`
- `ScheduleController`: `onGenerate(): void`, `onCancel(): void`, `onMoveExam(e: ScheduledExam, t: TimeSlot): void`, `onExportCsv(): void`, `onPrint(): void`, `updateStatusBar(s: ExamSchedule): void`
- `SettingsController`: `onSave(): void`, `onReset(): void`

`ScheduleController.onGenerate()` runs the generator in a JavaFX background task (`Task`), so the window does not freeze, and `onCancel()` stops this task without saving anything (FR 53, NFR 7). `updateStatusBar(s)` reads the `ScheduleStatus` of the schedule (`VALID` or `OUTDATED`) and is called again whenever the schedule changes.
